package com.normans.financetracker.ui.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.core.log.AppLog
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountWithBalance
import com.normans.financetracker.data.RestoreResult
import com.normans.financetracker.domain.AccountFamily
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AccountsUiState(
    val loading: Boolean = true,
    val error: Boolean = false,
    val assets: List<AccountWithBalance> = emptyList(),
    val debts: List<AccountWithBalance> = emptyList(),
    val archived: List<AccountWithBalance> = emptyList(),
    val restoringIds: Set<String> = emptySet(),
) {
    val isEmpty: Boolean
        get() = !loading && !error && assets.isEmpty() && debts.isEmpty() && archived.isEmpty()

    val isAllArchived: Boolean
        get() = !loading && !error && assets.isEmpty() && debts.isEmpty() && archived.isNotEmpty()
}

sealed interface AccountsEvent {
    data object Restored : AccountsEvent
    data object NotFound : AccountsEvent
    data class RestoreFailed(val storageFull: Boolean) : AccountsEvent
}

/** Observes active and archived accounts grouped into Assets, Debt, and Archived (Requirements 66–69, 73). */
class AccountsViewModel(private val accounts: AccountRepository) : ViewModel() {
    private val retry = MutableStateFlow(0)
    private val restoringIds = MutableStateFlow<Set<String>>(emptySet())

    private val _events = Channel<AccountsEvent>(Channel.BUFFERED)
    val events: Flow<AccountsEvent> = _events.receiveAsFlow()

    val state: StateFlow<AccountsUiState> = retry
        .flatMapLatest { content() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountsUiState())

    private fun content(): Flow<AccountsUiState> = combine(
        accounts.observeAccounts(includeArchived = true),
        restoringIds,
    ) { list, restoring ->
        val (archived, active) = list.partition { it.account.archived }
        val (assets, debts) = active.partition { it.account.type.family == AccountFamily.ASSET }
        AccountsUiState(
            loading = false,
            assets = assets,
            debts = debts,
            archived = archived,
            restoringIds = restoring,
        )
    }.catch { e ->
        AppLog.warn("accounts_read_failed", e)
        emit(AccountsUiState(loading = false, error = true))
    }

    fun retry() {
        retry.value++
    }

    fun restore(accountId: String) {
        if (accountId in restoringIds.value) return
        restoringIds.update { it + accountId }
        viewModelScope.launch {
            val result = try {
                accounts.restore(accountId)
            } finally {
                restoringIds.update { it - accountId }
            }
            when (result) {
                RestoreResult.Restored,
                RestoreResult.AlreadyActive,
                -> _events.send(AccountsEvent.Restored)
                RestoreResult.NotFound -> _events.send(AccountsEvent.NotFound)
                RestoreResult.StorageFull -> _events.send(AccountsEvent.RestoreFailed(storageFull = true))
                RestoreResult.Failed -> _events.send(AccountsEvent.RestoreFailed(storageFull = false))
            }
        }
    }
}
