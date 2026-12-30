package com.normans.financetracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.R
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.core.money.CurrencyInfo
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AppSettings
import com.normans.financetracker.data.CategoryRepository
import com.normans.financetracker.data.LedgerRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.WriteResult
import com.normans.financetracker.data.db.CategoryEntity
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.domain.WeekStart
import com.normans.financetracker.ui.UserMessage
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Every control writes at once; a failed write reports and the control re-reads the stored value. */
class SettingsViewModel(private val repo: SettingsRepository) : ViewModel() {
    val settings: StateFlow<AppSettings?> = repo.settings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _failures = Channel<UserMessage>(Channel.BUFFERED)
    /** Emits when a setting could not be saved, so the screen can revert local field state. */
    val failures: Flow<UserMessage> = _failures.receiveAsFlow()

    private fun write(block: suspend () -> WriteResult) {
        viewModelScope.launch {
            if (block() != WriteResult.Success) _failures.send(UserMessage(R.string.msg_setting_failed))
        }
    }

    fun setDisplayName(name: String) = write { repo.setDisplayName(name) }
    fun setWeekStart(weekStart: WeekStart) = write { repo.setWeekStart(weekStart) }
    fun setTheme(theme: ThemeSetting) = write { repo.setTheme(theme) }
    fun setSymbolAfter(after: Boolean) = write { repo.setSymbolAfter(after) }
}

/** Sample shown in Settings › Preview: 1,240.50 cut to the currency's decimal places. */
fun previewMinor(currency: CurrencyInfo): Long {
    var minor = 1_240L
    repeat(currency.decimals) { minor *= 10 }
    if (currency.decimals >= 2) {
        var cents = 50L
        repeat(currency.decimals - 2) { cents *= 10 }
        minor += cents
    }
    return minor
}

data class PendingSwitch(val target: CurrencyInfo, val exampleMinor: Long)

data class CurrencyPickerState(
    val query: String = "",
    val results: List<CurrencyInfo> = CurrencyCatalog.pickerOrder(),
    val current: AppSettings? = null,
    val pending: PendingSwitch? = null,
)

sealed interface PickerEvent {
    data object Done : PickerEvent
    data object Failed : PickerEvent
}

/**
 * Picks the one ledger currency. With ledger rows or any account stored (archived ones too), the person
 * confirms first; the switch changes only the code and symbol position and never converts amounts
 * (PRD §8.4; UI.md §9 option (a); Requirement 66.7). [accounts] is null only in Phase 1 tests.
 */
class CurrencyPickerViewModel(
    private val settings: SettingsRepository,
    private val ledger: LedgerRepository,
    private val accounts: AccountRepository? = null,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val pending = MutableStateFlow<PendingSwitch?>(null)

    val state: StateFlow<CurrencyPickerState> = combine(query, settings.settings(), pending) { q, s, p ->
        CurrencyPickerState(query = q, results = CurrencyCatalog.search(q), current = s, pending = p)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CurrencyPickerState())

    private val _events = Channel<PickerEvent>(Channel.BUFFERED)
    val events: Flow<PickerEvent> = _events.receiveAsFlow()

    fun setQuery(text: String) {
        query.value = text
    }

    fun pick(currency: CurrencyInfo) {
        viewModelScope.launch {
            val current = settings.settings().first()
            if (current.currency.code == currency.code) {
                _events.send(PickerEvent.Done)
                return@launch
            }
            val hasRows = ledger.hasAny().first()
            val accountBalances = accounts?.observeAccounts(includeArchived = true)?.first().orEmpty()
            if (!hasRows && accountBalances.isEmpty()) {
                apply(currency)
            } else {
                val example = if (hasRows) {
                    val balance = ledger.balance().first()
                    if (balance != 0L) balance else ledger.latestAmount() ?: 0L
                } else {
                    // Only accounts exist: the first account (oldest first) whose balance or outstanding amount is not zero.
                    accountBalances.firstNotNullOfOrNull { a ->
                        (a.balance.balanceMinor ?: a.balance.outstandingMinor)?.takeIf { it != 0L }
                    } ?: 0L
                }
                pending.value = PendingSwitch(currency, example)
            }
        }
    }

    fun confirm() {
        val target = pending.value?.target ?: return
        pending.value = null
        viewModelScope.launch { apply(target) }
    }

    fun cancel() {
        pending.value = null
    }

    private suspend fun apply(currency: CurrencyInfo) {
        val result = settings.setCurrency(currency)
        _events.send(if (result == WriteResult.Success) PickerEvent.Done else PickerEvent.Failed)
    }
}

/** Rename and hide built-in categories (UI.md §6.3). */
class CategoriesViewModel(private val repo: CategoryRepository) : ViewModel() {
    val byKind: StateFlow<Map<TxType, List<CategoryEntity>>> = repo.categories()
        .map { list -> list.groupBy { it.kind } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _failures = Channel<UserMessage>(Channel.BUFFERED)
    val failures: Flow<UserMessage> = _failures.receiveAsFlow()

    /** Returns false (and writes nothing) when the trimmed name is empty. */
    fun rename(id: String, name: String): Boolean {
        if (name.isBlank()) return false
        viewModelScope.launch {
            if (repo.rename(id, name) != WriteResult.Success) _failures.send(UserMessage(R.string.msg_setting_failed))
        }
        return true
    }

    fun setVisible(id: String, visible: Boolean) {
        viewModelScope.launch {
            if (repo.setHidden(id, !visible) != WriteResult.Success) _failures.send(UserMessage(R.string.msg_setting_failed))
        }
    }
}
