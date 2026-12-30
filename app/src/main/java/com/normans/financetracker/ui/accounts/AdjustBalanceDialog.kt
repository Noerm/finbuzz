package com.normans.financetracker.ui.accounts

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.normans.financetracker.R
import com.normans.financetracker.account.AdjustError
import com.normans.financetracker.core.money.SignStyle
import com.normans.financetracker.data.AccountWithBalance
import com.normans.financetracker.data.AdjustBalanceResult
import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.ui.components.Formatting
import com.normans.financetracker.ui.components.LocalFormatting

/**
 * Adjust Balance dialog (UI.md §P2.4.1, Requirement 71).
 * All balance, difference, and available-credit figures come from `AccountRepository.previewAdjustment`
 * and `AccountRepository.adjustBalance`; this composable does no money arithmetic.
 */
@Composable
fun AdjustBalanceDialog(
    account: AccountWithBalance,
    dialog: AdjustDialogState,
    onAmountChange: (String) -> Unit,
    onNegativeChange: (Boolean) -> Unit,
    onAvailableCreditChange: (Boolean) -> Unit,
    onEditAccount: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val f = LocalFormatting.current
    val family = account.balance.family
    val stacked = LocalDensity.current.fontScale >= 1.5f
    val placeholder = if (f.currency.decimals == 0) {
        "0"
    } else {
        "0" + f.money.decimalSeparator + "0".repeat(f.currency.decimals)
    }
    val currencySymbol: @Composable () -> Unit = { Text(f.currency.symbol) }

    val errorText: String? = when {
        dialog.inputError == AdjustInputError.EMPTY -> stringResource(R.string.adjust_error_empty)
        dialog.inputError == AdjustInputError.TOO_LARGE || dialog.adjustError == AdjustError.AMOUNT_OUT_OF_RANGE ->
            stringResource(R.string.adjust_error_too_large)
        dialog.adjustError == AdjustError.CREDIT_LIMIT_MISSING ->
            stringResource(R.string.adjust_error_credit_limit_missing)
        dialog.adjustError == AdjustError.AVAILABLE_CREDIT_NOT_FOR_TYPE ->
            stringResource(R.string.account_form_error_available_type)
        else -> null
    }

    LocalDialogFrame.current(DialogParts(
        onDismissRequest = { if (!dialog.saving) onDismiss() },
        title = { Text(stringResource(R.string.adjust_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .testTag("adjust_dialog_body"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CurrentFigureHeader(account)

                if (family == AccountFamily.ASSET) {
                    ChoiceToggle(
                        stacked = stacked,
                        firstSelected = !dialog.isNegative,
                        firstLabel = stringResource(R.string.account_form_balance_positive),
                        secondLabel = stringResource(R.string.account_form_balance_negative),
                        firstTag = "adjust_sign_positive",
                        secondTag = "adjust_sign_negative",
                        onFirst = { onNegativeChange(false) },
                        onSecond = { onNegativeChange(true) },
                    )
                } else if (family == AccountFamily.REVOLVING) {
                    ChoiceToggle(
                        stacked = stacked,
                        firstSelected = !dialog.isAvailableCredit,
                        firstLabel = stringResource(R.string.account_form_mode_outstanding),
                        secondLabel = stringResource(R.string.account_form_mode_available),
                        firstTag = "adjust_mode_outstanding",
                        secondTag = "adjust_mode_available",
                        onFirst = { onAvailableCreditChange(false) },
                        onSecond = { onAvailableCreditChange(true) },
                    )
                }

                val labelRes = when (family) {
                    AccountFamily.ASSET -> R.string.adjust_label_balance
                    AccountFamily.REVOLVING -> if (dialog.isAvailableCredit) {
                        R.string.adjust_label_available
                    } else {
                        R.string.adjust_label_outstanding
                    }
                    AccountFamily.LOAN -> R.string.adjust_label_outstanding
                }

                OutlinedTextField(
                    value = dialog.amountText,
                    onValueChange = onAmountChange,
                    label = { Text(stringResource(labelRes)) },
                    prefix = if (f.symbolAfter) null else currencySymbol,
                    suffix = if (f.symbolAfter) currencySymbol else null,
                    placeholder = { Text(placeholder) },
                    isError = errorText != null,
                    supportingText = errorText?.let { msg -> { Text(msg) } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adjust_amount"),
                )

                if (dialog.adjustError == AdjustError.CREDIT_LIMIT_MISSING) {
                    OutlinedButton(
                        onClick = onEditAccount,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("adjust_edit_credit_limit"),
                    ) { Text(stringResource(R.string.account_edit)) }
                }

                dialog.preview?.let { preview ->
                    AdjustPreviewCard(
                        preview = preview,
                        enteredAvailableCredit = family == AccountFamily.REVOLVING && dialog.isAvailableCredit,
                        stacked = stacked,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !dialog.saving,
                modifier = Modifier.testTag("adjust_confirm"),
            ) { Text(stringResource(R.string.form_save)) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !dialog.saving,
                modifier = Modifier.testTag("adjust_cancel"),
            ) { Text(stringResource(R.string.form_cancel)) }
        },
        modifier = Modifier.testTag("adjust_balance_dialog"),
    ))
}

/** What a dialog is made of, so the window around it can be swapped. */
class DialogParts(
    val onDismissRequest: () -> Unit,
    val title: @Composable () -> Unit,
    val text: @Composable () -> Unit,
    val confirmButton: @Composable () -> Unit,
    val dismissButton: @Composable () -> Unit,
    val modifier: Modifier,
)

/**
 * Draws the dialog window. Tests provide a frame with no window, because under Robolectric Compose never
 * goes idle while a text field sits inside a Dialog.
 */
val LocalDialogFrame = staticCompositionLocalOf<@Composable (DialogParts) -> Unit> {
    { parts ->
        AlertDialog(
            onDismissRequest = parts.onDismissRequest,
            title = parts.title,
            text = parts.text,
            confirmButton = parts.confirmButton,
            dismissButton = parts.dismissButton,
            modifier = parts.modifier,
        )
    }
}

@Composable
private fun CurrentFigureHeader(account: AccountWithBalance) {
    val f = LocalFormatting.current
    val balance = account.balance
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        when (balance.family) {
            AccountFamily.ASSET -> {
                balance.balanceMinor?.let { amount ->
                    Text(
                        text = stringResource(R.string.adjust_current_balance, f.amount(amount, SignStyle.BALANCE)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            AccountFamily.REVOLVING -> {
                balance.availableCreditMinor?.let { available ->
                    Text(
                        text = stringResource(R.string.adjust_current_available, f.amount(available, SignStyle.BALANCE)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                balance.outstandingMinor?.let { outstanding ->
                    Text(
                        text = if (outstanding < 0L) {
                            stringResource(R.string.adjust_current_in_credit, f.amount(outstanding, SignStyle.NONE))
                        } else {
                            stringResource(R.string.adjust_current_outstanding, f.amount(outstanding, SignStyle.NONE))
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            AccountFamily.LOAN -> {
                balance.outstandingMinor?.let { outstanding ->
                    Text(
                        text = if (outstanding < 0L) {
                            stringResource(R.string.adjust_current_in_credit, f.amount(outstanding, SignStyle.NONE))
                        } else {
                            stringResource(R.string.adjust_current_outstanding, f.amount(outstanding, SignStyle.NONE))
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceToggle(
    stacked: Boolean,
    firstSelected: Boolean,
    firstLabel: String,
    secondLabel: String,
    firstTag: String,
    secondTag: String,
    onFirst: () -> Unit,
    onSecond: () -> Unit,
) {
    if (stacked) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(
                selected = firstSelected,
                onClick = onFirst,
                label = { Text(firstLabel) },
                modifier = Modifier.testTag(firstTag),
            )
            FilterChip(
                selected = !firstSelected,
                onClick = onSecond,
                label = { Text(secondLabel) },
                modifier = Modifier.testTag(secondTag),
            )
        }
    } else {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = firstSelected,
                onClick = onFirst,
                shape = SegmentedButtonDefaults.itemShape(0, 2),
                modifier = Modifier.testTag(firstTag),
            ) { Text(firstLabel, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            SegmentedButton(
                selected = !firstSelected,
                onClick = onSecond,
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                modifier = Modifier.testTag(secondTag),
            ) { Text(secondLabel, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun AdjustPreviewCard(
    preview: AdjustPreview,
    enteredAvailableCredit: Boolean,
    stacked: Boolean,
) {
    val f = LocalFormatting.current
    val plan = preview.plan
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("adjust_preview_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (plan.family) {
                AccountFamily.ASSET -> {
                    PreviewRow(
                        label = stringResource(R.string.adjust_preview_current_balance),
                        value = f.amount(plan.computedMinor, SignStyle.BALANCE),
                        stacked = stacked,
                        tag = "adjust_preview_computed",
                    )
                    PreviewRow(
                        label = stringResource(R.string.adjust_preview_new_balance),
                        value = f.amount(plan.enteredMinor, SignStyle.BALANCE),
                        stacked = stacked,
                        tag = "adjust_preview_entered",
                    )
                    PreviewRow(
                        label = stringResource(R.string.adjust_preview_difference),
                        value = f.signedDelta(plan.differenceMinor),
                        stacked = stacked,
                        tag = "adjust_preview_difference",
                    )
                }
                AccountFamily.REVOLVING -> {
                    if (enteredAvailableCredit && plan.computedAvailableCreditMinor != null && plan.enteredAvailableCreditMinor != null) {
                        PreviewRow(
                            label = stringResource(R.string.adjust_preview_current_available),
                            value = f.amount(plan.computedAvailableCreditMinor, SignStyle.BALANCE),
                            stacked = stacked,
                            tag = "adjust_preview_computed_available",
                        )
                        PreviewRow(
                            label = stringResource(R.string.adjust_preview_new_available),
                            value = f.amount(plan.enteredAvailableCreditMinor, SignStyle.BALANCE),
                            stacked = stacked,
                            tag = "adjust_preview_entered_available",
                        )
                    }
                    PreviewRow(
                        label = stringResource(R.string.adjust_preview_current_outstanding),
                        value = debtFigureText(plan.computedMinor, f),
                        stacked = stacked,
                        tag = "adjust_preview_computed",
                    )
                    PreviewRow(
                        label = stringResource(R.string.adjust_preview_new_outstanding),
                        value = debtFigureText(plan.enteredMinor, f),
                        stacked = stacked,
                        tag = "adjust_preview_entered",
                    )
                    if (!enteredAvailableCredit && plan.enteredAvailableCreditMinor != null) {
                        PreviewRow(
                            label = stringResource(R.string.adjust_preview_new_available),
                            value = f.amount(plan.enteredAvailableCreditMinor, SignStyle.BALANCE),
                            stacked = stacked,
                            tag = "adjust_preview_entered_available",
                        )
                    }
                    PreviewRow(
                        label = stringResource(R.string.adjust_preview_difference),
                        value = f.signedDelta(plan.differenceMinor),
                        stacked = stacked,
                        tag = "adjust_preview_difference",
                    )
                }
                AccountFamily.LOAN -> {
                    PreviewRow(
                        label = stringResource(R.string.adjust_preview_current_outstanding),
                        value = debtFigureText(plan.computedMinor, f),
                        stacked = stacked,
                        tag = "adjust_preview_computed",
                    )
                    PreviewRow(
                        label = stringResource(R.string.adjust_preview_new_outstanding),
                        value = debtFigureText(plan.enteredMinor, f),
                        stacked = stacked,
                        tag = "adjust_preview_entered",
                    )
                    PreviewRow(
                        label = stringResource(R.string.adjust_preview_difference),
                        value = f.signedDelta(plan.differenceMinor),
                        stacked = stacked,
                        tag = "adjust_preview_difference",
                    )
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 2.dp))

            Text(
                text = if (plan.differenceMinor == 0L) {
                    stringResource(
                        if (plan.family == AccountFamily.ASSET) {
                            R.string.adjust_preview_no_entry_asset
                        } else {
                            R.string.adjust_preview_no_entry_debt
                        },
                    )
                } else {
                    stringResource(R.string.adjust_preview_entry, f.amount(plan.adjustmentAmountMinor, SignStyle.NONE))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("adjust_preview_summary"),
            )

            if (preview.rowsBecomingHistoryOnly > 0) {
                Text(
                    text = pluralStringResource(
                        R.plurals.adjust_history_only_notice,
                        preview.rowsBecomingHistoryOnly,
                        preview.rowsBecomingHistoryOnly,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("adjust_history_only_notice"),
                )
            }
        }
    }
}

@Composable
private fun PreviewRow(label: String, value: String, stacked: Boolean, tag: String) {
    if (stacked) {
        Column(
            Modifier
                .fillMaxWidth()
                .testTag(tag)
                .semantics(mergeDescendants = true) {},
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tag)
                .semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun debtFigureText(minor: Long, f: Formatting): String = if (minor < 0L) {
    stringResource(R.string.account_in_credit_short, f.amount(minor, SignStyle.NONE))
} else {
    f.amount(minor, SignStyle.NONE)
}

/**
 * Formats the snackbar confirmation from the applied [AdjustBalanceResult.Adjusted.plan], which may
 * differ from the preview if a transaction arrived before confirmation (Requirement 71).
 */
fun formatAdjustedMessage(
    result: AdjustBalanceResult.Adjusted,
    enteredAvailableCredit: Boolean,
    formatting: Formatting,
    resources: Resources,
): String {
    val plan = result.plan
    return when {
        plan.family == AccountFamily.ASSET -> {
            val target = formatting.amount(plan.enteredMinor, SignStyle.BALANCE)
            if (plan.differenceMinor == 0L) {
                resources.getString(R.string.adjust_applied_asset_no_entry, target)
            } else {
                resources.getString(R.string.adjust_applied_asset, target, formatting.signedDelta(plan.differenceMinor))
            }
        }
        enteredAvailableCredit && plan.enteredAvailableCreditMinor != null -> {
            val target = formatting.amount(plan.enteredAvailableCreditMinor, SignStyle.BALANCE)
            if (plan.differenceMinor == 0L) {
                resources.getString(R.string.adjust_applied_available_no_entry, target)
            } else {
                resources.getString(R.string.adjust_applied_available, target, formatting.signedDelta(plan.differenceMinor))
            }
        }
        else -> {
            val target = if (plan.enteredMinor < 0L) {
                resources.getString(R.string.account_in_credit_short, formatting.amount(plan.enteredMinor, SignStyle.NONE))
            } else {
                resources.getString(R.string.account_outstanding_short, formatting.amount(plan.enteredMinor, SignStyle.NONE))
            }
            if (plan.differenceMinor == 0L) {
                resources.getString(R.string.adjust_applied_debt_no_entry, target)
            } else {
                resources.getString(R.string.adjust_applied_debt, target, formatting.signedDelta(plan.differenceMinor))
            }
        }
    }
}
