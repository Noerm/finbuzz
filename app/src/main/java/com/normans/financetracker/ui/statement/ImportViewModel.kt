package com.normans.financetracker.ui.statement

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.core.log.AppLog
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.data.CommitResult
import com.normans.financetracker.data.ImportRepository
import com.normans.financetracker.data.ImportResult
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.AmountColumns
import com.normans.financetracker.statement.ColumnMapping
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.FileKind
import com.normans.financetracker.statement.FileKinds
import com.normans.financetracker.statement.ImportPlan
import com.normans.financetracker.statement.ImportPlanner
import com.normans.financetracker.statement.ParsedStatement
import com.normans.financetracker.statement.StatementError
import com.normans.financetracker.statement.StatementFile
import com.normans.financetracker.statement.StatementHeaders
import com.normans.financetracker.statement.StatementTable
import com.normans.financetracker.statement.TableParser
import com.normans.financetracker.statement.csv.CsvStatementParser
import com.normans.financetracker.statement.csv.StatementFailure
import com.normans.financetracker.statement.pdf.PdfDocumentText
import com.normans.financetracker.statement.pdf.PdfParseContext
import com.normans.financetracker.statement.pdf.PdfStatementParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DecimalFormatSymbols
import java.util.Locale

/** Column choices on Match columns (UI.md §5.2). */
data class MappingSelection(
    val date: Int?,
    val description: Int?,
    val split: Boolean,
    val amount: Int?,
    val debit: Int?,
    val credit: Int?,
    val dateOrder: DateOrder?,
) {
    val complete: Boolean
        get() = date != null && description != null && dateOrder != null &&
            (if (split) debit != null && credit != null else amount != null)

    fun toMapping(): ColumnMapping? = if (!complete) {
        null
    } else {
        ColumnMapping(
            date = date!!,
            description = description!!,
            amounts = if (split) AmountColumns.Split(debit!!, credit!!) else AmountColumns.Signed(amount!!),
            dateOrder = dateOrder!!,
        )
    }
}

sealed interface ImportUiState {
    data class Reading(val fileName: String?) : ImportUiState
    data class NeedsPassword(val fileName: String, val wrong: Boolean, val checking: Boolean = false) : ImportUiState
    data class Failed(val error: StatementError) : ImportUiState
    data class Mapping(
        val fileName: String,
        val header: List<String>,
        val sample: List<List<String>>,
        val selection: MappingSelection,
        val noRows: Boolean = false,
    ) : ImportUiState
    data class Preview(
        val plan: ImportPlan,
        val saving: Boolean = false,
        val saveFailed: Boolean = false,
    ) : ImportUiState
}

sealed interface ImportEvent {
    data class Saved(val result: ImportResult) : ImportEvent
}

/** Opens a PDF and returns its parsed rows; supplied by slice 5. A null password means "try none". */
fun interface PdfStatementOpener {
    suspend fun open(file: StatementFile, password: String?): PdfOpenResult
}

sealed interface PdfOpenResult {
    data class Opened(val document: PdfDocumentText) : PdfOpenResult
    data object PasswordNeeded : PdfOpenResult
    data class Failed(val error: StatementError) : PdfOpenResult
}

/**
 * Drives one import: read → (password) → (map columns) → preview → atomic save. Nothing touches the
 * database before the person confirms (PRD §8.3).
 */
class ImportViewModel(
    private val readFile: suspend () -> Result<StatementFile>,
    private val imports: ImportRepository,
    private val settings: SettingsRepository,
    private val time: TimeSource,
    private val locale: Locale,
    private val pdf: PdfStatementOpener?,
) : ViewModel() {
    private val _state = MutableStateFlow<ImportUiState>(ImportUiState.Reading(null))
    val state: StateFlow<ImportUiState> = _state.asStateFlow()

    private val _events = Channel<ImportEvent>(Channel.BUFFERED)
    val events: Flow<ImportEvent> = _events.receiveAsFlow()

    private var file: StatementFile? = null
    private var table: StatementTable? = null
    private var work: Job? = null

    init {
        work = viewModelScope.launch { start() }
    }

    private suspend fun start() {
        val read = withContext(Dispatchers.IO) { readFile() }
        val f = read.getOrElse {
            _state.value = ImportUiState.Failed(StatementError.CannotOpen)
            return
        }
        file = f
        _state.value = ImportUiState.Reading(f.name)
        when (FileKinds.detect(f)) {
            FileKind.Csv -> startCsv(f)
            FileKind.Pdf -> openPdf(f, password = null)
            FileKind.Unsupported -> _state.value = ImportUiState.Failed(StatementError.Unsupported)
        }
    }

    private suspend fun startCsv(f: StatementFile) {
        val result = withContext(Dispatchers.Default) { CsvStatementParser.readTable(f.bytes) }
        val t = result.getOrElse { e ->
            _state.value = ImportUiState.Failed((e as? StatementFailure)?.error ?: StatementError.CannotOpen)
            return
        }
        table = t
        val detected = StatementHeaders.detect(t, DateOrder.forLocale(locale))
        val mapping = detected.toMapping()
        if (mapping != null) {
            val parsed = parseCsv(t, mapping, f.name)
            if (parsed.rows.isEmpty()) {
                _state.value = ImportUiState.Failed(emptyError(parsed))
            } else {
                showPreview(parsed)
            }
        } else {
            _state.value = ImportUiState.Mapping(
                fileName = f.name,
                header = t.header,
                sample = t.rows.take(3),
                selection = MappingSelection(
                    date = detected.date,
                    description = detected.description,
                    split = detected.useSplit || detected.signedAmount == null,
                    amount = detected.signedAmount,
                    debit = detected.debit,
                    credit = detected.credit,
                    dateOrder = detected.dateOrder ?: detected.suggestedOrder,
                ),
            )
        }
    }

    private suspend fun openPdf(f: StatementFile, password: String?) {
        val opener = pdf ?: run {
            _state.value = ImportUiState.Failed(StatementError.Unsupported)
            return
        }
        when (val r = opener.open(f, password)) {
            is PdfOpenResult.Opened -> {
                val ctx = PdfParseContext(f.name, settings.settings().first().currency, time.today(), DateOrder.forLocale(locale))
                val parsed = withContext(Dispatchers.Default) { PdfStatementParser.parse(r.document.pages, ctx) }
                if (parsed.rows.isEmpty()) _state.value = ImportUiState.Failed(emptyError(parsed)) else showPreview(parsed)
            }
            PdfOpenResult.PasswordNeeded -> _state.value = ImportUiState.NeedsPassword(f.name, wrong = password != null)
            is PdfOpenResult.Failed -> _state.value = ImportUiState.Failed(r.error)
        }
    }

    /** The password is used once and never stored (Requirement 58.5). */
    fun submitPassword(password: String) {
        val f = file ?: return
        val current = _state.value as? ImportUiState.NeedsPassword ?: return
        if (password.isEmpty() || current.checking) return
        _state.value = current.copy(checking = true)
        work = viewModelScope.launch {
            _state.value = ImportUiState.Reading(f.name)
            openPdf(f, password)
        }
    }

    private fun emptyError(parsed: ParsedStatement): StatementError =
        if (parsed.unreadable > 0) StatementError.NothingReadable(parsed.dataLines) else StatementError.NoTransactions

    private suspend fun parseCsv(t: StatementTable, mapping: ColumnMapping, name: String): ParsedStatement {
        val currency = settings.settings().first().currency
        val decimal = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        return withContext(Dispatchers.Default) {
            TableParser.parse(t, mapping, name, currency, decimal, time.today())
        }
    }

    private suspend fun showPreview(parsed: ParsedStatement) {
        val stored = ImportPlanner.dateRange(parsed)?.let { imports.storedEntries(it) }.orEmpty()
        val plan = withContext(Dispatchers.Default) { ImportPlanner.plan(parsed, stored) }
        _state.value = ImportUiState.Preview(plan)
    }

    // --- Match columns ---

    fun updateSelection(change: (MappingSelection) -> MappingSelection) {
        _state.update { s -> if (s is ImportUiState.Mapping) s.copy(selection = change(s.selection), noRows = false) else s }
    }

    fun applyMapping() {
        val s = _state.value as? ImportUiState.Mapping ?: return
        val t = table ?: return
        val mapping = s.selection.toMapping() ?: return
        work = viewModelScope.launch {
            val parsed = parseCsv(t, mapping, s.fileName)
            if (parsed.rows.isEmpty()) _state.value = s.copy(noRows = true) else showPreview(parsed)
        }
    }

    // --- Preview ---

    private fun editPlan(change: (ImportPlan) -> ImportPlan) {
        _state.update { s -> if (s is ImportUiState.Preview && !s.saving) s.copy(plan = change(s.plan)) else s }
    }

    fun toggle(index: Int) = editPlan { p -> p.copy(rows = p.rows.map { if (it.index == index) it.copy(checked = !it.checked) else it }) }
    fun selectAll() = editPlan { p -> p.copy(rows = p.rows.map { it.copy(checked = true) }) }
    fun selectNone() = editPlan { p -> p.copy(rows = p.rows.map { it.copy(checked = false) }) }

    /** Type, title, and category are editable; amount and date come from the statement (UI.md §5.3). */
    fun editRow(index: Int, type: TxType, title: String, categoryId: String?) = editPlan { p ->
        p.copy(rows = p.rows.map { if (it.index == index) it.copy(type = type, title = title.trim(), categoryId = categoryId) else it })
    }

    fun save() {
        val s = _state.value as? ImportUiState.Preview ?: return
        if (s.saving || s.plan.selectedCount == 0) return
        _state.value = s.copy(saving = true, saveFailed = false)
        work = viewModelScope.launch {
            val currency = settings.settings().first().currency.code
            when (val r = imports.commit(s.plan.kind, s.plan.fileName, s.plan.rows, s.plan.unreadable, currency)) {
                is CommitResult.Success -> {
                    AppLog.event("import_saved")
                    file = null
                    table = null
                    _events.send(ImportEvent.Saved(r.result))
                }
                is CommitResult.Failure -> _state.value = s.copy(saving = false, saveFailed = true)
            }
        }
    }

    fun dismissSaveFailure() {
        _state.update { s -> if (s is ImportUiState.Preview) s.copy(saveFailed = false) else s }
    }

    /** Cancel while reading: stops the work; nothing was written. */
    fun cancel() {
        work?.cancel()
        file = null
        table = null
    }

    override fun onCleared() {
        file = null
        table = null
    }
}
