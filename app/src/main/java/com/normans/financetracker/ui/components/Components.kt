package com.normans.financetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.normans.financetracker.R
import com.normans.financetracker.core.money.SignStyle
import com.normans.financetracker.data.db.TransactionListRow
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import java.time.YearMonth

/** `‹ December 2026 ›` with a Today button when another month is shown (UI.md §1). */
@Composable
fun MonthSwitcher(
    month: YearMonth,
    isCurrentMonth: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val f = LocalFormatting.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.home_previous_month))
        }
        Text(
            text = f.dates.month(month),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        IconButton(onClick = onNext) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.home_next_month))
        }
        Spacer(Modifier.weight(1f))
        if (!isCurrentMonth) {
            TextButton(onClick = onToday) { Text(stringResource(R.string.home_today)) }
        }
    }
}

/** All-time Balance as the main number, the selected month's Income and Expenses under it. */
@Composable
fun SummaryHeader(balanceMinor: Long?, incomeMinor: Long?, expenseMinor: Long?, modifier: Modifier = Modifier) {
    val placeholder = stringResource(R.string.home_placeholder)
    val f = LocalFormatting.current
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.home_balance), style = MaterialTheme.typography.labelLarge)
            BalanceText(
                amountMinor = balanceMinor,
                style = MaterialTheme.typography.displaySmall,
                placeholder = placeholder,
                modifier = Modifier.padding(top = 4.dp),
            )
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            val stacked = LocalDensity.current.fontScale >= 1.5f
            val income: @Composable () -> Unit = {
                SummaryFigure(
                    label = stringResource(R.string.home_income),
                    value = incomeMinor?.let { f.amount(it, SignStyle.INCOME) } ?: placeholder,
                    income = true,
                )
            }
            val expense: @Composable () -> Unit = {
                SummaryFigure(
                    label = stringResource(R.string.home_expenses),
                    value = expenseMinor?.let { f.amount(it, SignStyle.EXPENSE) } ?: placeholder,
                    income = false,
                )
            }
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { income(); expense() }
            } else {
                Row {
                    Box(Modifier.weight(1f)) { income() }
                    Box(Modifier.weight(1f)) { expense() }
                }
            }
        }
    }
}

@Composable
private fun SummaryFigure(label: String, value: String, income: Boolean) {
    val colors = com.normans.financetracker.ui.theme.LocalAmountColors.current
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = if (income) colors.income else colors.expense,
            maxLines = 1,
        )
    }
}

/**
 * One transaction: category icon, title, `Tue 8 Dec · Groceries · via GrabPay`, signed amount.
 * Imported and captured rows carry a small source glyph. Read aloud as one label (UI.md §1).
 *
 * Balance Adjustment rows (`tx.isAdjustment`) render neutrally with no sign, no income/expense
 * colour or spoken label, titled "Balance Adjustment", and never show the not-counted note.
 * Ordinary rows with [notCounted] true are muted and labelled as not counted in the account balance.
 */
@Composable
fun TransactionRow(
    row: TransactionListRow,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Transparent,
    notCounted: Boolean = false,
) {
    val f = LocalFormatting.current
    val tx = row.tx
    val spokenAmount = f.amount(tx.amountMinor, SignStyle.NONE)
    val spokenDate = f.dates.spokenDate(tx.localDate)

    if (tx.isAdjustment) {
        val adjustmentTitle = stringResource(R.string.row_balance_adjustment)
        val spoken = stringResource(R.string.row_spoken_adjustment, spokenAmount, spokenDate)
        ListItem(
            modifier = modifier
                .clickable(onClick = onClick)
                .clearAndSetSemantics { contentDescription = spoken },
            colors = ListItemDefaults.colors(containerColor = containerColor),
            leadingContent = {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            supportingContent = {
                Text(f.dates.rowDate(tx.localDate), maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            trailingContent = { NeutralMoneyText(tx.amountMinor) },
        ) { Text(adjustmentTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        return
    }

    val separator = stringResource(R.string.row_separator)
    val supporting = buildList {
        add(f.dates.rowDate(tx.localDate))
        row.categoryName?.let(::add)
        if (tx.source == TxSource.NOTIFICATION && tx.sourceApp != null) add(stringResource(R.string.row_via, tx.sourceApp))
    }.joinToString(separator)
    val spoken = stringResource(
        if (tx.type == TxType.INCOME) R.string.row_spoken_income else R.string.row_spoken_expense,
        tx.title,
        spokenAmount,
        spokenDate,
    ) + (row.categoryName?.let { stringResource(R.string.row_spoken_category, it) } ?: "") +
        if (notCounted) stringResource(R.string.row_spoken_not_counted) else ""
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    ListItem(
        modifier = modifier
            .clickable(onClick = onClick)
            .clearAndSetSemantics { contentDescription = spoken },
        colors = ListItemDefaults.colors(
            containerColor = containerColor,
        ),
        leadingContent = {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        if (notCounted) MaterialTheme.colorScheme.surfaceContainerHighest
                        else MaterialTheme.colorScheme.secondaryContainer,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    CategoryIcons.forKey(row.categoryKey),
                    contentDescription = null,
                    tint = if (notCounted) mutedColor else MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        },
        supportingContent = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(supporting, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (tx.source != TxSource.MANUAL) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            CategoryIcons.forSource(tx.source),
                            contentDescription = stringResource(
                                if (tx.source == TxSource.IMPORT) R.string.source_imported else R.string.source_captured,
                            ),
                            modifier = Modifier.size(16.dp),
                            tint = mutedColor,
                        )
                    }
                }
                if (notCounted) {
                    Text(
                        stringResource(R.string.account_row_not_counted),
                        style = MaterialTheme.typography.labelSmall,
                        color = mutedColor,
                    )
                }
            }
        },
        trailingContent = {
            if (notCounted) {
                Text(
                    text = f.signed(tx.amountMinor, tx.type),
                    style = MaterialTheme.typography.bodyLarge,
                    color = mutedColor,
                    maxLines = 1,
                )
            } else {
                MoneyText(tx.amountMinor, tx.type)
            }
        },
    ) {
        Text(
            tx.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (notCounted) mutedColor else Color.Unspecified,
        )
    }
}

/** Material 3 confirmation dialog used for delete, currency change, and discards (UI.md §1). */
@Composable
fun ConfirmDialog(
    title: String,
    body: String?,
    confirmLabel: String,
    dismissLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = body?.let { { Text(it) } },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = if (destructive) {
                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.textButtonColors()
                },
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    )
}
