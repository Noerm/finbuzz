package com.normans.financetracker.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.normans.financetracker.R
import com.normans.financetracker.core.money.SignStyle
import com.normans.financetracker.data.AccountWithBalance
import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.ui.components.LocalFormatting
import com.normans.financetracker.ui.components.TransactionRow

/** Account detail: archived banner, overflow menu, family summary card, Adjust Balance, aliases, and transactions (UI.md §P2.4, Requirements 66–73). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountDetailScreen(
    vm: AccountDetailViewModel,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onOpenTransaction: (String) -> Unit,
    onBackToAccounts: () -> Unit,
    onMessage: (String) -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val adjustState by vm.adjustState.collectAsStateWithLifecycle()
    val removalState by vm.removalState.collectAsStateWithLifecycle()
    val formatting = LocalFormatting.current
    val resources = LocalResources.current
    val currentFormatting by rememberUpdatedState(formatting)
    val currentResources by rememberUpdatedState(resources)
    val currentOnMessage by rememberUpdatedState(onMessage)
    val currentOnBackToAccounts by rememberUpdatedState(onBackToAccounts)

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is AccountDetailEvent.Adjusted -> currentOnMessage(
                    formatAdjustedMessage(event.result, event.enteredAvailableCredit, currentFormatting, currentResources),
                )
                is AccountDetailEvent.AdjustFailed -> currentOnMessage(
                    currentResources.getString(
                        if (event.storageFull) R.string.msg_storage_full else R.string.adjust_error_failed,
                    ),
                )
                AccountDetailEvent.Archived -> {
                    currentOnMessage(currentResources.getString(R.string.account_archived))
                    currentOnBackToAccounts()
                }
                AccountDetailEvent.Restored -> {
                    currentOnMessage(currentResources.getString(R.string.account_restored))
                }
                AccountDetailEvent.Deleted -> {
                    currentOnMessage(currentResources.getString(R.string.account_deleted))
                    currentOnBackToAccounts()
                }
                is AccountDetailEvent.DeletedAndUnassigned -> {
                    val message = if (event.rowsUnassigned > 0) {
                        currentResources.getQuantityString(
                            R.plurals.account_deleted_unassigned,
                            event.rowsUnassigned,
                            event.rowsUnassigned,
                        )
                    } else {
                        currentResources.getString(R.string.account_deleted)
                    }
                    currentOnMessage(message)
                    currentOnBackToAccounts()
                }
                is AccountDetailEvent.UpdateFailed -> currentOnMessage(
                    currentResources.getString(
                        if (event.storageFull) R.string.msg_storage_full else R.string.account_update_failed,
                    ),
                )
                AccountDetailEvent.AccountNotFound -> {
                    currentOnMessage(currentResources.getString(R.string.account_not_found))
                    currentOnBackToAccounts()
                }
            }
        }
    }

    AccountDetailContent(
        state = state,
        onBack = onBack,
        onEdit = onEdit,
        onOpenTransaction = onOpenTransaction,
        onBackToAccounts = onBackToAccounts,
        onRetry = vm::retry,
        onAdjustBalance = vm::openAdjustBalance,
        onArchive = vm::requestArchive,
        onRestore = vm::restoreAccount,
        onDelete = vm::requestDelete,
        actionsBusy = removalState.working,
    )

    val account = state.account
    if (adjustState.open && account != null && !account.account.archived) {
        AdjustBalanceDialog(
            account = account,
            dialog = adjustState,
            onAmountChange = { vm.setAdjustAmount(it, formatting.currency) },
            onNegativeChange = { vm.setAdjustNegative(it, formatting.currency) },
            onAvailableCreditChange = { vm.setAdjustAvailableCredit(it, formatting.currency) },
            onEditAccount = {
                vm.dismissAdjustBalance()
                onEdit(account.account.id)
            },
            onConfirm = { vm.confirmAdjustBalance(formatting.currency) },
            onDismiss = vm::dismissAdjustBalance,
        )
    }

    removalState.dialog?.let { dialog ->
        AccountRemovalDialog(
            dialog = dialog,
            working = removalState.working,
            onConfirmArchive = vm::confirmArchive,
            onConfirmDeleteEmpty = vm::confirmDeleteEmpty,
            onChooseDeleteAndUnassign = vm::proceedToDeleteAndUnassign,
            onConfirmDeleteAndUnassign = vm::confirmDeleteAndUnassign,
            onDismiss = vm::dismissRemovalDialog,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountDetailContent(
    state: AccountDetailUiState,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onOpenTransaction: (String) -> Unit,
    onBackToAccounts: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onAdjustBalance: () -> Unit = {},
    onArchive: () -> Unit = {},
    onRestore: () -> Unit = {},
    onDelete: () -> Unit = {},
    actionsBusy: Boolean = false,
) {
    val item = state.account
    var menuOpen by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = item?.account?.name ?: stringResource(R.string.account_detail_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (item != null) {
                        IconButton(
                            onClick = { onEdit(item.account.id) },
                            modifier = Modifier.testTag("account_detail_edit"),
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.account_edit))
                        }
                        Box {
                            IconButton(
                                onClick = { menuOpen = true },
                                enabled = !actionsBusy,
                                modifier = Modifier.testTag("account_detail_menu"),
                            ) {
                                Icon(
                                    Icons.Outlined.MoreVert,
                                    contentDescription = stringResource(R.string.account_more_actions),
                                )
                            }
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                            ) {
                                if (item.account.archived) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.account_action_restore)) },
                                        leadingIcon = { Icon(Icons.Outlined.Unarchive, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            onRestore()
                                        },
                                        modifier = Modifier.testTag("account_menu_restore"),
                                    )
                                } else {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.account_action_archive)) },
                                        leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            onArchive()
                                        },
                                        modifier = Modifier.testTag("account_menu_archive"),
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.account_action_delete)) },
                                    leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        onDelete()
                                    },
                                    modifier = Modifier.testTag("account_menu_delete"),
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.loading -> Unit
            state.error -> AccountDetailError(onRetry, Modifier.padding(padding).padding(16.dp))
            item == null -> AccountNotFound(onBackToAccounts, Modifier.padding(padding))
            else -> LazyColumn(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .testTag("account_detail_list"),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                if (item.account.archived) {
                    item(key = "archived_banner") {
                        ArchivedAccountBanner(
                            restoring = actionsBusy,
                            onRestore = onRestore,
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .testTag("account_archived_banner"),
                        )
                    }
                }
                item(key = "summary") {
                    AccountSummaryCard(
                        item = item,
                        onAdjustBalance = onAdjustBalance,
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag("account_detail_summary"),
                    )
                }
                if (state.aliases.isNotEmpty()) {
                    item(key = "aliases") {
                        val separator = stringResource(R.string.row_separator)
                        Text(
                            text = stringResource(R.string.account_aliases_line, state.aliases.joinToString(separator)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .testTag("account_detail_aliases"),
                        )
                    }
                }
                item(key = "tx_header") {
                    Column(Modifier.fillMaxWidth()) {
                        HorizontalDivider(Modifier.padding(top = 8.dp))
                        Text(
                            text = stringResource(R.string.account_transactions_section).uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
                                .semantics { heading() },
                        )
                    }
                }
                if (state.transactions.isEmpty()) {
                    item(key = "tx_empty") {
                        Text(
                            text = stringResource(R.string.account_transactions_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 16.dp)
                                .testTag("account_transactions_empty"),
                        )
                    }
                } else {
                    items(state.transactions, key = { it.row.tx.id }) { rowItem ->
                        TransactionRow(
                            row = rowItem.row,
                            onClick = { onOpenTransaction(rowItem.row.tx.id) },
                            notCounted = !rowItem.countsInBalance,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchivedAccountBanner(
    restoring: Boolean,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.account_archived_banner),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            FilledTonalButton(
                onClick = onRestore,
                enabled = !restoring,
                modifier = Modifier
                    .align(Alignment.End)
                    .testTag("account_detail_restore"),
            ) {
                Text(stringResource(R.string.account_action_restore))
            }
        }
    }
}

@Composable
private fun AccountSummaryCard(
    item: AccountWithBalance,
    onAdjustBalance: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val f = LocalFormatting.current
    val account = item.account
    val balance = item.balance
    val separator = stringResource(R.string.row_separator)
    val meta = buildList {
        add(account.provider)
        add(accountTypeLabel(account.type))
        item.maskedNumber?.let(::add)
    }.joinToString(separator)

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = meta,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (balance.family) {
                AccountFamily.ASSET -> {
                    Text(stringResource(R.string.account_balance_label), style = MaterialTheme.typography.labelLarge)
                    balance.balanceMinor?.let { amount ->
                        Text(
                            text = f.amount(amount, SignStyle.BALANCE),
                            style = MaterialTheme.typography.displaySmall,
                        )
                    }
                }
                AccountFamily.REVOLVING -> {
                    Text(stringResource(R.string.account_available_label), style = MaterialTheme.typography.labelLarge)
                    balance.availableCreditMinor?.let { available ->
                        Text(
                            text = f.amount(available, SignStyle.BALANCE),
                            style = MaterialTheme.typography.displaySmall,
                        )
                    }
                    RevolvingMetrics(balance)
                    BillingSummaryLine(balance.nextStatementDate, account.dueDay)
                }
                AccountFamily.LOAN -> {
                    val outstanding = balance.outstandingMinor
                    if (outstanding != null) {
                        val labelRes = if (outstanding < 0L) R.string.account_in_credit_label else R.string.account_outstanding_label
                        Text(stringResource(labelRes), style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = f.amount(outstanding, SignStyle.NONE),
                            style = MaterialTheme.typography.displaySmall,
                        )
                    }
                    LoanMetrics(balance)
                    BillingSummaryLine(balance.nextStatementDate, account.dueDay)
                }
            }
            // balanceAsOf is stored 1 ms before the anchor minute; add 1 ms to display the stated minute.
            Text(
                text = stringResource(
                    R.string.account_anchored_at,
                    f.dates.shortDateTime(account.balanceAsOf.plusMillis(1)),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!account.archived) {
                FilledTonalButton(
                    onClick = onAdjustBalance,
                    modifier = Modifier
                        .align(Alignment.End)
                        .testTag("account_detail_adjust"),
                ) {
                    Text(stringResource(R.string.account_adjust_balance))
                }
            }
        }
    }
}

@Composable
private fun AccountNotFound(onBackToAccounts: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.account_not_found), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(12.dp))
        Button(onClick = onBackToAccounts) { Text(stringResource(R.string.account_back_to_list)) }
    }
}

@Composable
private fun AccountDetailError(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.account_detail_load_error),
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            TextButton(onClick = onRetry) { Text(stringResource(R.string.accounts_try_again)) }
        }
    }
}
