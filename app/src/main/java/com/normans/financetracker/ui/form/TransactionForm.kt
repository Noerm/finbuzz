package com.normans.financetracker.ui.form

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.normans.financetracker.R
import com.normans.financetracker.core.money.AmountError
import com.normans.financetracker.data.db.CategoryEntity
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.components.ConfirmDialog
import com.normans.financetracker.ui.components.LocalFormatting
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

data class FormCallbacks(
    val onType: (TxType) -> Unit,
    val onAmount: (String) -> Unit,
    val onTitle: (String) -> Unit,
    val onDate: (LocalDate) -> Unit,
    val onTime: (LocalTime) -> Unit,
    val onCategory: (String?) -> Unit,
    val onNote: (String) -> Unit,
    val onSave: () -> Unit,
    val onCancel: () -> Unit,
    val onAmountChip: (Long) -> Unit = {},
)

/** The shared transaction form (UI.md §5). Validation messages appear only after Save. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransactionForm(
    state: FormUiState,
    categories: List<CategoryEntity>,
    callbacks: FormCallbacks,
    modifier: Modifier = Modifier,
) {
    val f = LocalFormatting.current
    val fields = state.fields
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val types = listOf(TxType.EXPENSE to R.string.form_type_expense, TxType.INCOME to R.string.form_type_income)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            types.forEachIndexed { index, (type, label) ->
                SegmentedButton(
                    selected = fields.type == type,
                    onClick = { callbacks.onType(type) },
                    shape = SegmentedButtonDefaults.itemShape(index, types.size),
                ) { Text(stringResource(label)) }
            }
        }

        if (state.amountChips.isNotEmpty()) {
            Text(stringResource(R.string.review_amount_chips), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.amountChips.forEach { minor ->
                    FilterChip(
                        selected = false,
                        onClick = { callbacks.onAmountChip(minor) },
                        label = { Text(f.amount(minor)) },
                        modifier = Modifier.testTag("amount_chip_$minor"),
                    )
                }
            }
        }

        val symbol: @Composable () -> Unit = { Text(f.currency.symbol) }
        OutlinedTextField(
            value = fields.amountText,
            onValueChange = callbacks.onAmount,
            label = { Text(stringResource(R.string.form_amount)) },
            prefix = if (f.symbolAfter) null else symbol,
            suffix = if (f.symbolAfter) symbol else null,
            placeholder = { Text(if (f.currency.decimals == 0) "0" else "0" + f.money.decimalSeparator + "0".repeat(f.currency.decimals)) },
            isError = state.amountError != null,
            supportingText = state.amountError?.let { error ->
                {
                    Text(
                        stringResource(
                            if (error == AmountError.TOO_LARGE) R.string.form_error_amount_large else R.string.form_error_amount,
                        ),
                    )
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("form_amount"),
        )

        OutlinedTextField(
            value = fields.title,
            onValueChange = callbacks.onTitle,
            label = { Text(stringResource(R.string.form_title)) },
            isError = state.titleError,
            supportingText = if (state.titleError) {
                { Text(stringResource(R.string.form_error_title)) }
            } else {
                null
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("form_title"),
        )

        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(stringResource(R.string.form_date_time), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { pickingDate = true }, modifier = Modifier.testTag("form_date")) {
                Text("${f.dates.formDate(fields.date)} · ${f.dates.formTime(fields.time)}")
            }
        }

        Text(stringResource(R.string.form_category), style = MaterialTheme.typography.bodyLarge)
        if (categories.isEmpty()) {
            Text(stringResource(R.string.form_no_categories), style = MaterialTheme.typography.bodySmall)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                categories.forEach { category ->
                    FilterChip(
                        selected = fields.categoryId == category.id,
                        onClick = { callbacks.onCategory(if (fields.categoryId == category.id) null else category.id) },
                        label = { Text(category.name) },
                    )
                }
            }
        }

        OutlinedTextField(
            value = fields.note,
            onValueChange = callbacks.onNote,
            label = { Text(stringResource(R.string.form_note)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, androidx.compose.ui.Alignment.End)) {
            OutlinedButton(onClick = callbacks.onCancel) { Text(stringResource(R.string.form_cancel)) }
            Button(onClick = callbacks.onSave, enabled = !state.saving, modifier = Modifier.testTag("form_save")) {
                Text(stringResource(R.string.form_save))
            }
        }
    }

    if (pickingDate) {
        DateDialog(
            initial = fields.date,
            onDismiss = { pickingDate = false },
            onPicked = {
                callbacks.onDate(it)
                pickingDate = false
                pickingTime = true
            },
        )
    }
    if (pickingTime) {
        TimeDialog(
            initial = fields.time,
            onDismiss = { pickingTime = false },
            onPicked = {
                callbacks.onTime(it)
                pickingTime = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(initial: LocalDate, onDismiss: () -> Unit, onPicked: (LocalDate) -> Unit) {
    // The Material date picker works in UTC milliseconds at midnight.
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val millis = pickerState.selectedDateMillis
                if (millis != null) onPicked(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()) else onDismiss()
            }) { Text(stringResource(R.string.form_date_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.form_cancel)) } },
    ) {
        DatePicker(state = pickerState)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(initial: LocalTime, onDismiss: () -> Unit, onPicked: (LocalTime) -> Unit) {
    val pickerState = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.form_time_title)) },
        text = { TimePicker(state = pickerState) },
        confirmButton = {
            TextButton(onClick = { onPicked(LocalTime.of(pickerState.hour, pickerState.minute)) }) {
                Text(stringResource(R.string.form_date_ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.form_cancel)) } },
    )
}

/** "Discard this transaction?" (UI.md §5). */
@Composable
fun DiscardDraftDialog(onDiscard: () -> Unit, onKeepEditing: () -> Unit) {
    ConfirmDialog(
        title = stringResource(R.string.form_discard_title),
        body = null,
        confirmLabel = stringResource(R.string.form_discard_confirm),
        dismissLabel = stringResource(R.string.form_discard_keep),
        onConfirm = onDiscard,
        onDismiss = onKeepEditing,
        destructive = true,
    )
}
