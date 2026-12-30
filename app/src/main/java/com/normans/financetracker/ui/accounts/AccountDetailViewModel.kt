package com.normans.financetracker.ui.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.core.log.AppLog
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountTransactionRow
import com.normans.financetracker.data.AccountWithBalance
import com.normans.financetracker.domain.MatcherKind
import com.normans.financetracker.ui.capture.InstalledApps
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AccountDetailUiState(
    val loading: Boolean = true,
    val error: Boolean = false,
    val account: AccountWithBalance? = null,
    val aliases: List<String> = emptyList(),
    val transactions: List<AccountTransactionRow> = emptyList(),
)

/** Observes one account, its resolved aliases, and its transactions (UI.md §P2.4). */
class AccountDetailViewModel(
    private val accountId: String,
    private val accounts: AccountRepository,
    private val installedApps: InstalledApps,
) : ViewModel() {
    private val retry = MutableStateFlow(0)
    private val appLabels = MutableStateFlow<Map<String, String>>(emptyMap())

    init {
        viewModelScope.launch {
            val loaded = runCatching { installedApps.load() }.getOrDefault(emptyList())
            appLabels.value = loaded.associate { it.packageName to it.label }
        }
    }

    val state: StateFlow<AccountDetailUiState> = retry
        .flatMapLatest { content() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountDetailUiState())

    private fun content(): Flow<AccountDetailUiState> {
        val accountAndAliases = accounts.observeAccount(accountId).mapLatest { acc ->
            acc to if (acc != null) accounts.aliases(accountId) else emptyList()
        }
        return combine(
            accountAndAliases,
            accounts.observeTransactions(accountId),
            appLabels,
        ) { (account, rawAliases), rows, labels ->
            val resolvedAliases = rawAliases.map { alias ->
                if (alias.kind == MatcherKind.APP) labels[alias.value] ?: alias.value else alias.value
            }
            AccountDetailUiState(
                loading = false,
                account = account,
                aliases = resolvedAliases,
                transactions = rows,
            )
        }.catch { e ->
            AppLog.warn("account_detail_read_failed", e)
            emit(AccountDetailUiState(loading = false, error = true))
        }
    }

    fun retry() {
        retry.value++
    }
}
