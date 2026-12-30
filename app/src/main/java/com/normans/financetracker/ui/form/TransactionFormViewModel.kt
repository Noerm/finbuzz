package com.normans.financetracker.ui.form

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.core.money.AmountError
import com.normans.financetracker.core.money.AmountInput
import com.normans.financetracker.core.money.CurrencyInfo
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.core.time.occurrenceOf
import com.normans.financetracker.data.AccountOption
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountWithBalance
import com.normans.financetracker.data.CategoryRepository
import com.normans.financetracker.data.LedgerRepository
import com.normans.financetracker.data.ReviewRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.TransactionDraft
import com.normans.financetracker.data.WriteResult
import com.normans.financetracker.data.db.CategoryEntity
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** One entry in the transaction form's Account dropdown (Requirement 72.1, 72.2). */
data class FormAccountChoice(
    val id: String,
    val name: String,
    val maskedNumber: String?,
    val archived: Boolean = false,
)

/** Inline warning when the chosen date/time does not follow the selected account's anchor (Requirement 72.4). */
data class BeforeAnchorNotice(
    val accountName: String,
    val balanceAsOf: Instant,
    val asOfDate: LocalDate,
    val dateOnly: Boolean,
)

/** The form's fields. Everything here survives process death through [SavedStateHandle]. */
data class FormFields(
    val type: TxType,
    val amountText: String,
    val title: String,
    val date: LocalDate,
    val time: LocalTime,
    val categoryId: String?,
    val note: String,
    val touched: Boolean,
    val accountId: String? = null,
)

data class FormUiState(
    val fields: FormFields,
    val amountError: AmountError? = null,
    val titleError: Boolean = false,
    val saving: Boolean = false,
    val loaded: Boolean = true,
    /** True when `editId` points to a read-only row such as a Balance Adjustment (Requirement 71.5). */
    val readOnly: Boolean = false,
    /** Needs review → Save…: every amount found in the notification, shown as tappable chips (UI.md §7). */
    val amountChips: List<Long> = emptyList(),
    /** Set when the chosen date/time is not after the selected account's anchor (Requirement 72.4). */
    val beforeAnchorNotice: BeforeAnchorNotice? = null,
    /** True when the selected account was deleted or archived and can no longer be saved. */
    val accountUnavailable: Boolean = false,
)

sealed interface FormEvent {
    data class Saved(val transaction: TransactionEntity, val balanceUnchanged: Boolean = false) : FormEvent
    data class Updated(val id: String, val balanceUnchanged: Boolean = false) : FormEvent
    data class SaveFailed(val storageFull: Boolean) : FormEvent
    data object ReadOnly : FormEvent
}

private data class AnchorCheckInput(
    val accountId: String?,
    val date: LocalDate,
    val time: LocalTime,
    val source: TxSource,
    val originalAccountId: String?,
    val allAccounts: List<AccountWithBalance>,
)

/** One form for Add, Edit, and Needs review → Save… (UI.md §1). */
class TransactionFormViewModel(
    private val editId: String?,
    private val handle: SavedStateHandle,
    private val ledger: LedgerRepository,
    private val settings: SettingsRepository,
    categories: CategoryRepository,
    private val time: TimeSource,
    private val reviewItemId: String? = null,
    private val reviews: ReviewRepository? = null,
    private val accounts: AccountRepository? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(
        FormUiState(
            fields = restoreOrBlank(),
            loaded = (editId == null && reviewItemId == null) || handle.contains(KEY_TYPE),
        ),
    )
    val state: StateFlow<FormUiState> = _state.asStateFlow()

    private val _events = Channel<FormEvent>(Channel.BUFFERED)
    val events: Flow<FormEvent> = _events.receiveAsFlow()

    private val _rowSource = MutableStateFlow(
        if (reviewItemId != null) TxSource.NOTIFICATION else TxSource.MANUAL,
    )
    private val _originalAccountId = MutableStateFlow<String?>(null)

    private val allCategories: StateFlow<List<CategoryEntity>> =
        categories.categories().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Visible categories of the selected kind, plus the row's current category even when hidden. */
    val categoryChoices: StateFlow<List<CategoryEntity>> = combine(allCategories, _state) { all, s ->
        all.filter { it.kind == s.fields.type && (!it.hidden || it.id == s.fields.categoryId) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val allAccountsFlow: Flow<List<AccountWithBalance>> =
        accounts?.observeAccounts(includeArchived = true) ?: flowOf(emptyList())

    private val pickerAccountsFlow: Flow<List<AccountOption>> =
        accounts?.pickerAccounts() ?: flowOf(emptyList())

    /**
     * Active accounts for the Account field, plus the row's current archived account on Edit while
     * unchanged (Requirement 72.1, 72.2). Choosing any other account drops the archived one.
     */
    val accountChoices: StateFlow<List<FormAccountChoice>> = combine(
        pickerAccountsFlow,
        allAccountsFlow,
        _state,
        _originalAccountId,
    ) { active, all, s, originalId ->
        val activeChoices = active.map {
            FormAccountChoice(
                id = it.id,
                name = it.name,
                maskedNumber = it.maskedNumber,
                archived = false,
            )
        }
        val selectedId = s.fields.accountId
        val keepArchived = editId != null &&
            selectedId != null &&
            selectedId == originalId &&
            active.none { it.id == selectedId }
        if (keepArchived) {
            val archived = all.firstOrNull { it.account.id == selectedId }
            if (archived != null) {
                listOf(
                    FormAccountChoice(
                        id = archived.account.id,
                        name = archived.account.name,
                        maskedNumber = archived.maskedNumber,
                        archived = archived.account.archived,
                    ),
                ) + activeChoices
            } else {
                activeChoices
            }
        } else {
            activeChoices
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val isEdit: Boolean get() = editId != null

    init {
        if (accounts != null) {
            viewModelScope.launch {
                combine(
                    _state.map { Triple(it.fields.accountId, it.fields.date, it.fields.time) }.distinctUntilChanged(),
                    _rowSource,
                    _originalAccountId,
                    allAccountsFlow,
                ) { (accountId, date, timeOfDay), source, originalId, all ->
                    AnchorCheckInput(accountId, date, timeOfDay, source, originalId, all)
                }.collectLatest { input ->
                    val accountId = input.accountId
                    if (accountId == null) {
                        _state.update { it.copy(beforeAnchorNotice = null, accountUnavailable = false) }
                        return@collectLatest
                    }
                    val occurrence = occurrenceOf(input.date, input.time, time.zone())
                    val afterAnchor = accounts.isAfterAnchor(accountId, occurrence, input.source)
                    val acc = input.allAccounts.firstOrNull { it.account.id == accountId }?.account
                    val archivedDisallowed = acc != null && acc.archived && (editId == null || accountId != input.originalAccountId)
                    val unavailable = afterAnchor == null || archivedDisallowed
                    val notice = if (afterAnchor == false && acc != null && !unavailable) {
                        BeforeAnchorNotice(
                            accountName = acc.name,
                            balanceAsOf = acc.balanceAsOf,
                            asOfDate = acc.asOfDate,
                            dateOnly = input.source == TxSource.IMPORT,
                        )
                    } else {
                        null
                    }
                    _state.update { it.copy(beforeAnchorNotice = notice, accountUnavailable = unavailable) }
                }
            }
        }
        if (reviewItemId != null && reviews != null) loadReviewItem(reviewItemId, reviews)
        if (editId != null) {
            viewModelScope.launch {
                val tx = ledger.byId(editId)
                if (tx?.isAdjustment == true) {
                    _state.update { it.copy(loaded = true, readOnly = true) }
                    _events.send(FormEvent.ReadOnly)
                    return@launch
                }
                if (tx != null) {
                    _rowSource.value = tx.source
                    _originalAccountId.value = tx.accountId
                }
                if (!handle.contains(KEY_TYPE)) {
                    val decimals = settings.settings().first().currency.decimals
                    if (tx != null) {
                        val atEntry = time.zone().let { tx.occurredAt.atZone(it) }
                        setFields(
                            FormFields(
                                type = tx.type,
                                amountText = AmountInput.fromMinor(tx.amountMinor, decimals, '.'),
                                title = tx.title,
                                date = atEntry.toLocalDate(),
                                time = atEntry.toLocalTime().withSecond(0).withNano(0),
                                categoryId = tx.categoryId,
                                note = tx.note.orEmpty(),
                                touched = false,
                                accountId = tx.accountId,
                            ),
                        )
                    }
                    _state.update { it.copy(loaded = true) }
                }
            }
        }
    }

    /**
     * Prefills from the review item: the guessed type, the merchant or app name, the post time, and the
     * amount when there is exactly one. Fields the person already edited (restored state) are kept.
     */
    private fun loadReviewItem(id: String, reviews: ReviewRepository) {
        viewModelScope.launch {
            val item = reviews.byId(id)
            if (item != null) {
                _state.update { it.copy(amountChips = item.amounts.distinct().takeIf { list -> list.size > 1 }.orEmpty()) }
                if (!handle.contains(KEY_TYPE)) {
                    val decimals = settings.settings().first().currency.decimals
                    val posted = item.postedAt.atZone(time.zone())
                    setFields(
                        FormFields(
                            type = item.guessedType ?: TxType.EXPENSE,
                            amountText = item.amounts.singleOrNull()?.let { AmountInput.fromMinor(it, decimals, '.') }.orEmpty(),
                            title = item.suggestedTitle ?: item.sourceApp,
                            date = posted.toLocalDate(),
                            time = posted.toLocalTime().withSecond(0).withNano(0),
                            categoryId = null,
                            note = "",
                            touched = false,
                        ),
                    )
                }
            }
            _state.update { it.copy(loaded = true) }
        }
    }

    /** Tapping an amount chip fills the amount field. */
    fun pickAmount(amountMinor: Long, currency: CurrencyInfo) =
        setAmount(AmountInput.fromMinor(amountMinor, currency.decimals, '.'), currency)

    /** Switching type clears a category that no longer matches (UI.md §5). */
    fun setType(type: TxType) = edit { fields ->
        val current = allCategories.value.firstOrNull { it.id == fields.categoryId }
        fields.copy(type = type, categoryId = fields.categoryId.takeIf { current == null || current.kind == type })
    }

    fun setAmount(text: String, currency: CurrencyInfo) {
        if (AmountInput.accepts(text, currency.decimals)) {
            edit { it.copy(amountText = text) }
            _state.update { it.copy(amountError = null) }
        }
    }

    fun setTitle(text: String) {
        edit { it.copy(title = text) }
        _state.update { it.copy(titleError = false) }
    }

    fun setDate(date: LocalDate) = edit { it.copy(date = date) }
    fun setTime(value: LocalTime) = edit { it.copy(time = value) }
    fun setAccount(id: String?) = edit { it.copy(accountId = id) }
    fun setCategory(id: String?) = edit { it.copy(categoryId = id) }
    fun setNote(text: String) = edit { it.copy(note = text) }

    /** Applies the Home empty-state date when the form is still untouched (UI.md §3). */
    fun prefillDate(date: LocalDate) {
        if (!_state.value.fields.touched && editId == null) {
            val now = time.now().atZone(time.zone()).toLocalTime().withSecond(0).withNano(0)
            setFields(_state.value.fields.copy(date = date, time = now))
        }
    }

    val hasInput: Boolean
        get() = _state.value.fields.let {
            it.amountText.isNotEmpty() || it.title.isNotBlank() || it.note.isNotBlank() ||
                it.categoryId != null || it.accountId != null
        }

    fun reset() {
        setFields(blank())
        _state.update { FormUiState(fields = it.fields) }
    }

    /** Validates on Save; writes nothing when anything is invalid (PRD §8.2 Validation). */
    fun save(currency: CurrencyInfo) {
        val s = _state.value
        if (s.saving || s.readOnly) return
        val minor = AmountInput.toMinor(s.fields.amountText, currency.decimals)
        val amountError = AmountInput.validate(minor)
        val title = s.fields.title.trim()
        val titleError = title.isEmpty()
        if (amountError != null || titleError) {
            _state.update { it.copy(amountError = amountError, titleError = titleError) }
            return
        }
        val draft = TransactionDraft(
            type = s.fields.type,
            amountMinor = minor!!,
            title = title,
            categoryId = s.fields.categoryId,
            note = s.fields.note.trim().ifEmpty { null },
            occurrence = occurrenceOf(s.fields.date, s.fields.time, time.zone()),
            accountId = s.fields.accountId,
        )
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val balanceUnchanged = draft.accountId?.let { id ->
                accounts?.isAfterAnchor(id, draft.occurrence, _rowSource.value) == false
            } ?: false
            if (reviewItemId != null && reviews != null) {
                // One database transaction: the notification row is written and the item (with its raw text) deleted.
                val (result, saved) = reviews.saveAsTransaction(reviewItemId, draft, currency.code)
                if (saved != null) {
                    _events.send(FormEvent.Saved(saved, balanceUnchanged = balanceUnchanged))
                } else {
                    _state.update { it.copy(saving = false) }
                    _events.send(FormEvent.SaveFailed(storageFull = result == WriteResult.StorageFull))
                }
            } else if (editId == null) {
                val (result, saved) = ledger.addManual(draft, currency.code)
                if (saved != null) {
                    reset()
                    _events.send(FormEvent.Saved(saved, balanceUnchanged = balanceUnchanged))
                } else {
                    _state.update { it.copy(saving = false) }
                    _events.send(FormEvent.SaveFailed(storageFull = result == WriteResult.StorageFull))
                }
            } else {
                val result = ledger.update(editId, draft, includeAccount = true)
                _state.update { it.copy(saving = false) }
                if (result == WriteResult.Success) {
                    _events.send(FormEvent.Updated(editId, balanceUnchanged = balanceUnchanged))
                } else {
                    _events.send(FormEvent.SaveFailed(storageFull = result == WriteResult.StorageFull))
                }
            }
        }
    }

    private fun edit(change: (FormFields) -> FormFields) {
        setFields(change(_state.value.fields).copy(touched = true))
    }

    private fun setFields(fields: FormFields) {
        _state.update { it.copy(fields = fields) }
        handle[KEY_TYPE] = fields.type.stored
        handle[KEY_AMOUNT] = fields.amountText
        handle[KEY_TITLE] = fields.title
        handle[KEY_DATE] = fields.date.toEpochDay()
        handle[KEY_TIME] = fields.time.toSecondOfDay()
        handle[KEY_CATEGORY] = fields.categoryId
        handle[KEY_NOTE] = fields.note
        handle[KEY_TOUCHED] = fields.touched
        handle[KEY_ACCOUNT] = fields.accountId
    }

    private fun blank(): FormFields {
        val now = time.now().atZone(time.zone())
        return FormFields(
            type = TxType.EXPENSE,
            amountText = "",
            title = "",
            date = now.toLocalDate(),
            time = now.toLocalTime().withSecond(0).withNano(0),
            categoryId = null,
            note = "",
            touched = false,
            accountId = null,
        )
    }

    private fun restoreOrBlank(): FormFields {
        val type = handle.get<String>(KEY_TYPE) ?: return blank()
        return FormFields(
            type = TxType.from(type),
            amountText = handle[KEY_AMOUNT] ?: "",
            title = handle[KEY_TITLE] ?: "",
            date = LocalDate.ofEpochDay(handle[KEY_DATE] ?: time.today().toEpochDay()),
            time = LocalTime.ofSecondOfDay((handle.get<Int>(KEY_TIME) ?: 0).toLong()),
            categoryId = handle[KEY_CATEGORY],
            note = handle[KEY_NOTE] ?: "",
            touched = handle[KEY_TOUCHED] ?: false,
            accountId = handle[KEY_ACCOUNT],
        )
    }

    private companion object {
        const val KEY_TYPE = "form_type"
        const val KEY_AMOUNT = "form_amount"
        const val KEY_TITLE = "form_title"
        const val KEY_DATE = "form_date"
        const val KEY_TIME = "form_time"
        const val KEY_CATEGORY = "form_category"
        const val KEY_NOTE = "form_note"
        const val KEY_TOUCHED = "form_touched"
        const val KEY_ACCOUNT = "form_account"
    }
}
