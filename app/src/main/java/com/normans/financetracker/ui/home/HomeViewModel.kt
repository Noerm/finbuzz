package com.normans.financetracker.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.core.log.AppLog
import com.normans.financetracker.data.LedgerRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.db.MonthTotals
import com.normans.financetracker.data.db.TransactionListRow
import com.normans.financetracker.domain.TxType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.YearMonth

data class HomeUiState(
    val loading: Boolean = true,
    val error: Boolean = false,
    val greetingName: String? = null,
    val month: YearMonth,
    val isCurrentMonth: Boolean = true,
    val balanceMinor: Long? = null,
    val totals: MonthTotals? = null,
    val filter: TxType? = null,
    val rows: List<TransactionListRow> = emptyList(),
) {
    /** No rows in the month at all (distinct from an empty filter, UI.md §3). */
    val monthEmpty: Boolean get() = totals != null && totals.rowCount == 0
    val filterEmpty: Boolean get() = totals != null && totals.rowCount > 0 && rows.isEmpty()
}

/** Home reads everything from database flows, so add, edit, delete, and import show up on their own. */
class HomeViewModel(
    private val ledger: LedgerRepository,
    private val settings: SettingsRepository,
    private val selectedMonth: StateFlow<YearMonth>,
    private val currentMonth: () -> YearMonth,
) : ViewModel() {
    private val filter = MutableStateFlow<TxType?>(null)
    private val retry = MutableStateFlow(0)

    val state: StateFlow<HomeUiState> = retry
        .flatMapLatest { content() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState(month = selectedMonth.value))

    private fun content(): Flow<HomeUiState> {
        val totals = selectedMonth.flatMapLatest { ledger.monthTotals(it) }
        val rows = combine(selectedMonth, filter) { m, f -> m to f }
            .flatMapLatest { (m, f) -> ledger.monthList(m, f).map { Triple(m, f, it) } }
        return combine(settings.settings(), ledger.balance(), totals, rows) { s, balance, t, (m, f, list) ->
            HomeUiState(
                loading = false,
                greetingName = s.greetingName,
                month = m,
                isCurrentMonth = m == currentMonth(),
                balanceMinor = balance,
                totals = t,
                filter = f,
                rows = list,
            )
        }.catch { e ->
            AppLog.warn("home_read_failed", e)
            emit(HomeUiState(loading = false, error = true, month = selectedMonth.value, filter = filter.value))
        }
    }

    fun setFilter(type: TxType?) {
        filter.value = type
    }

    fun retry() {
        retry.value++
    }
}
