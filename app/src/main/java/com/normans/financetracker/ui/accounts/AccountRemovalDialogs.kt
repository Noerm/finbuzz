package com.normans.financetracker.ui.accounts

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.normans.financetracker.R
import com.normans.financetracker.core.money.SignStyle
import com.normans.financetracker.data.AccountRemovalPreview
import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.ui.components.Formatting
import com.normans.financetracker.ui.components.LocalFormatting

/**
 * Archive and Delete dialogs backed by `AccountRepository.previewRemoval` (UI.md §P2.4.3, Requirement 73).
 * No text fields live inside these dialogs, and all figures come directly from [AccountRemovalPreview].
 */
@Composable
fun AccountRemovalDialog(
    dialog: RemovalDialog,
    working: Boolean,
    onConfirmArchive: () -> Unit,
    onConfirmDeleteEmpty: () -> Unit,
    onChooseDeleteAndUnassign: () -> Unit,
    onConfirmDeleteAndUnassign: () -> Unit,
    onDismiss: () -> Unit,
) {
    val f = LocalFormatting.current
    when (dialog) {
        is RemovalDialog.ArchiveConfirm -> ArchiveConfirmDialog(
            preview = dialog.preview,
            formatting = f,
            working = working,
            onConfirm = onConfirmArchive,
            onDismiss = onDismiss,
        )
        is RemovalDialog.DeleteEmptyConfirm -> DeleteEmptyConfirmDialog(
            preview = dialog.preview,
            formatting = f,
            working = working,
            onConfirm = onConfirmDeleteEmpty,
            onDismiss = onDismiss,
        )
        is RemovalDialog.RetireChoices -> RetireChoicesDialog(
            preview = dialog.preview,
            formatting = f,
            working = working,
            onArchive = onConfirmArchive,
            onDeleteAndUnassign = onChooseDeleteAndUnassign,
            onDismiss = onDismiss,
        )
        is RemovalDialog.DeleteAndUnassignConfirm -> DeleteAndUnassignConfirmDialog(
            preview = dialog.preview,
            formatting = f,
            working = working,
            onConfirm = onConfirmDeleteAndUnassign,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun ArchiveConfirmDialog(
    preview: AccountRemovalPreview,
    formatting: Formatting,
    working: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        modifier = Modifier.testTag("account_archive_dialog"),
        title = { Text(stringResource(R.string.account_archive_title, preview.name)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (preview.hasNonZeroAmount) {
                    Text(
                        text = balanceNotice(
                            preview = preview,
                            formatting = formatting,
                            assetRes = R.string.account_archive_balance_asset,
                            debtRes = R.string.account_archive_balance_debt,
                            creditRes = R.string.account_archive_balance_credit,
                        ),
                        modifier = Modifier.testTag("removal_balance_notice"),
                    )
                }
                Text(
                    text = if (preview.hasTransactions) {
                        pluralStringResource(
                            R.plurals.account_archive_body_with_tx,
                            preview.transactionCount,
                            preview.transactionCount,
                        )
                    } else {
                        stringResource(R.string.account_archive_body_empty)
                    },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !working,
                modifier = Modifier.testTag("removal_confirm_archive"),
            ) { Text(stringResource(R.string.account_action_archive)) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !working,
                modifier = Modifier.testTag("removal_cancel"),
            ) { Text(stringResource(R.string.form_cancel)) }
        },
    )
}

@Composable
private fun DeleteEmptyConfirmDialog(
    preview: AccountRemovalPreview,
    formatting: Formatting,
    working: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        modifier = Modifier.testTag("account_delete_empty_dialog"),
        title = { Text(stringResource(R.string.account_delete_title, preview.name)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (preview.hasNonZeroAmount) {
                    Text(
                        text = balanceNotice(
                            preview = preview,
                            formatting = formatting,
                            assetRes = R.string.account_delete_balance_asset,
                            debtRes = R.string.account_delete_balance_debt,
                            creditRes = R.string.account_delete_balance_credit,
                        ),
                        modifier = Modifier.testTag("removal_balance_notice"),
                    )
                }
                Text(stringResource(R.string.account_delete_empty_body))
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !working,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("removal_confirm_delete"),
            ) { Text(stringResource(R.string.account_action_delete)) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !working,
                modifier = Modifier.testTag("removal_cancel"),
            ) { Text(stringResource(R.string.form_cancel)) }
        },
    )
}

@Composable
private fun RetireChoicesDialog(
    preview: AccountRemovalPreview,
    formatting: Formatting,
    working: Boolean,
    onArchive: () -> Unit,
    onDeleteAndUnassign: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        modifier = Modifier.testTag("account_retire_dialog"),
        title = { Text(stringResource(R.string.account_retire_title, preview.name)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (preview.hasNonZeroAmount) {
                    Text(
                        text = balanceNotice(
                            preview = preview,
                            formatting = formatting,
                            assetRes = R.string.account_retire_balance_asset,
                            debtRes = R.string.account_retire_balance_debt,
                            creditRes = R.string.account_retire_balance_credit,
                        ),
                        modifier = Modifier.testTag("removal_balance_notice"),
                    )
                }
                Text(
                    pluralStringResource(
                        R.plurals.account_retire_body,
                        preview.transactionCount,
                        preview.transactionCount,
                    ),
                )
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onArchive,
                    enabled = !working,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("removal_choose_archive"),
                ) { Text(stringResource(R.string.account_action_archive)) }
                OutlinedButton(
                    onClick = onDeleteAndUnassign,
                    enabled = !working,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("removal_choose_delete_unassign"),
                ) { Text(stringResource(R.string.account_retire_delete_unassign)) }
                TextButton(
                    onClick = onDismiss,
                    enabled = !working,
                    modifier = Modifier
                        .align(Alignment.End)
                        .testTag("removal_cancel"),
                ) { Text(stringResource(R.string.form_cancel)) }
            }
        },
    )
}

@Composable
private fun DeleteAndUnassignConfirmDialog(
    preview: AccountRemovalPreview,
    formatting: Formatting,
    working: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        modifier = Modifier.testTag("account_delete_unassign_dialog"),
        title = { Text(stringResource(R.string.account_delete_title, preview.name)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (preview.hasNonZeroAmount) {
                    Text(
                        text = balanceNotice(
                            preview = preview,
                            formatting = formatting,
                            assetRes = R.string.account_delete_unassign_balance_asset,
                            debtRes = R.string.account_delete_unassign_balance_debt,
                            creditRes = R.string.account_delete_unassign_balance_credit,
                        ),
                        modifier = Modifier.testTag("removal_balance_notice"),
                    )
                }
                Text(
                    text = deleteUnassignBreakdown(preview),
                    modifier = Modifier.testTag("removal_unassign_breakdown"),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !working,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("removal_confirm_delete_unassign"),
            ) { Text(stringResource(R.string.account_delete_unassign_confirm)) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !working,
                modifier = Modifier.testTag("removal_cancel"),
            ) { Text(stringResource(R.string.form_cancel)) }
        },
    )
}

@Composable
private fun balanceNotice(
    preview: AccountRemovalPreview,
    formatting: Formatting,
    @StringRes assetRes: Int,
    @StringRes debtRes: Int,
    @StringRes creditRes: Int,
): String = when {
    preview.family == AccountFamily.ASSET -> stringResource(
        assetRes,
        formatting.amount(preview.amountMinor, SignStyle.BALANCE),
    )
    preview.amountMinor < 0L -> stringResource(
        creditRes,
        formatting.amount(preview.amountMinor, SignStyle.NONE),
    )
    else -> stringResource(
        debtRes,
        formatting.amount(preview.amountMinor, SignStyle.NONE),
    )
}

@Composable
private fun deleteUnassignBreakdown(preview: AccountRemovalPreview): String {
    val unassignCount = preview.unassignCount
    val adjustmentCount = preview.adjustmentCount
    return when {
        unassignCount > 0 && adjustmentCount > 0 -> stringResource(
            R.string.account_delete_unassign_body_both,
            pluralStringResource(R.plurals.account_unassign_count, unassignCount, unassignCount),
            pluralStringResource(R.plurals.account_adjustment_count, adjustmentCount, adjustmentCount),
        )
        unassignCount > 0 -> stringResource(
            R.string.account_delete_unassign_body_ordinary_only,
            pluralStringResource(R.plurals.account_unassign_count, unassignCount, unassignCount),
        )
        else -> stringResource(
            R.string.account_delete_unassign_body_adjustments_only,
            pluralStringResource(R.plurals.account_adjustment_count, adjustmentCount, adjustmentCount),
        )
    }
}
