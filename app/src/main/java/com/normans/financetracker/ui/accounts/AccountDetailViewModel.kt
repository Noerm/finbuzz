package com.normans.financetracker.ui.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.account.AdjustError
import com.normans.financetracker.account.AdjustmentPlan
import com.normans.financetracker.account.OpeningBalance
import com.normans.financetracker.core.log.AppLog
import com.normans.financetracker.core.money.AmountInput
import com.normans.financetracker.core.money.AmountRules
import com.normans.financetracker.core.money.CurrencyInfo
import com.normans.financetracker.data.AccountRemovalPreview
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountTransactionRow
import com.normans.financetracker.data.AccountWithBalance
import com.normans.financetracker.data.AdjustBalanceResult
import com.normans.financetracker.data.AdjustPreviewResult
import com.normans.financetracker.data.ArchiveResult
import com.normans.financetracker.data.DeleteAccountResult
import com.normans.financetracker.data.DeleteAndUnassignResult
import com.normans.financetracker.data.RemovalPreviewResult
import com.normans.financetracker.data.RestoreResult
import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.domain.MatcherKind
import com.normans.financetracker.ui.capture.InstalledApps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AccountDetailUiState(
    val loading: Boolean = true,
    val error: Boolean = false,
    val account: AccountWithBalance? = null,
    val aliases: List<String> = emptyList(),
    val transactions: List<AccountTransactionRow> = emptyList(),
)

enum class AdjustInputError { EMPTY, TOO_LARGE }

data class AdjustPreview(
    val plan: AdjustmentPlan,
    val rowsBecomingHistoryOnly: Int,
)

data class AdjustDialogState(
    val open: Boolean = false,
    val amountText: String = "",
    val isNegative: Boolean = false,
    val isAvailableCredit: Boolean = false,
    val preview: AdjustPreview? = null,
    val inputError: AdjustInputError? = null,
    val adjustError: AdjustError? = null,
    val saving: Boolean = false,
)

sealed interface RemovalDialog {
    val preview: AccountRemovalPreview

    data class ArchiveConfirm(override val preview: AccountRemovalPreview) : RemovalDialog
    data class DeleteEmptyConfirm(override val preview: AccountRemovalPreview) : RemovalDialog
    data class RetireChoices(override val preview: AccountRemovalPreview) : RemovalDialog
    data class DeleteAndUnassignConfirm(override val preview: AccountRemovalPreview) : RemovalDialog
}

data class RemovalUiState(
    val dialog: RemovalDialog? = null,
    val working: Boolean = false,
)

sealed interface AccountDetailEvent {
    data class Adjusted(
        val result: AdjustBalanceResult.Adjusted,
        val enteredAvailableCredit: Boolean,
    ) : AccountDetailEvent

    data class AdjustFailed(val storageFull: Boolean) : AccountDetailEvent
    data object Archived : AccountDetailEvent
    data object Restored : AccountDetailEvent
    data object Deleted : AccountDetailEvent
    data class DeletedAndUnassigned(val rowsUnassigned: Int, val adjustmentsDeleted: Int) : AccountDetailEvent
    data class UpdateFailed(val storageFull: Boolean) : AccountDetailEvent
    data object AccountNotFound : AccountDetailEvent
}

/** Observes one account, its resolved aliases, transactions, Adjust Balance, and archive/delete state (UI.md §P2.4). */
class AccountDetailViewModel(
    private val accountId: String,
    private val accounts: AccountRepository,
    private val installedApps: InstalledApps,
) : ViewModel() {
    private val retry = MutableStateFlow(0)
    private val appLabels = MutableStateFlow<Map<String, String>>(emptyMap())
    private var previewJob: Job? = null

    private val _adjustState = MutableStateFlow(AdjustDialogState())
    val adjustState: StateFlow<AdjustDialogState> = _adjustState.asStateFlow()

    private val _removalState = MutableStateFlow(RemovalUiState())
    val removalState: StateFlow<RemovalUiState> = _removalState.asStateFlow()

    private val _events = Channel<AccountDetailEvent>(Channel.BUFFERED)
    val events: Flow<AccountDetailEvent> = _events.receiveAsFlow()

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

    fun openAdjustBalance() {
        if (state.value.account?.account?.archived == true) return
        previewJob?.cancel()
        _adjustState.value = AdjustDialogState(open = true)
    }

    fun dismissAdjustBalance() {
        if (_adjustState.value.saving) return
        previewJob?.cancel()
        _adjustState.value = AdjustDialogState()
    }

    fun setAdjustAmount(text: String, currency: CurrencyInfo) {
        if (!AmountInput.accepts(text, currency.decimals)) return
        _adjustState.update {
            it.copy(
                amountText = text,
                inputError = null,
                adjustError = null,
            )
        }
        refreshAdjustPreview(currency)
    }

    fun setAdjustNegative(negative: Boolean, currency: CurrencyInfo) {
        _adjustState.update {
            it.copy(
                isNegative = negative,
                inputError = null,
                adjustError = null,
            )
        }
        refreshAdjustPreview(currency)
    }

    fun setAdjustAvailableCredit(available: Boolean, currency: CurrencyInfo) {
        _adjustState.update {
            it.copy(
                isAvailableCredit = available,
                inputError = null,
                adjustError = null,
            )
        }
        refreshAdjustPreview(currency)
    }

    fun confirmAdjustBalance(currency: CurrencyInfo) {
        val current = _adjustState.value
        if (!current.open || current.saving) return
        val minor = AmountInput.toMinor(current.amountText, currency.decimals)
        if (minor == null) {
            _adjustState.update { it.copy(inputError = AdjustInputError.EMPTY, preview = null) }
            return
        }
        if (minor > AmountRules.MAX_MINOR) {
            _adjustState.update { it.copy(inputError = AdjustInputError.TOO_LARGE, preview = null) }
            return
        }
        val cachedFamily = state.value.account?.account?.type?.family
        previewJob?.cancel()
        _adjustState.update { it.copy(saving = true, inputError = null, adjustError = null) }
        viewModelScope.launch {
            val family = cachedFamily ?: accounts.observeAccount(accountId).first()?.account?.type?.family
            if (family == null) {
                _adjustState.value = AdjustDialogState()
                _events.send(AccountDetailEvent.AccountNotFound)
                return@launch
            }
            val entry = buildEntry(family, minor, current.isNegative, current.isAvailableCredit)
            when (val result = accounts.adjustBalance(accountId, entry)) {
                is AdjustBalanceResult.Adjusted -> {
                    _adjustState.value = AdjustDialogState()
                    _events.send(AccountDetailEvent.Adjusted(result, enteredAvailableCredit = entry.isAvailableCredit))
                }
                is AdjustBalanceResult.Invalid -> {
                    _adjustState.update { it.copy(saving = false, adjustError = result.error) }
                }
                AdjustBalanceResult.AccountNotFound -> {
                    _adjustState.value = AdjustDialogState()
                    _events.send(AccountDetailEvent.AccountNotFound)
                }
                AdjustBalanceResult.StorageFull -> {
                    _adjustState.update { it.copy(saving = false) }
                    _events.send(AccountDetailEvent.AdjustFailed(storageFull = true))
                }
                AdjustBalanceResult.Failed -> {
                    _adjustState.update { it.copy(saving = false) }
                    _events.send(AccountDetailEvent.AdjustFailed(storageFull = false))
                }
            }
        }
    }

    fun requestArchive() {
        if (_removalState.value.working) return
        _removalState.update { it.copy(working = true) }
        viewModelScope.launch {
            val result = loadRemovalPreview() ?: return@launch
            when (result) {
                RemovalPreviewResult.NotFound -> {
                    _removalState.value = RemovalUiState()
                    _events.send(AccountDetailEvent.AccountNotFound)
                }
                is RemovalPreviewResult.Ready -> {
                    if (result.preview.archived) {
                        _removalState.value = RemovalUiState()
                        _events.send(AccountDetailEvent.Archived)
                    } else {
                        _removalState.value = RemovalUiState(
                            dialog = RemovalDialog.ArchiveConfirm(result.preview),
                            working = false,
                        )
                    }
                }
            }
        }
    }

    fun requestDelete() {
        if (_removalState.value.working) return
        _removalState.update { it.copy(working = true) }
        viewModelScope.launch {
            val result = loadRemovalPreview() ?: return@launch
            when (result) {
                RemovalPreviewResult.NotFound -> {
                    _removalState.value = RemovalUiState()
                    _events.send(AccountDetailEvent.AccountNotFound)
                }
                is RemovalPreviewResult.Ready -> {
                    _removalState.value = RemovalUiState(
                        dialog = dialogForDelete(result.preview),
                        working = false,
                    )
                }
            }
        }
    }

    fun proceedToDeleteAndUnassign() {
        val current = _removalState.value
        if (current.working) return
        val retire = current.dialog as? RemovalDialog.RetireChoices ?: return
        _removalState.value = RemovalUiState(
            dialog = RemovalDialog.DeleteAndUnassignConfirm(retire.preview),
            working = false,
        )
    }

    fun dismissRemovalDialog() {
        if (_removalState.value.working) return
        _removalState.value = RemovalUiState()
    }

    fun confirmArchive() {
        if (_removalState.value.working) return
        _removalState.update { it.copy(working = true) }
        viewModelScope.launch {
            when (accounts.archive(accountId)) {
                ArchiveResult.Archived,
                ArchiveResult.AlreadyArchived,
                -> {
                    _removalState.value = RemovalUiState()
                    _events.send(AccountDetailEvent.Archived)
                }
                ArchiveResult.NotFound -> {
                    _removalState.value = RemovalUiState()
                    _events.send(AccountDetailEvent.AccountNotFound)
                }
                ArchiveResult.StorageFull -> {
                    _removalState.update { it.copy(working = false) }
                    _events.send(AccountDetailEvent.UpdateFailed(storageFull = true))
                }
                ArchiveResult.Failed -> {
                    _removalState.update { it.copy(working = false) }
                    _events.send(AccountDetailEvent.UpdateFailed(storageFull = false))
                }
            }
        }
    }

    fun restoreAccount() {
        if (_removalState.value.working) return
        _removalState.update { it.copy(working = true) }
        viewModelScope.launch {
            when (accounts.restore(accountId)) {
                RestoreResult.Restored,
                RestoreResult.AlreadyActive,
                -> {
                    _removalState.value = RemovalUiState()
                    _events.send(AccountDetailEvent.Restored)
                }
                RestoreResult.NotFound -> {
                    _removalState.value = RemovalUiState()
                    _events.send(AccountDetailEvent.AccountNotFound)
                }
                RestoreResult.StorageFull -> {
                    _removalState.update { it.copy(working = false) }
                    _events.send(AccountDetailEvent.UpdateFailed(storageFull = true))
                }
                RestoreResult.Failed -> {
                    _removalState.update { it.copy(working = false) }
                    _events.send(AccountDetailEvent.UpdateFailed(storageFull = false))
                }
            }
        }
    }

    fun confirmDeleteEmpty() {
        if (_removalState.value.working) return
        _removalState.update { it.copy(working = true) }
        viewModelScope.launch {
            when (accounts.deleteEmpty(accountId)) {
                DeleteAccountResult.Deleted -> {
                    _removalState.value = RemovalUiState()
                    _events.send(AccountDetailEvent.Deleted)
                }
                is DeleteAccountResult.HasTransactions -> {
                    // The account gained rows since the preview; re-run previewRemoval and show updated choices.
                    val result = loadRemovalPreview() ?: return@launch
                    when (result) {
                        RemovalPreviewResult.NotFound -> {
                            _removalState.value = RemovalUiState()
                            _events.send(AccountDetailEvent.AccountNotFound)
                        }
                        is RemovalPreviewResult.Ready -> {
                            _removalState.value = RemovalUiState(
                                dialog = dialogForDelete(result.preview),
                                working = false,
                            )
                        }
                    }
                }
                DeleteAccountResult.NotFound -> {
                    _removalState.value = RemovalUiState()
                    _events.send(AccountDetailEvent.AccountNotFound)
                }
                DeleteAccountResult.StorageFull -> {
                    _removalState.update { it.copy(working = false) }
                    _events.send(AccountDetailEvent.UpdateFailed(storageFull = true))
                }
                DeleteAccountResult.Failed -> {
                    _removalState.update { it.copy(working = false) }
                    _events.send(AccountDetailEvent.UpdateFailed(storageFull = false))
                }
            }
        }
    }

    fun confirmDeleteAndUnassign() {
        if (_removalState.value.working) return
        _removalState.update { it.copy(working = true) }
        viewModelScope.launch {
            when (val result = accounts.deleteAndUnassign(accountId)) {
                is DeleteAndUnassignResult.Deleted -> {
                    _removalState.value = RemovalUiState()
                    _events.send(
                        AccountDetailEvent.DeletedAndUnassigned(
                            rowsUnassigned = result.rowsUnassigned,
                            adjustmentsDeleted = result.adjustmentsDeleted,
                        ),
                    )
                }
                DeleteAndUnassignResult.NotFound -> {
                    _removalState.value = RemovalUiState()
                    _events.send(AccountDetailEvent.AccountNotFound)
                }
                DeleteAndUnassignResult.StorageFull -> {
                    _removalState.update { it.copy(working = false) }
                    _events.send(AccountDetailEvent.UpdateFailed(storageFull = true))
                }
                DeleteAndUnassignResult.Failed -> {
                    _removalState.update { it.copy(working = false) }
                    _events.send(AccountDetailEvent.UpdateFailed(storageFull = false))
                }
            }
        }
    }

    private suspend fun loadRemovalPreview(): RemovalPreviewResult? = try {
        accounts.previewRemoval(accountId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.warn("account_preview_removal_failed", e)
        _removalState.update { it.copy(working = false) }
        _events.send(AccountDetailEvent.UpdateFailed(storageFull = false))
        null
    }

    private fun dialogForDelete(preview: AccountRemovalPreview): RemovalDialog = when {
        !preview.hasTransactions -> RemovalDialog.DeleteEmptyConfirm(preview)
        preview.archived -> RemovalDialog.DeleteAndUnassignConfirm(preview)
        else -> RemovalDialog.RetireChoices(preview)
    }

    private fun refreshAdjustPreview(currency: CurrencyInfo) {
        previewJob?.cancel()
        val current = _adjustState.value
        if (!current.open) return
        val minor = AmountInput.toMinor(current.amountText, currency.decimals)
        if (minor == null) {
            _adjustState.update { it.copy(preview = null, adjustError = null) }
            return
        }
        if (minor > AmountRules.MAX_MINOR) {
            _adjustState.update { it.copy(preview = null, inputError = AdjustInputError.TOO_LARGE, adjustError = null) }
            return
        }
        val cachedFamily = state.value.account?.account?.type?.family
        previewJob = viewModelScope.launch {
            val family = cachedFamily ?: accounts.observeAccount(accountId).first()?.account?.type?.family
            if (family == null) {
                _adjustState.value = AdjustDialogState()
                _events.send(AccountDetailEvent.AccountNotFound)
                return@launch
            }
            val entry = buildEntry(family, minor, current.isNegative, current.isAvailableCredit)
            when (val result = accounts.previewAdjustment(accountId, entry)) {
                is AdjustPreviewResult.Ready -> {
                    if (!_adjustState.value.open) return@launch
                    _adjustState.update {
                        it.copy(
                            preview = AdjustPreview(result.plan, result.rowsBecomingHistoryOnly),
                            adjustError = null,
                        )
                    }
                }
                is AdjustPreviewResult.Invalid -> {
                    if (!_adjustState.value.open) return@launch
                    _adjustState.update { it.copy(preview = null, adjustError = result.error) }
                }
                AdjustPreviewResult.AccountNotFound -> {
                    _adjustState.value = AdjustDialogState()
                    _events.send(AccountDetailEvent.AccountNotFound)
                }
            }
        }
    }

    private fun buildEntry(
        family: AccountFamily,
        minor: Long,
        isNegative: Boolean,
        isAvailableCredit: Boolean,
    ): OpeningBalance {
        val signedMinor = if (family == AccountFamily.ASSET && isNegative && minor > 0L) -minor else minor
        return OpeningBalance(
            minor = signedMinor,
            isAvailableCredit = family == AccountFamily.REVOLVING && isAvailableCredit,
        )
    }
}
