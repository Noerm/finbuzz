package com.normans.financetracker.ui.statement

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.normans.financetracker.R
import com.normans.financetracker.data.ImportResult
import com.normans.financetracker.data.db.CategoryEntity
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.AmountLayout
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.ProposedRow
import com.normans.financetracker.statement.StatementError
import com.normans.financetracker.statement.StatementKind
import com.normans.financetracker.statement.TotalsCheck
import com.normans.financetracker.ui.components.ConfirmDialog
import com.normans.financetracker.ui.components.LocalFormatting
import com.normans.financetracker.ui.components.MoneyText

/** The import flow: one destination whose content follows [ImportViewModel.state]. */
@Composable
fun ImportScreen(
    vm: ImportViewModel,
    categories: List<CategoryEntity>,
    onExit: () -> Unit,
    onChooseAnother: () -> Unit,
    onEnterByHand: () -> Unit,
    onSaved: (ImportResult) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(vm) {
        vm.events.collect { if (it is ImportEvent.Saved) onSaved(it.result) }
    }
    when (val s = state) {
        is ImportUiState.Reading -> ReadingScreen(s.fileName) {
            vm.cancel()
            onExit()
        }
        is ImportUiState.NeedsPassword -> PasswordScreen(s, onOpen = vm::submitPassword, onCancel = {
            vm.cancel()
            onExit()
        })
        is ImportUiState.Failed -> FileErrorScreen(s.error, onChooseAnother, onEnterByHand)
        is ImportUiState.Mapping -> MappingScreen(s, vm, onBack = {
            // From Change columns, Back returns to the Preview; otherwise it closes the import.
            if (!vm.backFromMapping()) {
                vm.cancel()
                onExit()
            }
        })
        is ImportUiState.Preview -> PreviewScreen(s, categories, vm, onDiscard = {
            vm.cancel()
            onExit()
        })
    }
}

@Composable
private fun ReadingScreen(fileName: String?, onCancel: () -> Unit) {
    BackHandler(onBack = onCancel)
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        CircularProgressIndicator()
        Text(
            if (fileName != null) stringResource(R.string.import_reading, fileName) else stringResource(R.string.import_reading_unknown),
            style = MaterialTheme.typography.bodyLarge,
        )
        TextButton(onClick = onCancel) { Text(stringResource(R.string.import_cancel)) }
    }
}

@Composable
fun errorText(error: StatementError): String = when (error) {
    StatementError.NoTextLayer -> stringResource(R.string.import_error_no_text)
    StatementError.Unsupported -> stringResource(R.string.import_error_unsupported)
    StatementError.NoTransactions -> stringResource(R.string.import_error_no_rows)
    is StatementError.NothingReadable -> pluralStringResource(R.plurals.import_error_nothing_readable, error.lines, error.lines)
    StatementError.CannotOpen -> stringResource(R.string.import_error_cannot_open)
}

@Composable
private fun FileErrorScreen(error: StatementError, onChooseAnother: () -> Unit, onEnterByHand: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(40.dp))
        Text(errorText(error), style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onChooseAnother) { Text(stringResource(R.string.import_choose_another)) }
        OutlinedButton(onClick = onEnterByHand) { Text(stringResource(R.string.import_enter_by_hand)) }
    }
}

/** Password prompt for protected PDFs (design.md; Requirement 58). The text is never saved. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PasswordScreen(state: ImportUiState.NeedsPassword, onOpen: (String) -> Unit, onCancel: () -> Unit) {
    // Plain remember, not rememberTextFieldState (which is saveable): the password must not enter
    // the saved-instance bundle (Requirement 58.5).
    val password = remember { TextFieldState() }
    var visible by remember { mutableStateOf(false) }
    BackHandler(onBack = onCancel)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.password_title)) },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .padding(16.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.password_body, state.fileName), style = MaterialTheme.typography.bodyLarge)
            OutlinedSecureTextField(
                state = password,
                label = { Text(stringResource(R.string.password_label)) },
                isError = state.wrong,
                supportingText = if (state.wrong) {
                    { Text(stringResource(R.string.password_wrong)) }
                } else {
                    null
                },
                textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                trailingIcon = {
                    IconButton(onClick = { visible = !visible }) {
                        Icon(
                            if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = stringResource(if (visible) R.string.password_hide else R.string.password_show),
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pdf_password"),
            )
            Text(stringResource(R.string.password_note), style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.import_cancel)) }
                Button(
                    onClick = {
                        val typed = password.text.toString()
                        password.clearText()
                        onOpen(typed)
                    },
                    enabled = password.text.isNotEmpty() && !state.checking,
                    modifier = Modifier.testTag("pdf_open"),
                ) { Text(stringResource(R.string.password_open)) }
            }
        }
    }
}

/** Match columns (UI.md §5.2). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MappingScreen(state: ImportUiState.Mapping, vm: ImportViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val sel = state.selection
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.mapping_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(if (state.changing) R.string.mapping_intro_change else R.string.mapping_intro))
            SampleTable(state.header, state.sample)
            val columns = state.header.mapIndexed { i, h -> i to h.ifBlank { null } }
            ColumnPicker(stringResource(R.string.mapping_date), columns, sel.date, "map_date") { c -> vm.updateSelection { it.copy(date = c) } }
            ColumnPicker(stringResource(R.string.mapping_description), columns, sel.description, "map_description") { c ->
                vm.updateSelection { it.copy(description = c) }
            }
            Text(stringResource(R.string.mapping_amounts), style = MaterialTheme.typography.bodyLarge)
            Column(Modifier.selectableGroup()) {
                listOf(
                    AmountLayout.SPLIT to R.string.mapping_split,
                    AmountLayout.SIGNED to R.string.mapping_signed,
                    AmountLayout.BALANCE to R.string.mapping_balance_layout,
                    AmountLayout.CHARGES_UNLESS_CREDIT to R.string.mapping_charges,
                ).forEach { (layout, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = sel.layout == layout,
                                onClick = { vm.updateSelection { it.copy(layout = layout) } },
                                role = Role.RadioButton,
                            )
                            .padding(vertical = 4.dp)
                            .testTag("map_layout_${layout.stored}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = sel.layout == layout, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(label))
                    }
                }
            }
            if (sel.layout == AmountLayout.SPLIT) {
                ColumnPicker(stringResource(R.string.mapping_debit), columns, sel.debit, "map_debit") { c -> vm.updateSelection { it.copy(debit = c) } }
                ColumnPicker(stringResource(R.string.mapping_credit), columns, sel.credit, "map_credit") { c -> vm.updateSelection { it.copy(credit = c) } }
            } else {
                ColumnPicker(stringResource(R.string.mapping_amount), columns, sel.amount, "map_amount") { c -> vm.updateSelection { it.copy(amount = c) } }
            }
            if (sel.layout == AmountLayout.BALANCE) {
                ColumnPicker(stringResource(R.string.mapping_balance), columns, sel.balance, "map_balance") { c ->
                    vm.updateSelection { it.copy(balance = c) }
                }
            }
            Picker(
                label = stringResource(R.string.mapping_date_format),
                options = DateOrder.entries.map { it to it.label },
                selected = sel.dateOrder,
                tag = "map_date_format",
            ) { o -> vm.updateSelection { it.copy(dateOrder = o) } }
            if (state.noRows) {
                Text(stringResource(R.string.mapping_no_rows), color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = vm::applyMapping,
                enabled = sel.complete,
                modifier = Modifier
                    .align(Alignment.End)
                    .testTag("map_continue"),
            ) { Text(stringResource(R.string.mapping_continue)) }
        }
    }
}

@Composable
private fun SampleTable(header: List<String>, rows: List<List<String>>) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(8.dp),
        ) {
            header.indices.forEach { col ->
                Column(Modifier.padding(horizontal = 8.dp)) {
                    Text(header[col], style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    rows.forEach { r -> Text(r.getOrElse(col) { "" }, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                }
            }
        }
    }
}

@Composable
private fun ColumnPicker(label: String, columns: List<Pair<Int, String?>>, selected: Int?, tag: String, onSelect: (Int) -> Unit) {
    val names = columns.map { (i, h) -> i to (h ?: stringResource(R.string.mapping_column_n, i + 1)) }
    Picker(label, names, selected, tag, onSelect)
}

@Composable
private fun <T> Picker(label: String, options: List<Pair<T, String>>, selected: T?, tag: String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag(tag)) {
                Text(options.firstOrNull { it.first == selected }?.second ?: stringResource(R.string.mapping_unset), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (value, name) ->
                    DropdownMenuItem(text = { Text(name) }, onClick = {
                        onSelect(value)
                        open = false
                    })
                }
            }
        }
    }
}

/** Import preview (UI.md §5.3). Only checked rows are written, all at once, after Save. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PreviewScreen(state: ImportUiState.Preview, categories: List<CategoryEntity>, vm: ImportViewModel, onDiscard: () -> Unit) {
    val plan = state.plan
    val f = LocalFormatting.current
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var confirmChange by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ProposedRow?>(null) }
    BackHandler { confirmDiscard = true }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(pluralStringResource(R.plurals.preview_title, plan.rows.size, plan.rows.size)) },
                navigationIcon = {
                    IconButton(onClick = { confirmDiscard = true }) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.preview_close))
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Button(
                    onClick = vm::save,
                    enabled = plan.selectedCount > 0 && !state.saving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(16.dp)
                        .testTag("preview_save"),
                ) {
                    Text(
                        if (plan.selectedCount == 0) {
                            stringResource(R.string.preview_select_rows)
                        } else {
                            pluralStringResource(R.plurals.preview_save, plan.selectedCount, plan.selectedCount)
                        },
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            item(key = "summary") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val parts = buildList {
                        add(pluralStringResource(R.plurals.preview_selected, plan.selectedCount, plan.selectedCount))
                        if (plan.duplicateCount > 0) add(pluralStringResource(R.plurals.preview_duplicates, plan.duplicateCount, plan.duplicateCount))
                        if (plan.unreadable > 0) add(pluralStringResource(R.plurals.preview_unreadable, plan.unreadable, plan.unreadable))
                    }
                    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("preview_counts"))
                    if (plan.mixedCurrency) Banner(stringResource(R.string.preview_mixed_currency, f.currency.symbol))
                    if (plan.allDuplicates) Banner(stringResource(R.string.preview_all_duplicates))
                    when (val totals = state.totals) {
                        TotalsCheck.Matches -> Text(
                            stringResource(R.string.preview_totals_match),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("preview_totals"),
                        )
                        is TotalsCheck.Mismatch -> Banner(
                            stringResource(R.string.preview_totals_mismatch) + " " +
                                stringResource(R.string.preview_totals_difference, f.amount(totals.differenceMinor)),
                            Modifier.testTag("preview_totals"),
                        )
                        null -> Unit
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = vm::selectAll) { Text(stringResource(R.string.preview_select_all)) }
                        TextButton(onClick = vm::selectNone) { Text(stringResource(R.string.preview_select_none)) }
                        if (state.columns) {
                            TextButton(
                                onClick = { if (state.edited) confirmChange = true else vm.changeColumns() },
                                enabled = !state.saving,
                                modifier = Modifier.testTag("preview_change_columns"),
                            ) { Text(stringResource(R.string.preview_change_columns)) }
                        }
                    }
                    HorizontalDivider()
                }
            }
            items(plan.rows, key = { it.index }) { row ->
                PreviewRow(row, categories, onToggle = { vm.toggle(row.index) }, onEdit = { editing = row })
                HorizontalDivider()
            }
        }
    }

    editing?.let { row ->
        RowEditSheet(row, categories, onDone = { type, title, category ->
            vm.editRow(row.index, type, title, category)
            editing = null
        }, onDismiss = { editing = null })
    }

    if (confirmChange) {
        ConfirmDialog(
            title = stringResource(R.string.preview_change_title),
            body = stringResource(R.string.preview_change_body),
            confirmLabel = stringResource(R.string.preview_change_columns),
            dismissLabel = stringResource(R.string.import_cancel),
            onConfirm = {
                confirmChange = false
                vm.changeColumns()
            },
            onDismiss = { confirmChange = false },
        )
    }
    if (confirmDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.preview_discard_title),
            body = stringResource(R.string.preview_discard_body),
            confirmLabel = stringResource(R.string.preview_discard_confirm),
            dismissLabel = stringResource(R.string.preview_discard_keep),
            onConfirm = {
                confirmDiscard = false
                onDiscard()
            },
            onDismiss = { confirmDiscard = false },
            destructive = true,
        )
    }
    if (state.saveFailed) {
        AlertDialog(
            onDismissRequest = vm::dismissSaveFailure,
            title = { Text(stringResource(R.string.preview_failed_title)) },
            confirmButton = { TextButton(onClick = vm::save) { Text(stringResource(R.string.preview_try_again)) } },
            dismissButton = { TextButton(onClick = vm::dismissSaveFailure) { Text(stringResource(R.string.import_cancel)) } },
        )
    }
}

@Composable
private fun Banner(text: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun PreviewRow(row: ProposedRow, categories: List<CategoryEntity>, onToggle: () -> Unit, onEdit: () -> Unit) {
    val f = LocalFormatting.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        val include = stringResource(R.string.preview_include, row.title)
        Checkbox(
            checked = row.checked,
            onCheckedChange = { onToggle() },
            modifier = Modifier
                .testTag("check_${row.index}")
                .semantics { contentDescription = include },
        )
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(f.dates.dayMonth(row.date), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(56.dp))
                Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                MoneyText(row.amountMinor, row.type)
            }
            val category = categories.firstOrNull { it.id == row.categoryId }?.name ?: stringResource(R.string.preview_no_category)
            val type = stringResource(if (row.type == TxType.INCOME) R.string.form_type_income else R.string.form_type_expense)
            Text("$type · $category", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 56.dp))
            row.duplicateOf?.let { dup ->
                Row(Modifier.padding(start = 56.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.WarningAmber, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(R.string.preview_duplicate_of, dup.title, f.dates.dayMonth(dup.date)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RowEditSheet(row: ProposedRow, categories: List<CategoryEntity>, onDone: (TxType, String, String?) -> Unit, onDismiss: () -> Unit) {
    var type by remember { mutableStateOf(row.type) }
    var title by remember { mutableStateOf(row.title) }
    var category by remember { mutableStateOf(row.categoryId) }
    var titleError by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val types = listOf(TxType.EXPENSE to R.string.form_type_expense, TxType.INCOME to R.string.form_type_income)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                types.forEachIndexed { i, (t, label) ->
                    SegmentedButton(
                        selected = type == t,
                        onClick = {
                            type = t
                            if (categories.firstOrNull { it.id == category }?.kind != t) category = null
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, types.size),
                    ) { Text(stringResource(label)) }
                }
            }
            OutlinedTextField(
                value = title,
                onValueChange = {
                    title = it
                    titleError = false
                },
                label = { Text(stringResource(R.string.form_title)) },
                isError = titleError,
                supportingText = if (titleError) {
                    { Text(stringResource(R.string.form_error_title)) }
                } else {
                    null
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(stringResource(R.string.form_category))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                categories.filter { it.kind == type && (!it.hidden || it.id == category) }.forEach { c ->
                    FilterChip(selected = category == c.id, onClick = { category = if (category == c.id) null else c.id }, label = { Text(c.name) })
                }
            }
            Button(
                onClick = { if (title.isBlank()) titleError = true else onDone(type, title, category) },
                modifier = Modifier.align(Alignment.End),
            ) { Text(stringResource(R.string.preview_edit_done)) }
        }
    }
}

/** Shown on Home after a confirmed import (UI.md §5.4). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ImportResultSheet(result: ImportResult, onMonth: (java.time.YearMonth) -> Unit, onDone: () -> Unit) {
    val f = LocalFormatting.current
    ModalBottomSheet(onDismissRequest = onDone) {
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.result_title), style = MaterialTheme.typography.titleLarge)
            val parts = buildList {
                add(pluralStringResource(R.plurals.result_saved, result.saved, result.saved))
                add(pluralStringResource(R.plurals.result_skipped, result.skippedDuplicates, result.skippedDuplicates))
                if (result.kind == StatementKind.PDF && result.unreadable > 0) {
                    add(pluralStringResource(R.plurals.preview_unreadable, result.unreadable, result.unreadable))
                }
            }
            Text(parts.joinToString(" · "), modifier = Modifier.testTag("result_counts"))
            if (result.months.isNotEmpty()) {
                Text(stringResource(R.string.result_months), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    result.months.forEach { (month, count) ->
                        FilterChip(
                            selected = false,
                            onClick = { onMonth(month) },
                            label = { Text(stringResource(R.string.result_month_chip, f.dates.monthShort(month), count)) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Button(onClick = onDone, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.result_done)) }
        }
    }
}

/** The outlined import card at the top of the Add tab (UI.md §5, §9 Q1). */
@Composable
fun ImportCard(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .testTag("import_card"),
        colors = CardDefaults.outlinedCardColors(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.import_card_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.import_card_body), style = MaterialTheme.typography.bodySmall)
        }
    }
}
