package com.normans.financetracker.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.normans.financetracker.R
import com.normans.financetracker.account.AccountBalance
import com.normans.financetracker.core.money.SignStyle
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.ui.components.LocalFormatting
import java.time.LocalDate

/** User-visible label for each [AccountType] (Requirement 66.1). */
@Composable
fun accountTypeLabel(type: AccountType): String = stringResource(
    when (type) {
        AccountType.SAVINGS -> R.string.account_type_savings
        AccountType.CURRENT -> R.string.account_type_current
        AccountType.CASH -> R.string.account_type_cash
        AccountType.E_WALLET -> R.string.account_type_e_wallet
        AccountType.CREDIT_CARD -> R.string.account_type_credit_card
        AccountType.BNPL -> R.string.account_type_bnpl
        AccountType.LOAN -> R.string.account_type_loan
    },
)

/** Formats an account name with its masked last 4 digits and optional archived suffix (Requirements 67.3, 72). */
@Composable
fun accountDisplayLabel(name: String, maskedNumber: String?, archived: Boolean = false): String {
    val separator = stringResource(R.string.row_separator)
    val base = if (maskedNumber != null) "$name$separator$maskedNumber" else name
    return if (archived) stringResource(R.string.account_archived_label, base) else base
}

/**
 * Utilization text and progress bar for revolving credit accounts (Requirement 68.3).
 * Progress bar clamps to 0–100 while the text prints the real percent. Negative outstanding
 * (overpaid) renders as "In credit" rather than a positive debt.
 */
@Composable
fun RevolvingMetrics(balance: AccountBalance, modifier: Modifier = Modifier) {
    val limit = balance.creditLimitMinor ?: return
    val outstanding = balance.outstandingMinor ?: return
    val percent = balance.utilizationPercent ?: return
    val f = LocalFormatting.current
    val summaryText = if (outstanding < 0L) {
        stringResource(
            R.string.account_in_credit_limit_format,
            f.amount(outstanding, SignStyle.NONE),
            f.amount(limit, SignStyle.NONE),
            percent,
        )
    } else {
        stringResource(
            R.string.account_used_format,
            f.amount(outstanding, SignStyle.NONE),
            f.amount(limit, SignStyle.NONE),
            percent,
        )
    }
    val spoken = stringResource(R.string.account_utilization_spoken, percent)
    val barColor = if (percent >= 90) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = summaryText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LinearProgressIndicator(
            progress = { percent.coerceIn(0, 100) / 100f },
            modifier = Modifier
                .fillMaxWidth()
                .semantics { stateDescription = spoken },
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
}

/** Paid-off text and progress bar for loan accounts with an original principal (Requirement 69.3). */
@Composable
fun LoanMetrics(balance: AccountBalance, modifier: Modifier = Modifier) {
    val paidOff = balance.paidOffPercent ?: return
    val label = stringResource(R.string.account_paid_off, paidOff)

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LinearProgressIndicator(
            progress = { paidOff.coerceIn(0, 100) / 100f },
            modifier = Modifier
                .fillMaxWidth()
                .semantics { stateDescription = label },
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
}

/** Optional next statement date and payment due day summary line (Requirements 68.4, 68.5, 69.1). */
@Composable
fun BillingSummaryLine(nextStatementDate: LocalDate?, dueDay: Int?, modifier: Modifier = Modifier) {
    val f = LocalFormatting.current
    val separator = stringResource(R.string.row_separator)
    val parts = buildList {
        nextStatementDate?.let { add(stringResource(R.string.account_next_statement, f.dates.dayMonth(it))) }
        dueDay?.let { add(stringResource(R.string.account_due_day, it)) }
    }
    if (parts.isEmpty()) return
    Text(
        text = parts.joinToString(separator),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}
