package com.normans.financetracker.ui.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.core.log.AppLog
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountWithBalance
import com.normans.financetracker.domain.AccountFamily
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class AccountsUiState(
    val loading: Boolean = true,
    val error: Boolean = false,
    val assets: List<AccountWithBalance> = emptyList(),
    val debts: List<AccountWithBalance> = emptyList(),
) {
    val isEmpty: Boolean get() = !loading && !error && assets.isEmpty() && debts.isEmpty()
}

/** Observes active accounts grouped into Assets and Debt (Requirements 66–69). */
class AccountsViewModel(private val accounts: AccountRepository) : ViewModel() {
    private val retry = MutableStateFlow(0)

    val state: StateFlow<AccountsUiState> = retry
        .flatMapLatest { content() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountsUiState())

    private fun content(): Flow<AccountsUiState> = accounts
        .observeAccounts(includeArchived = false)
        .map { list ->
            val (assets, debts) = list.partition { it.account.type.family == AccountFamily.ASSET }
            AccountsUiState(loading = false, assets = assets, debts = debts)
        }
        .catch { e ->
            AppLog.warn("accounts_read_failed", e)
            emit(AccountsUiState(loading = false, error = true))
        }

    fun retry() {
        retry.value++
    }
}
