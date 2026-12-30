package com.normans.financetracker.ui.detail

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.R
import com.normans.financetracker.core.time.Occurrence
import com.normans.financetracker.data.AccountOption
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AssignResult
import com.normans.financetracker.data.LedgerRepository
import com.normans.financetracker.data.WriteResult
import com.normans.financetracker.data.db.TransactionDetailRow
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.accounts.accountDisplayLabel
import com.normans.financetracker.ui.accounts.accountTypeLabel
import com.normans.financetracker.ui.components.CategoryIcons
import com.normans.financetracker.ui.components.ConfirmDialog
import com.normans.financetracker.ui.components.LocalFormatting
import com.normans.financetracker.ui.components.MoneyText
import com.normans.financetracker.ui.components.NeutralMoneyText
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.YearMonth

/** Resolved account information for the detail screen (lookup from `observeAccounts(includeArchived = true)`). */
data class DetailAccountInfo(
    val id: String,
    val name: String,
    val maskedNumber: String?,
    val archived: Boolean,
)

data class DetailUiState(
    val loading: Boolean = true,
    val row: TransactionDetailRow? = null,
    val account: DetailAccountInfo? = null,
    val pickerAccounts: List<AccountOption> = emptyList(),
    val notCountedInBalance: Boolean = false,
    val assigning: Boolean = false,
)

sealed interface DetailEvent {
    data class Deleted(val month: YearMonth) : DetailEvent
    data object DeleteFailed : DetailEvent
    data object BalanceDidNotChange : DetailEvent
    data object TransactionNotFound : DetailEvent
    data class AssignError(@param:StringRes val messageRes: Int) : DetailEvent
}

class DetailViewModel(
    private val id: String,
    private val ledger: LedgerRepository,
    private val accounts: AccountRepository? = null,
) : ViewModel() {
    private val _assigning = MutableStateFlow(false)

    val state: StateFlow<DetailUiState> = if (accounts == null) {
        ledger.detail(id)
            .map { DetailUiState(loading = false, row = it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUiState())
    } else {
        combine(
            ledger.detail(id),
            accounts.observeAccounts(includeArchived = true),
            accounts.pickerAccounts(),
            _assigning,
        ) { row, allAccounts, picker, assigning ->
            val tx = row?.tx
            val matched = tx?.accountId?.let { accId -> allAccounts.firstOrNull { it.account.id == accId } }
            val accountInfo = matched?.let {
                DetailAccountInfo(
                    id = it.account.id,
                    name = it.account.name,
                    maskedNumber = it.maskedNumber,
                    archived = it.account.archived,
                )
            }
            val notCounted = if (tx != null && !tx.isAdjustment && tx.accountId != null) {
                if (tx.historyOnly) {
                    true
                } else {
                    val occ = Occurrence(tx.occurredAt, tx.utcOffsetMinutes, tx.localDate)
                    accounts.isAfterAnchor(tx.accountId, occ, tx.source) == false
                }
            } else {
                false
            }
            DetailUiState(
                loading = false,
                row = row,
                account = accountInfo,
                pickerAccounts = picker,
                notCountedInBalance = notCounted,
                assigning = assigning,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUiState())
    }

    private val _events = Channel<DetailEvent>(Channel.BUFFERED)
    val events: Flow<DetailEvent> = _events.receiveAsFlow()

    /** Assigns, changes, or clears the transaction's account (Requirement 72.2, 72.4). */
    fun assignAccount(accountId: String?) {
        val repo = accounts ?: return
        if (_assigning.value) return
        val currentTx = state.value.row?.tx ?: return
        if (currentTx.isAdjustment) return
        _assigning.value = true
        viewModelScope.launch {
            try {
                when (val result = repo.assignAccount(id, accountId)) {
                    is AssignResult.Assigned -> {
                        if (!result.countsInBalance) {
                            _events.send(DetailEvent.BalanceDidNotChange)
                        }
                    }
                    AssignResult.Cleared -> Unit
                    AssignResult.TransactionNotFound -> _events.send(DetailEvent.TransactionNotFound)
                    AssignResult.AccountNotFound -> _events.send(DetailEvent.AssignError(R.string.detail_assign_account_not_found))
                    AssignResult.AccountArchived -> _events.send(DetailEvent.AssignError(R.string.detail_assign_account_archived))
                    AssignResult.SameAsDestination -> _events.send(DetailEvent.AssignError(R.string.detail_assign_same_as_destination))
                    AssignResult.ReadOnly, AssignResult.Failed -> _events.send(DetailEvent.AssignError(R.string.msg_save_failed))
                    AssignResult.StorageFull -> _events.send(DetailEvent.AssignError(R.string.msg_storage_full))
                }
            } finally {
                _assigning.value = false
            }
        }
    }

    fun delete() {
        val month = state.value.row?.tx?.localDate?.let(YearMonth::from) ?: return
        viewModelScope.launch {
            val result = ledger.delete(id)
            _events.send(if (result == WriteResult.Success) DetailEvent.Deleted(month) else DetailEvent.DeleteFailed)
        }
    }
}

/** Transaction detail with its origin, account assignment, edit, and delete (UI.md §4, §P2.6.2, PRD §16). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    vm: DetailViewModel,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onDeleted: (YearMonth) -> Unit,
    onDeleteFailed: () -> Unit,
    onBackToHome: () -> Unit,
    onMessage: (String) -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var assignSheetOpen by rememberSaveable { mutableStateOf(false) }
    val row = state.row
    val resources = LocalResources.current
    val currentResources by rememberUpdatedState(resources)
    val currentOnBack by rememberUpdatedState(onBack)
    val currentOnDeleted by rememberUpdatedState(onDeleted)
    val currentOnDeleteFailed by rememberUpdatedState(onDeleteFailed)
    val currentOnMessage by rememberUpdatedState(onMessage)

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is DetailEvent.Deleted -> currentOnDeleted(event.month)
                DetailEvent.DeleteFailed -> currentOnDeleteFailed()
                DetailEvent.BalanceDidNotChange -> currentOnMessage(
                    currentResources.getString(R.string.detail_assign_balance_unchanged),
                )
                DetailEvent.TransactionNotFound -> {
                    currentOnMessage(currentResources.getString(R.string.detail_not_found))
                    currentOnBack()
                }
                is DetailEvent.AssignError -> currentOnMessage(
                    currentResources.getString(event.messageRes),
                )
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.detail_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (row != null) {
                        if (!row.tx.isAdjustment) {
                            IconButton(onClick = { onEdit(row.tx.id) }) {
                                Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.detail_edit))
                            }
                        }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.detail_delete))
                        }
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.loading -> Unit
            row == null -> NotFound(onBackToHome, Modifier.padding(padding))
            else -> DetailContent(
                state = state,
                row = row,
                onEdit = onEdit,
                onOpenAssign = { assignSheetOpen = true },
                modifier = Modifier.padding(padding),
            )
        }
    }

    if (assignSheetOpen && row != null && !row.tx.isAdjustment) {
        AssignAccountSheet(
            currentAccount = state.account,
            pickerAccounts = state.pickerAccounts,
            assigning = state.assigning,
            onSelect = { chosenId ->
                assignSheetOpen = false
                if (chosenId != row.tx.accountId) {
                    vm.assignAccount(chosenId)
                }
            },
            onDismiss = { assignSheetOpen = false },
        )
    }

    if (confirmDelete && row != null) {
        val f = LocalFormatting.current
        val isAdjustment = row.tx.isAdjustment
        ConfirmDialog(
            title = stringResource(
                if (isAdjustment) R.string.detail_delete_adjustment_title else R.string.detail_delete_title,
            ),
            body = if (isAdjustment) {
                stringResource(R.string.detail_delete_adjustment_body)
            } else {
                stringResource(R.string.detail_delete_body, f.dates.monthName(YearMonth.from(row.tx.localDate)))
            },
            confirmLabel = stringResource(R.string.detail_delete_confirm),
            dismissLabel = stringResource(R.string.detail_delete_cancel),
            onConfirm = {
                confirmDelete = false
                vm.delete()
            },
            onDismiss = { confirmDelete = false },
            destructive = true,
        )
    }
}

@Composable
private fun DetailContent(
    state: DetailUiState,
    row: TransactionDetailRow,
    onEdit: (String) -> Unit,
    onOpenAssign: () -> Unit,
    modifier: Modifier,
) {
    val f = LocalFormatting.current
    val tx = row.tx
    val isAdjustment = tx.isAdjustment
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (isAdjustment) {
                NeutralMoneyText(
                    tx.amountMinor,
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.testTag("detail_amount"),
                )
                AssistChip(
                    onClick = {},
                    label = { Text(stringResource(R.string.row_balance_adjustment)) },
                    modifier = Modifier.testTag("detail_type_badge"),
                )
            } else {
                MoneyText(tx.amountMinor, tx.type, style = MaterialTheme.typography.headlineLarge)
                AssistChip(
                    onClick = {},
                    label = { Text(stringResource(if (tx.type == TxType.INCOME) R.string.form_type_income else R.string.form_type_expense)) },
                )
            }
        }
        if (isAdjustment) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("detail_adjustment_notice"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Text(
                    text = stringResource(R.string.detail_adjustment_notice),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        Field(
            stringResource(R.string.detail_field_title),
            if (isAdjustment) stringResource(R.string.row_balance_adjustment) else tx.title,
        )
        val dateOnly = !isAdjustment && tx.source == TxSource.IMPORT && f.dates.localTime(tx.occurredAt) == LocalTime.MIDNIGHT
        val displayInstant = if (isAdjustment) tx.occurredAt.plusMillis(1) else tx.occurredAt
        Field(
            stringResource(R.string.detail_field_date),
            if (dateOnly) f.dates.fullDate(tx.localDate) else f.dates.dateTime(displayInstant),
        )
        if (isAdjustment) {
            state.account?.let { acc ->
                Field(
                    stringResource(R.string.detail_field_account),
                    accountDisplayLabel(acc.name, acc.maskedNumber, acc.archived),
                )
            }
        } else {
            AccountFieldRow(
                account = state.account,
                canAssign = state.account != null || state.pickerAccounts.isNotEmpty(),
                assigning = state.assigning,
                onOpenAssign = onOpenAssign,
            )
            if (tx.accountId != null && state.notCountedInBalance) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_not_counted_notice"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(
                                if (tx.historyOnly) R.string.detail_history_only_notice else R.string.detail_before_anchor_notice,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }
        if (!isAdjustment) {
            if (row.categoryName != null) {
                Field(stringResource(R.string.detail_field_category), row.categoryName)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.detail_field_category), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(96.dp))
                    Text(stringResource(R.string.detail_no_category), style = MaterialTheme.typography.bodyLarge)
                    TextButton(onClick = { onEdit(tx.id) }) { Text(stringResource(R.string.detail_set_category)) }
                }
            }
        }
        tx.note?.takeIf { it.isNotBlank() }?.let { Field(stringResource(R.string.detail_field_note), it) }
        HorizontalDivider()
        Text(stringResource(R.string.detail_field_source), style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (isAdjustment) Icons.Outlined.Tune else CategoryIcons.forSource(tx.source),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(sourceText(row), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun AccountFieldRow(
    account: DetailAccountInfo?,
    canAssign: Boolean,
    assigning: Boolean,
    onOpenAssign: () -> Unit,
) {
    val valueText = if (account != null) {
        accountDisplayLabel(account.name, account.maskedNumber, account.archived)
    } else {
        stringResource(R.string.account_unassigned)
    }
    val actionLabel = stringResource(
        if (account != null) R.string.detail_change_account else R.string.detail_assign_account,
    )
    if (LocalDensity.current.fontScale >= 1.5f) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("detail_account_row"),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(stringResource(R.string.detail_field_account), style = MaterialTheme.typography.labelLarge)
            Text(
                valueText,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.testTag("detail_account_value"),
            )
            if (canAssign) {
                TextButton(
                    onClick = onOpenAssign,
                    enabled = !assigning,
                    modifier = Modifier.testTag("detail_account_action"),
                ) { Text(actionLabel) }
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("detail_account_row"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.detail_field_account),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.width(96.dp),
            )
            Text(
                valueText,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .testTag("detail_account_value"),
            )
            if (canAssign) {
                TextButton(
                    onClick = onOpenAssign,
                    enabled = !assigning,
                    modifier = Modifier.testTag("detail_account_action"),
                ) { Text(actionLabel) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssignAccountSheet(
    currentAccount: DetailAccountInfo?,
    pickerAccounts: List<AccountOption>,
    assigning: Boolean,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val separator = stringResource(R.string.row_separator)
    val currentId = currentAccount?.id
    val archivedCurrent = currentAccount?.takeIf { acc ->
        acc.archived && pickerAccounts.none { it.id == acc.id }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("detail_assign_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.detail_assign_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                item(key = "unassigned") {
                    val isSelected = currentId == null
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.account_unassigned)) },
                        trailingContent = { RadioButton(selected = isSelected, onClick = null) },
                        modifier = Modifier
                            .clickable(enabled = !assigning, role = Role.RadioButton) { onSelect(null) }
                            .semantics { selected = isSelected }
                            .testTag("detail_assign_option_unassigned"),
                    )
                }
                if (archivedCurrent != null) {
                    item(key = "archived_${archivedCurrent.id}") {
                        val label = accountDisplayLabel(
                            archivedCurrent.name,
                            archivedCurrent.maskedNumber,
                            archived = true,
                        )
                        ListItem(
                            headlineContent = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            trailingContent = { RadioButton(selected = true, onClick = null) },
                            modifier = Modifier
                                .clickable(enabled = !assigning, role = Role.RadioButton) { onSelect(archivedCurrent.id) }
                                .semantics { selected = true }
                                .testTag("detail_assign_option_${archivedCurrent.id}"),
                        )
                    }
                }
                items(pickerAccounts, key = { it.id }) { option ->
                    val isSelected = currentId == option.id
                    val label = accountDisplayLabel(option.name, option.maskedNumber, archived = false)
                    val meta = "${option.provider}$separator${accountTypeLabel(option.type)}"
                    ListItem(
                        headlineContent = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(meta, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingContent = { RadioButton(selected = isSelected, onClick = null) },
                        modifier = Modifier
                            .clickable(enabled = !assigning, role = Role.RadioButton) { onSelect(option.id) }
                            .semantics { selected = isSelected }
                            .testTag("detail_assign_option_${option.id}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun sourceText(row: TransactionDetailRow): String {
    val f = LocalFormatting.current
    val tx = row.tx
    if (tx.isAdjustment) return stringResource(R.string.detail_source_adjustment)
    return when (tx.source) {
        TxSource.MANUAL -> stringResource(R.string.detail_source_typed)
        TxSource.IMPORT -> stringResource(
            R.string.detail_source_imported,
            row.batchFileName.orEmpty(),
            row.batchImportedAt?.let { f.dates.dayMonthYear(it) }.orEmpty(),
        )
        TxSource.NOTIFICATION -> stringResource(
            R.string.detail_source_captured,
            tx.sourceApp.orEmpty(),
            f.dates.shortDateTime(tx.occurredAt),
        )
    }
}

@Composable
private fun Field(label: String, value: String) {
    if (LocalDensity.current.fontScale >= 1.5f) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
    } else {
        Row {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(96.dp))
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun NotFound(onBackToHome: () -> Unit, modifier: Modifier) {
    Column(
        modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.detail_not_found), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.size(12.dp))
        Button(onClick = onBackToHome) { Text(stringResource(R.string.detail_back_home)) }
    }
}
