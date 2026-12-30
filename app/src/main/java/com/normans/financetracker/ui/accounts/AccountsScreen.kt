package com.normans.financetracker.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.normans.financetracker.R
import com.normans.financetracker.core.money.SignStyle
import com.normans.financetracker.data.AccountWithBalance
import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.ui.components.LocalFormatting

/** Accounts tab root: Assets and Debt sections with family-specific cards (UI.md §P2.2). */
@Composable
fun AccountsScreen(
    state: AccountsUiState,
    onAddAccount: () -> Unit,
    onOpenAccount: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("accounts_list"),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        item(key = "header") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.accounts_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                IconButton(
                    onClick = onAddAccount,
                    modifier = Modifier.testTag("accounts_add"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.accounts_add))
                }
            }
        }
        when {
            state.loading -> Unit
            state.error -> item(key = "error") {
                AccountsErrorCard(onRetry, Modifier.padding(16.dp))
            }
            state.isEmpty -> item(key = "empty") {
                AccountsEmptyState(onAddAccount)
            }
            else -> {
                if (state.assets.isNotEmpty()) {
                    item(key = "assets_header") {
                        AccountSectionHeader(stringResource(R.string.accounts_section_assets))
                    }
                    items(state.assets, key = { it.account.id }) { item ->
                        AccountCard(
                            item = item,
                            onClick = { onOpenAccount(item.account.id) },
                        )
                    }
                }
                if (state.debts.isNotEmpty()) {
                    item(key = "debts_header") {
                        AccountSectionHeader(stringResource(R.string.accounts_section_debt))
                    }
                    items(state.debts, key = { it.account.id }) { item ->
                        AccountCard(
                            item = item,
                            onClick = { onOpenAccount(item.account.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountSectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
            .semantics { heading() },
    )
}

@Composable
private fun AccountCard(
    item: AccountWithBalance,
    onClick: () -> Unit,
) {
    val f = LocalFormatting.current
    val account = item.account
    val balance = item.balance
    val separator = stringResource(R.string.row_separator)
    val typeLabel = accountTypeLabel(account.type)
    val stackedHeader = LocalDensity.current.fontScale >= 1.5f

    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("account_card_${account.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (stackedHeader) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = account.name,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    item.maskedNumber?.let { masked ->
                        Text(
                            text = masked,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = account.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    item.maskedNumber?.let { masked ->
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = masked,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }

            Text(
                text = "${account.provider}$separator$typeLabel",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when (balance.family) {
                AccountFamily.ASSET -> {
                    balance.balanceMinor?.let { amount ->
                        Text(
                            text = f.amount(amount, SignStyle.BALANCE),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                }
                AccountFamily.REVOLVING -> {
                    balance.availableCreditMinor?.let { available ->
                        Text(
                            text = stringResource(
                                R.string.account_available_short,
                                f.amount(available, SignStyle.BALANCE),
                            ),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                    RevolvingMetrics(balance)
                    BillingSummaryLine(balance.nextStatementDate, account.dueDay)
                }
                AccountFamily.LOAN -> {
                    balance.outstandingMinor?.let { outstanding ->
                        val text = if (outstanding < 0L) {
                            stringResource(R.string.account_in_credit_short, f.amount(outstanding, SignStyle.NONE))
                        } else {
                            stringResource(R.string.account_outstanding_short, f.amount(outstanding, SignStyle.NONE))
                        }
                        Text(text = text, style = MaterialTheme.typography.titleLarge)
                    }
                    LoanMetrics(balance)
                    BillingSummaryLine(balance.nextStatementDate, account.dueDay)
                }
            }
        }
    }
}

@Composable
private fun AccountsEmptyState(onAddAccount: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp)
            .testTag("accounts_empty"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            Icons.Outlined.AccountBalanceWallet,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp),
        )
        Text(
            text = stringResource(R.string.accounts_empty_title),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.accounts_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onAddAccount, modifier = Modifier.padding(top = 4.dp)) {
            Text(stringResource(R.string.accounts_add))
        }
    }
}

@Composable
private fun AccountsErrorCard(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.accounts_load_error),
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            TextButton(onClick = onRetry) { Text(stringResource(R.string.accounts_try_again)) }
        }
    }
}
