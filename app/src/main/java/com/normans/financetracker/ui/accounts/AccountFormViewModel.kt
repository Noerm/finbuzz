package com.normans.financetracker.ui.accounts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.account.AccountAlias
import com.normans.financetracker.account.AccountBalance
import com.normans.financetracker.account.AccountBalances
import com.normans.financetracker.account.AccountFieldError
import com.normans.financetracker.account.AccountForm
import com.normans.financetracker.account.AccountRules
import com.normans.financetracker.account.AccountTerms
import com.normans.financetracker.account.OpeningBalance
import com.normans.financetracker.core.money.AmountInput
import com.normans.financetracker.core.money.AmountRules
import com.normans.financetracker.core.money.CurrencyInfo
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountSaveResult
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.MatcherKind
import com.normans.financetracker.ui.capture.InstalledApp
import com.normans.financetracker.ui.capture.InstalledApps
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
import java.time.LocalDate
import java.util.Locale

enum class AccountAmountField { BALANCE, CREDIT_LIMIT, PRINCIPAL }

/** Account form inputs. Everything here survives process death through [SavedStateHandle]. */
data class AccountFormFields(
    val name: String = "",
    val type: AccountType = AccountType.SAVINGS,
    val provider: String = "",
    val last4: String = "",
    val balanceText: String = "",
    val balanceNegative: Boolean = false,
    val openingIsAvailableCredit: Boolean = false,
    val creditLimitText: String = "",
    val principalText: String = "",
    val statementDate: LocalDate? = null,
    val dueDayText: String = "",
    val aliases: List<AccountAlias> = emptyList(),
    val touched: Boolean = false,
)

data class AccountFormUiState(
    val fields: AccountFormFields = AccountFormFields(),
    val isEdit: Boolean = false,
    val loaded: Boolean = true,
    val notFound: Boolean = false,
    val typeFamilyLocked: Boolean = false,
    /** Edit: no transactions but a stored balance that is not zero, so only the same side is offered (66.6). */
    val typeSideLocked: Boolean = false,
    val saving: Boolean = false,
    val providerSuggestions: List<String> = emptyList(),
    val installedApps: List<InstalledApp> = emptyList(),
    val appsLoading: Boolean = true,
    val fieldErrors: Set<AccountFieldError> = emptySet(),
    val tooLargeFields: Set<AccountAmountField> = emptySet(),
    val revolvingPreview: AccountBalance? = null,
    val defaultStatementDate: LocalDate = LocalDate.of(2026, 12, 1),
) {
    val hasUnsavedChanges: Boolean
        get() = if (isEdit) {
            fields.touched
        } else {
            fields.touched && (
                fields.name.isNotBlank() ||
                    fields.provider.isNotBlank() ||
                    fields.last4.isNotEmpty() ||
                    fields.balanceText.isNotEmpty() ||
                    fields.creditLimitText.isNotEmpty() ||
                    fields.principalText.isNotEmpty() ||
                    fields.statementDate != null ||
                    fields.dueDayText.isNotEmpty() ||
                    fields.aliases.isNotEmpty()
                )
        }

    /** The types the type menu offers (Requirement 66.6). Every type on Add. */
    val allowedTypes: List<AccountType>
        get() = when {
            typeFamilyLocked -> AccountType.entries.filter { it.family == fields.type.family }
            typeSideLocked -> AccountType.entries.filter { it.family.isDebt == fields.type.family.isDebt }
            else -> AccountType.entries
        }

    /** True when the type menu is limited, so the form shows the helper line. */
    val typeRestricted: Boolean get() = typeFamilyLocked || typeSideLocked
}

sealed interface AccountFormEvent {
    data class Saved(val accountId: String) : AccountFormEvent
    data object NotFound : AccountFormEvent
    data class SaveFailed(val storageFull: Boolean) : AccountFormEvent
}

/** Add and edit account form state and persistence (Requirements 66–69). */
class AccountFormViewModel(
    private val editId: String?,
    private val handle: SavedStateHandle,
    private val accounts: AccountRepository,
    private val settings: SettingsRepository,
    private val installedApps: InstalledApps,
    private val time: TimeSource,
) : ViewModel() {

    private var currencyDecimals: Int = 2
    private var suggestionsJob: Job? = null

    private val _state = MutableStateFlow(
        AccountFormUiState(
            fields = restoreOrBlank(),
            isEdit = editId != null,
            loaded = editId == null || handle.contains(KEY_TYPE),
            defaultStatementDate = time.today(),
        ),
    )
    val state: StateFlow<AccountFormUiState> = _state.asStateFlow()

    private val _events = Channel<AccountFormEvent>(Channel.BUFFERED)
    val events: Flow<AccountFormEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            currencyDecimals = settings.settings().first().currency.decimals
            refreshRevolvingPreview()
        }
        viewModelScope.launch {
            val loadedApps = runCatching { installedApps.load() }.getOrDefault(emptyList())
            _state.update { it.copy(installedApps = loadedApps, appsLoading = false) }
        }
        refreshProviderSuggestions(_state.value.fields.provider)

        if (editId != null) {
            viewModelScope.launch {
                val locked = accounts.isTypeFamilyLocked(editId)
                val sideLocked = accounts.isTypeSideLocked(editId)
                if (!handle.contains(KEY_TYPE)) {
                    val existing = accounts.observeAccount(editId).first()
                    if (existing == null) {
                        _state.update { it.copy(loaded = true, notFound = true) }
                        return@launch
                    }
                    val decimals = settings.settings().first().currency.decimals
                    currencyDecimals = decimals
                    val aliases = accounts.aliases(editId)
                    val a = existing.account
                    setFields(
                        AccountFormFields(
                            name = a.name,
                            type = a.type,
                            provider = a.provider,
                            last4 = a.last4.orEmpty(),
                            creditLimitText = a.creditLimitMinor?.let { AmountInput.fromMinor(it, decimals, '.') }.orEmpty(),
                            principalText = a.principalMinor?.let { AmountInput.fromMinor(it, decimals, '.') }.orEmpty(),
                            statementDate = a.statementDate,
                            dueDayText = a.dueDay?.toString().orEmpty(),
                            aliases = aliases,
                            touched = false,
                        ),
                    )
                    refreshProviderSuggestions(a.provider)
                }
                _state.update { it.copy(loaded = true, typeFamilyLocked = locked, typeSideLocked = sideLocked) }
            }
        }
    }

    fun setName(text: String) {
        edit { it.copy(name = text) }
        clearError(AccountFieldError.NAME_BLANK)
        clearError(AccountFieldError.NAME_HAS_FULL_NUMBER)
    }

    fun setType(type: AccountType) {
        val s = _state.value
        if (type !in s.allowedTypes) return
        edit { fields ->
            fields.copy(
                type = type,
                balanceNegative = if (type.family == AccountFamily.ASSET) fields.balanceNegative else false,
                openingIsAvailableCredit = if (type.family == AccountFamily.REVOLVING) fields.openingIsAvailableCredit else false,
            )
        }
        _state.update {
            it.copy(
                fieldErrors = it.fieldErrors - setOf(
                    AccountFieldError.TYPE_FAMILY_LOCKED,
                    AccountFieldError.TYPE_SIDE_LOCKED,
                    AccountFieldError.CREDIT_LIMIT_INVALID,
                    AccountFieldError.PRINCIPAL_NOT_POSITIVE,
                    AccountFieldError.AVAILABLE_CREDIT_NOT_FOR_TYPE,
                ),
            )
        }
        refreshRevolvingPreview()
    }

    fun setProvider(text: String) {
        edit { it.copy(provider = text) }
        clearError(AccountFieldError.PROVIDER_BLANK)
        clearError(AccountFieldError.PROVIDER_HAS_FULL_NUMBER)
        refreshProviderSuggestions(text)
    }

    /** Only digits up to 4 characters are accepted (Requirement 67.2). */
    fun setLast4(text: String) {
        if (text.length <= 4 && text.all { it in '0'..'9' }) {
            edit { it.copy(last4 = text) }
            clearError(AccountFieldError.LAST4_NOT_FOUR_DIGITS)
        }
    }

    fun setBalanceText(text: String, currency: CurrencyInfo) {
        currencyDecimals = currency.decimals
        if (AmountInput.accepts(text, currency.decimals)) {
            edit { it.copy(balanceText = text) }
            _state.update {
                it.copy(
                    fieldErrors = it.fieldErrors - setOf(
                        AccountFieldError.BALANCE_MISSING,
                        AccountFieldError.AVAILABLE_CREDIT_NOT_FOR_TYPE,
                    ),
                    tooLargeFields = it.tooLargeFields - AccountAmountField.BALANCE,
                )
            }
            refreshRevolvingPreview()
        }
    }

    fun setBalanceNegative(negative: Boolean) {
        edit { it.copy(balanceNegative = negative) }
    }

    fun setOpeningIsAvailableCredit(isAvailableCredit: Boolean) {
        edit { it.copy(openingIsAvailableCredit = isAvailableCredit) }
        clearError(AccountFieldError.AVAILABLE_CREDIT_NOT_FOR_TYPE)
        refreshRevolvingPreview()
    }

    fun setCreditLimitText(text: String, currency: CurrencyInfo) {
        currencyDecimals = currency.decimals
        if (AmountInput.accepts(text, currency.decimals)) {
            edit { it.copy(creditLimitText = text) }
            _state.update {
                it.copy(
                    fieldErrors = it.fieldErrors - AccountFieldError.CREDIT_LIMIT_INVALID,
                    tooLargeFields = it.tooLargeFields - AccountAmountField.CREDIT_LIMIT,
                )
            }
            refreshRevolvingPreview()
        }
    }

    fun setPrincipalText(text: String, currency: CurrencyInfo) {
        currencyDecimals = currency.decimals
        if (AmountInput.accepts(text, currency.decimals)) {
            edit { it.copy(principalText = text) }
            _state.update {
                it.copy(
                    fieldErrors = it.fieldErrors - AccountFieldError.PRINCIPAL_NOT_POSITIVE,
                    tooLargeFields = it.tooLargeFields - AccountAmountField.PRINCIPAL,
                )
            }
        }
    }

    fun setStatementDate(date: LocalDate?) {
        edit { it.copy(statementDate = date) }
    }

    fun setDueDayText(text: String) {
        if (text.length <= 2 && text.all { it in '0'..'9' }) {
            edit { it.copy(dueDayText = text) }
            clearError(AccountFieldError.DUE_DAY_OUT_OF_RANGE)
        }
    }

    fun toggleAppAlias(packageName: String) {
        edit { fields ->
            val exists = fields.aliases.any { it.kind == MatcherKind.APP && it.value == packageName }
            val updated = if (exists) {
                fields.aliases.filterNot { it.kind == MatcherKind.APP && it.value == packageName }
            } else {
                val apps = fields.aliases.filter { it.kind == MatcherKind.APP } + AccountAlias(MatcherKind.APP, packageName)
                val keywords = fields.aliases.filter { it.kind == MatcherKind.KEYWORD }
                apps + keywords
            }
            fields.copy(aliases = updated)
        }
    }

    /**
     * Adds a keyword. False means it was not added and the screen keeps the text: it is blank, or it has
     * 8 or more digits in a run, which also sets [AccountFieldError.KEYWORD_HAS_FULL_NUMBER] (Requirement 67.2).
     */
    fun addKeywordAlias(raw: String): Boolean {
        val value = raw.trim().replace(WHITESPACE, " ")
        if (value.isEmpty()) return false
        if (AccountRules.hasFullNumber(value)) {
            _state.update { it.copy(fieldErrors = it.fieldErrors + AccountFieldError.KEYWORD_HAS_FULL_NUMBER) }
            return false
        }
        clearError(AccountFieldError.KEYWORD_HAS_FULL_NUMBER)
        val lower = value.lowercase(Locale.ROOT)
        if (_state.value.fields.aliases.any { it.kind == MatcherKind.KEYWORD && it.value.lowercase(Locale.ROOT) == lower }) {
            return true
        }
        edit { fields -> fields.copy(aliases = fields.aliases + AccountAlias(MatcherKind.KEYWORD, value)) }
        return true
    }

    /** The keyword box changed: the full-number message no longer applies to what is typed. */
    fun onKeywordTextChanged() = clearError(AccountFieldError.KEYWORD_HAS_FULL_NUMBER)

    fun removeAlias(alias: AccountAlias) {
        edit { fields -> fields.copy(aliases = fields.aliases.filterNot { it == alias }) }
        if (_state.value.fields.aliases.none { it.kind == MatcherKind.KEYWORD && AccountRules.hasFullNumber(it.value) }) {
            clearError(AccountFieldError.KEYWORD_HAS_FULL_NUMBER)
        }
    }

    fun save(currency: CurrencyInfo) {
        currencyDecimals = currency.decimals
        val s = _state.value
        if (s.saving) return
        val f = s.fields
        val isEdit = editId != null

        val balanceMinor = AmountInput.toMinor(f.balanceText, currency.decimals)
        val creditLimitMinor = AmountInput.toMinor(f.creditLimitText, currency.decimals)
        val principalMinor = AmountInput.toMinor(f.principalText, currency.decimals)

        val tooLarge = buildSet {
            if (!isEdit && balanceMinor != null && balanceMinor > AmountRules.MAX_MINOR) add(AccountAmountField.BALANCE)
            if (f.type.family == AccountFamily.REVOLVING && creditLimitMinor != null && creditLimitMinor > AmountRules.MAX_MINOR) {
                add(AccountAmountField.CREDIT_LIMIT)
            }
            if (f.type.family == AccountFamily.LOAN && principalMinor != null && principalMinor > AmountRules.MAX_MINOR) {
                add(AccountAmountField.PRINCIPAL)
            }
        }

        val form = AccountForm(
            name = f.name,
            type = f.type,
            provider = f.provider,
            last4 = f.last4.ifBlank { null },
            creditLimitMinor = creditLimitMinor,
            principalMinor = principalMinor,
            statementDate = f.statementDate,
            dueDay = f.dueDayText.toIntOrNull(),
            aliases = f.aliases,
        )

        val opening = if (isEdit || balanceMinor == null || AccountAmountField.BALANCE in tooLarge) {
            null
        } else {
            val signedMinor = if (f.type.family == AccountFamily.ASSET && f.balanceNegative && balanceMinor > 0L) {
                -balanceMinor
            } else {
                balanceMinor
            }
            OpeningBalance(
                minor = signedMinor,
                isAvailableCredit = f.type.family == AccountFamily.REVOLVING && f.openingIsAvailableCredit,
            )
        }

        if (tooLarge.isNotEmpty()) {
            val errors = AccountRules.validate(AccountRules.clean(form), opening, requireOpening = !isEdit)
                .filterNot { it == AccountFieldError.BALANCE_MISSING && AccountAmountField.BALANCE in tooLarge }
                .filterNot { it == AccountFieldError.CREDIT_LIMIT_INVALID && AccountAmountField.CREDIT_LIMIT in tooLarge }
                .filterNot { it == AccountFieldError.PRINCIPAL_NOT_POSITIVE && AccountAmountField.PRINCIPAL in tooLarge }
                .toSet()
            _state.update { it.copy(fieldErrors = errors, tooLargeFields = tooLarge) }
            return
        }

        _state.update { it.copy(saving = true, fieldErrors = emptySet(), tooLargeFields = emptySet()) }
        viewModelScope.launch {
            val result = if (editId == null) {
                accounts.add(form, opening)
            } else {
                accounts.update(editId, form)
            }
            when (result) {
                is AccountSaveResult.Saved -> {
                    _state.update { it.copy(saving = false) }
                    _events.send(AccountFormEvent.Saved(result.accountId))
                }
                is AccountSaveResult.Invalid -> {
                    _state.update {
                        it.copy(
                            saving = false,
                            fieldErrors = result.errors.toSet(),
                            typeFamilyLocked = it.typeFamilyLocked || AccountFieldError.TYPE_FAMILY_LOCKED in result.errors,
                            typeSideLocked = it.typeSideLocked || AccountFieldError.TYPE_SIDE_LOCKED in result.errors,
                        )
                    }
                }
                AccountSaveResult.NotFound -> {
                    _state.update { it.copy(saving = false, notFound = true) }
                    _events.send(AccountFormEvent.NotFound)
                }
                AccountSaveResult.StorageFull -> {
                    _state.update { it.copy(saving = false) }
                    _events.send(AccountFormEvent.SaveFailed(storageFull = true))
                }
                AccountSaveResult.Failed -> {
                    _state.update { it.copy(saving = false) }
                    _events.send(AccountFormEvent.SaveFailed(storageFull = false))
                }
            }
        }
    }

    private fun refreshProviderSuggestions(query: String) {
        suggestionsJob?.cancel()
        suggestionsJob = viewModelScope.launch {
            val suggestions = accounts.providerSuggestions(query)
            _state.update { it.copy(providerSuggestions = suggestions) }
        }
    }

    private fun refreshRevolvingPreview() {
        val f = _state.value.fields
        val preview = computeRevolvingPreview(f, currencyDecimals)
        _state.update { it.copy(revolvingPreview = preview) }
    }

    private fun computeRevolvingPreview(f: AccountFormFields, decimals: Int): AccountBalance? {
        if (editId != null || f.type.family != AccountFamily.REVOLVING) return null
        val limit = AmountInput.toMinor(f.creditLimitText, decimals) ?: return null
        val openingMinor = AmountInput.toMinor(f.balanceText, decimals) ?: return null
        if (limit <= 0L || limit > AmountRules.MAX_MINOR || openingMinor > AmountRules.MAX_MINOR) return null
        val opening = OpeningBalance(openingMinor, isAvailableCredit = f.openingIsAvailableCredit)
        val anchor = AccountRules.anchorMinor(AccountForm("", f.type, "", creditLimitMinor = limit), opening)
        return AccountBalances.compute(AccountTerms(f.type, anchor, creditLimitMinor = limit), null, time.today())
    }

    private fun clearError(error: AccountFieldError) {
        if (error in _state.value.fieldErrors) {
            _state.update { it.copy(fieldErrors = it.fieldErrors - error) }
        }
    }

    private fun edit(change: (AccountFormFields) -> AccountFormFields) {
        setFields(change(_state.value.fields).copy(touched = true))
    }

    private fun setFields(fields: AccountFormFields) {
        _state.update { it.copy(fields = fields) }
        handle[KEY_NAME] = fields.name
        handle[KEY_TYPE] = fields.type.stored
        handle[KEY_PROVIDER] = fields.provider
        handle[KEY_LAST4] = fields.last4
        handle[KEY_BALANCE] = fields.balanceText
        handle[KEY_BALANCE_NEG] = fields.balanceNegative
        handle[KEY_AVAILABLE_MODE] = fields.openingIsAvailableCredit
        handle[KEY_LIMIT] = fields.creditLimitText
        handle[KEY_PRINCIPAL] = fields.principalText
        handle[KEY_STATEMENT_DATE] = fields.statementDate?.toEpochDay()
        handle[KEY_DUE_DAY] = fields.dueDayText
        handle[KEY_ALIASES] = ArrayList(fields.aliases.map { "${it.kind.stored}:${it.value}" })
        handle[KEY_TOUCHED] = fields.touched
    }

    private fun restoreOrBlank(): AccountFormFields {
        val typeStored = handle.get<String>(KEY_TYPE) ?: return AccountFormFields()
        val storedAliases = handle.get<ArrayList<String>>(KEY_ALIASES).orEmpty().mapNotNull { entry ->
            val sep = entry.indexOf(':')
            if (sep <= 0 || sep >= entry.lastIndex) null
            else runCatching { AccountAlias(MatcherKind.from(entry.substring(0, sep)), entry.substring(sep + 1)) }.getOrNull()
        }
        return AccountFormFields(
            name = handle[KEY_NAME] ?: "",
            type = AccountType.from(typeStored),
            provider = handle[KEY_PROVIDER] ?: "",
            last4 = handle[KEY_LAST4] ?: "",
            balanceText = handle[KEY_BALANCE] ?: "",
            balanceNegative = handle[KEY_BALANCE_NEG] ?: false,
            openingIsAvailableCredit = handle[KEY_AVAILABLE_MODE] ?: false,
            creditLimitText = handle[KEY_LIMIT] ?: "",
            principalText = handle[KEY_PRINCIPAL] ?: "",
            statementDate = handle.get<Long>(KEY_STATEMENT_DATE)?.let(LocalDate::ofEpochDay),
            dueDayText = handle[KEY_DUE_DAY] ?: "",
            aliases = storedAliases,
            touched = handle[KEY_TOUCHED] ?: false,
        )
    }

    private companion object {
        val WHITESPACE = Regex("\\s+")
        const val KEY_NAME = "acc_name"
        const val KEY_TYPE = "acc_type"
        const val KEY_PROVIDER = "acc_provider"
        const val KEY_LAST4 = "acc_last4"
        const val KEY_BALANCE = "acc_balance"
        const val KEY_BALANCE_NEG = "acc_balance_neg"
        const val KEY_AVAILABLE_MODE = "acc_available_mode"
        const val KEY_LIMIT = "acc_limit"
        const val KEY_PRINCIPAL = "acc_principal"
        const val KEY_STATEMENT_DATE = "acc_statement_date"
        const val KEY_DUE_DAY = "acc_due_day"
        const val KEY_ALIASES = "acc_aliases"
        const val KEY_TOUCHED = "acc_touched"
    }
}
