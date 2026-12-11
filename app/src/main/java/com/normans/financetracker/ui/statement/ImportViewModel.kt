package com.normans.financetracker.ui.statement

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.core.log.AppLog
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.data.CommitResult
import com.normans.financetracker.data.ImportRepository
import com.normans.financetracker.data.ImportResult
import com.normans.financetracker.data.LayoutRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.AmountColumns
import com.normans.financetracker.statement.AmountLayout
import com.normans.financetracker.statement.ColumnImport
import com.normans.financetracker.statement.ColumnMapping
import com.normans.financetracker.statement.ColumnSource
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.DetectedMapping
import com.normans.financetracker.statement.FileKind
import com.normans.financetracker.statement.FileKinds
import com.normans.financetracker.statement.ImportPlan
import com.normans.financetracker.statement.ImportPlanner
import com.normans.financetracker.statement.ParsedStatement
import com.normans.financetracker.statement.ProposedRow
import com.normans.financetracker.statement.StatementError
import com.normans.financetracker.statement.StatementFile
import com.normans.financetracker.statement.StatementHeaders
import com.normans.financetracker.statement.StatementKind
import com.normans.financetracker.statement.StatementKinds
import com.normans.financetracker.statement.StatementTotals
import com.normans.financetracker.statement.StoredLayouts
import com.normans.financetracker.statement.TotalsCheck
import com.normans.financetracker.statement.csv.CsvStatementParser
import com.normans.financetracker.statement.csv.StatementFailure
import com.normans.financetracker.statement.pdf.PdfDocumentText
import com.normans.financetracker.statement.pdf.PdfParseContext
import com.normans.financetracker.statement.pdf.PdfReaders
import com.normans.financetracker.statement.pdf.PdfReading
import com.normans.financetracker.statement.pdf.PdfTableRead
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

/** Column choices on Match columns (UI.md §5.2, with the four amount layouts of Requirement 62.2). */
data class MappingSelection(
    val date: Int?,
    val description: Int?,
    val layout: AmountLayout,
    val amount: Int?,
    val debit: Int?,
    val credit: Int?,
    val balance: Int?,
    val dateOrder: DateOrder?,
) {
    /** Continue is enabled once the chosen layout's columns are set. */
    val complete: Boolean
        get() = date != null && description != null && dateOrder != null && when (layout) {
            AmountLayout.SPLIT -> debit != null && credit != null
            AmountLayout.SIGNED, AmountLayout.CHARGES_UNLESS_CREDIT -> amount != null
            AmountLayout.BALANCE -> amount != null && balance != null
        }

    /** [owed]: a card statement's balance is money owed, so a rise is a charge. */
    fun toMapping(owed: Boolean = false): ColumnMapping? {
        if (!complete) return null
        val amounts = when (layout) {
            AmountLayout.SPLIT -> AmountColumns.Split(debit!!, credit!!)
            AmountLayout.SIGNED -> AmountColumns.Signed(amount!!)
            AmountLayout.BALANCE -> AmountColumns.Balance(amount!!, balance!!, owed)
            AmountLayout.CHARGES_UNLESS_CREDIT -> AmountColumns.ChargesUnlessCredit(amount!!)
        }
        return ColumnMapping(date!!, description!!, amounts, dateOrder!!)
    }

    companion object {
        /** The choices behind a mapping in use, for Change columns or a stored layout. */
        fun of(m: ColumnMapping): MappingSelection {
            val base = MappingSelection(m.date, m.description, StoredLayouts.layoutOf(m.amounts), null, null, null, null, m.dateOrder)
            return when (val a = m.amounts) {
                is AmountColumns.Signed -> base.copy(amount = a.column)
                is AmountColumns.Split -> base.copy(debit = a.debit, credit = a.credit)
                is AmountColumns.Balance -> base.copy(amount = a.amount, balance = a.balance)
                is AmountColumns.ChargesUnlessCredit -> base.copy(amount = a.column)
            }
        }

        /** What detection found, with [guess] as the amount layout when the direction rules gave one. */
        fun detected(d: DetectedMapping, guess: AmountColumns?): MappingSelection = MappingSelection(
            date = d.date,
            description = d.description,
            layout = guess?.let(StoredLayouts::layoutOf)
                ?: if (d.useSplit || d.signedAmount == null) AmountLayout.SPLIT else AmountLayout.SIGNED,
            amount = d.signedAmount,
            debit = d.debit,
            credit = d.credit,
            balance = d.balance,
            dateOrder = d.dateOrder ?: d.suggestedOrder,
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
        /** Opened by the Preview's Change columns: Back returns to that Preview. */
        val changing: Boolean = false,
    ) : ImportUiState
    data class Preview(
        val plan: ImportPlan,
        val saving: Boolean = false,
        val saveFailed: Boolean = false,
        /** Read through its columns, so the Preview offers Change columns (Requirement 62.4). */
        val columns: Boolean = false,
        /** A row differs from how it was proposed: Change columns asks first (Requirement 62.5). */
        val edited: Boolean = false,
        /** The statement's own totals against the rows; null when it prints none (Requirement 64). */
        val totals: TotalsCheck? = null,
    ) : ImportUiState
}

sealed interface ImportEvent {
    data class Saved(val result: ImportResult) : ImportEvent
}

/** Opens a PDF and returns its text and word positions; supplied by slice 5. A null password means "try none". */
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
 * ledger before the person confirms (PRD §8.3). The file, its text, and its table stay in memory
 * only until the import is saved or closed.
 */
class ImportViewModel(
    private val readFile: suspend () -> Result<StatementFile>,
    private val imports: ImportRepository,
    private val settings: SettingsRepository,
    private val time: TimeSource,
    private val locale: Locale,
    private val pdf: PdfStatementOpener?,
    private val layouts: LayoutRepository,
) : ViewModel() {
    private val _state = MutableStateFlow<ImportUiState>(ImportUiState.Reading(null))
    val state: StateFlow<ImportUiState> = _state.asStateFlow()

    private val _events = Channel<ImportEvent>(Channel.BUFFERED)
    val events: Flow<ImportEvent> = _events.receiveAsFlow()

    private val localeOrder = DateOrder.forLocale(locale)

    private var file: StatementFile? = null
    private var document: PdfDocumentText? = null
    private var tableRead: PdfTableRead? = null
    private var source: ColumnSource? = null
    private var mapping: ColumnMapping? = null

    /** The mapping came from Match columns, so saving stores it (Requirement 63.1). */
    private var chosen = false
    private var storedId: String? = null
    private var beforeChange: ImportUiState.Preview? = null
    private var proposed: List<ProposedRow> = emptyList()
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
        readColumns(ColumnSource(StatementKind.CSV, t), f.name)
    }

    private suspend fun openPdf(f: StatementFile, password: String?) {
        val opener = pdf ?: run {
            _state.value = ImportUiState.Failed(StatementError.Unsupported)
            return
        }
        when (val r = opener.open(f, password)) {
            is PdfOpenResult.Opened -> {
                document = r.document
                val ctx = PdfParseContext(f.name, settings.settings().first().currency, time.today(), localeOrder)
                when (val reading = withContext(Dispatchers.Default) { PdfReaders.read(r.document, ctx) }) {
                    is PdfReading.Rows ->
                        if (reading.statement.rows.isEmpty()) {
                            _state.value = ImportUiState.Failed(emptyError(reading.statement))
                        } else {
                            showPreview(reading.statement, columns = false)
                        }
                    is PdfReading.Table -> {
                        tableRead = reading.read
                        readColumns(reading.source, f.name)
                    }
                }
            }
            PdfOpenResult.PasswordNeeded -> _state.value = ImportUiState.NeedsPassword(f.name, wrong = password != null)
            is PdfOpenResult.Failed -> _state.value = ImportUiState.Failed(r.error)
        }
    }

    /**
     * Requirement 65.1 for a file read through its columns: a stored layout for its heading, then
     * automatic detection, then Match columns.
     */
    private suspend fun readColumns(src: ColumnSource, name: String) {
        source = src
        val stored = layouts.find(src)
        if (stored != null) {
            val parsed = parse(src, stored.mapping, name)
            if (parsed.rows.isNotEmpty()) {
                use(stored.mapping, chosen = false, storedId = stored.id)
                showPreview(parsed, columns = true)
            } else {
                openMapping(src, name, MappingSelection.of(stored.mapping), noRows = true)
            }
            return
        }
        val detected = withContext(Dispatchers.Default) { ColumnImport.detect(src, localeOrder) }
        val automatic = ColumnImport.automatic(src, detected)
        if (automatic != null) {
            val parsed = parse(src, automatic, name)
            when {
                parsed.rows.isNotEmpty() -> {
                    use(automatic, chosen = false, storedId = null)
                    showPreview(parsed, columns = true)
                }
                src.kind == StatementKind.CSV -> _state.value = ImportUiState.Failed(emptyError(parsed))
                else -> openMapping(src, name, MappingSelection.of(automatic), noRows = true)
            }
            return
        }
        val guess = detected.signedAmount?.takeIf { src.kind == StatementKind.PDF }
            ?.let { StatementHeaders.direction(src.table, it, detected.balance, src.card) }
        openMapping(src, name, MappingSelection.detected(detected, guess), noRows = false)
    }

    private fun use(m: ColumnMapping, chosen: Boolean, storedId: String?) {
        mapping = m
        this.chosen = chosen
        this.storedId = storedId
    }

    private fun openMapping(src: ColumnSource, name: String, selection: MappingSelection, noRows: Boolean, changing: Boolean = false) {
        _state.value = ImportUiState.Mapping(name, src.table.header, src.table.rows.take(3), selection, noRows, changing)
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

    private suspend fun parse(src: ColumnSource, m: ColumnMapping, name: String): ParsedStatement {
        val currency = settings.settings().first().currency
        val decimal = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        return withContext(Dispatchers.Default) { ColumnImport.parse(src, m, name, currency, decimal, time.today()) }
    }

    private suspend fun showPreview(parsed: ParsedStatement, columns: Boolean) {
        val stored = ImportPlanner.dateRange(parsed)?.let { imports.storedEntries(it) }.orEmpty()
        val decimals = settings.settings().first().currency.decimals
        val doc = document
        val read = tableRead
        val (plan, totals) = withContext(Dispatchers.Default) {
            val plan = ImportPlanner.plan(parsed, stored)
            val totals = doc?.let {
                val printed = StatementTotals.find(it, decimals, StatementKinds.isCardStatement(it.text))
                StatementTotals.check(StatementTotals.withTable(printed, read, decimals), parsed.rows)
            }
            plan to totals
        }
        proposed = plan.rows
        _state.value = ImportUiState.Preview(plan, columns = columns, totals = totals)
    }

    // --- Match columns ---

    fun updateSelection(change: (MappingSelection) -> MappingSelection) {
        _state.update { s -> if (s is ImportUiState.Mapping) s.copy(selection = change(s.selection), noRows = false) else s }
    }

    fun applyMapping() {
        val s = _state.value as? ImportUiState.Mapping ?: return
        val src = source ?: return
        val m = s.selection.toMapping(owed = src.card) ?: return
        work = viewModelScope.launch {
            val parsed = parse(src, m, s.fileName)
            if (parsed.rows.isEmpty()) {
                _state.value = s.copy(noRows = true)
            } else {
                use(m, chosen = true, storedId = null)
                beforeChange = null
                showPreview(parsed, columns = true)
            }
        }
    }

    /** Back on Match columns: true when it returned to the Preview it was opened from. */
    fun backFromMapping(): Boolean {
        val s = _state.value as? ImportUiState.Mapping ?: return false
        val previous = beforeChange
        if (!s.changing || previous == null) return false
        beforeChange = null
        _state.value = previous
        return true
    }

    // --- Preview ---

    /** Reopens Match columns with the current choices (Requirement 62.4); the screen asks first if rows were edited. */
    fun changeColumns() {
        val p = _state.value as? ImportUiState.Preview ?: return
        val src = source ?: return
        val m = mapping ?: return
        if (!p.columns || p.saving) return
        beforeChange = p
        openMapping(src, p.plan.fileName, MappingSelection.of(m), noRows = false, changing = true)
    }

    private fun editPlan(change: (ImportPlan) -> ImportPlan) {
        _state.update { s ->
            if (s is ImportUiState.Preview && !s.saving) {
                val plan = change(s.plan)
                s.copy(plan = plan, edited = plan.rows != proposed)
            } else {
                s
            }
        }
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
                    val src = source
                    val m = mapping
                    if (src != null && m != null) {
                        if (chosen) layouts.save(src, m) else storedId?.let { layouts.markUsed(it) }
                    }
                    clear()
                    _events.send(ImportEvent.Saved(r.result))
                }
                is CommitResult.Failure -> _state.value = s.copy(saving = false, saveFailed = true)
            }
        }
    }

    fun dismissSaveFailure() {
        _state.update { s -> if (s is ImportUiState.Preview) s.copy(saveFailed = false) else s }
    }

    /** Cancel while reading, or Discard: stops the work; nothing was written, and no layout is stored. */
    fun cancel() {
        work?.cancel()
        clear()
    }

    private fun clear() {
        file = null
        document = null
        tableRead = null
        source = null
        mapping = null
        beforeChange = null
        proposed = emptyList()
    }

    override fun onCleared() = clear()
}
