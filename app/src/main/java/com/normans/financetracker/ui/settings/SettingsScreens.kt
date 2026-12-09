package com.normans.financetracker.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.normans.financetracker.R
import com.normans.financetracker.core.money.MoneyFormatter
import com.normans.financetracker.core.money.SignStyle
import com.normans.financetracker.data.AppSettings
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.domain.WeekStart
import com.normans.financetracker.ui.UserMessage
import com.normans.financetracker.ui.components.ConfirmDialog
import com.normans.financetracker.ui.components.LocalFormatting

@Composable
private fun SectionHeader(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(top = 20.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

/** Settings (UI.md §6). No sign-in, email, sync, or backup anywhere (PRD §8.4). */
@Composable
fun SettingsScreen(
    vm: SettingsViewModel,
    onOpenCurrency: () -> Unit,
    onOpenCategories: () -> Unit,
    onFailure: (UserMessage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = settings ?: return
    var name by rememberSaveable { mutableStateOf(s.displayName.orEmpty()) }

    LaunchedEffect(vm) {
        vm.failures.collect { message ->
            onFailure(message)
            name = vm.settings.value?.displayName.orEmpty()
        }
    }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        Text(
            stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )

        SectionHeader(stringResource(R.string.settings_section_profile))
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                vm.setDisplayName(it)
            },
            label = { Text(stringResource(R.string.settings_display_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_name"),
        )
        Spacer(Modifier.padding(4.dp))
        Text(stringResource(R.string.settings_week_start), style = MaterialTheme.typography.bodyLarge)
        TwoChoice(
            first = stringResource(R.string.settings_week_monday),
            second = stringResource(R.string.settings_week_sunday),
            secondSelected = s.weekStart == WeekStart.SUNDAY,
            onSelect = { sunday -> vm.setWeekStart(if (sunday) WeekStart.SUNDAY else WeekStart.MONDAY) },
        )

        SectionHeader(stringResource(R.string.settings_section_appearance))
        Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.bodyLarge)
        Column(Modifier.selectableGroup()) {
            listOf(
                ThemeSetting.SYSTEM to R.string.settings_theme_system,
                ThemeSetting.LIGHT to R.string.settings_theme_light,
                ThemeSetting.DARK to R.string.settings_theme_dark,
            ).forEach { (theme, label) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected = s.theme == theme, onClick = { vm.setTheme(theme) }, role = Role.RadioButton)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = s.theme == theme, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        SectionHeader(stringResource(R.string.settings_section_currency))
        CurrencyRows(s, onOpenCurrency, onSymbolAfter = vm::setSymbolAfter)

        SectionHeader(stringResource(R.string.settings_section_categories))
        ListItem(
            headlineContent = { Text(stringResource(R.string.settings_manage_categories)) },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
            modifier = Modifier.clickable(onClick = onOpenCategories),
        )

        SectionHeader(stringResource(R.string.settings_section_about))
        Text(stringResource(R.string.settings_about_body), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun CurrencyRows(s: AppSettings, onOpenCurrency: () -> Unit, onSymbolAfter: (Boolean) -> Unit) {
    val f = LocalFormatting.current
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_currency)) },
        supportingContent = { Text(stringResource(R.string.settings_currency_value, s.currency.code, s.currency.symbol)) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier
            .clickable(onClick = onOpenCurrency)
            .testTag("settings_currency"),
    )
    Text(stringResource(R.string.settings_symbol_position), style = MaterialTheme.typography.bodyLarge)
    TwoChoice(
        first = stringResource(R.string.settings_symbol_before),
        second = stringResource(R.string.settings_symbol_after),
        secondSelected = s.symbolAfter,
        onSelect = onSymbolAfter,
    )
    Row(Modifier.padding(vertical = 8.dp)) {
        Text(stringResource(R.string.settings_decimal_places), modifier = Modifier.weight(1f))
        Text(stringResource(R.string.settings_decimal_places_value, s.currency.decimals))
    }
    Row(Modifier.padding(vertical = 4.dp)) {
        Text(stringResource(R.string.settings_preview), modifier = Modifier.weight(1f))
        Text(
            f.money.format(previewMinor(s.currency), s.currency, s.symbolAfter, SignStyle.NONE),
            modifier = Modifier.testTag("settings_preview"),
        )
    }
}

@Composable
private fun TwoChoice(first: String, second: String, secondSelected: Boolean, onSelect: (Boolean) -> Unit) {
    SingleChoiceSegmentedButtonRow(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        SegmentedButton(
            selected = !secondSelected,
            onClick = { onSelect(false) },
            shape = SegmentedButtonDefaults.itemShape(0, 2),
        ) { Text(first) }
        SegmentedButton(
            selected = secondSelected,
            onClick = { onSelect(true) },
            shape = SegmentedButtonDefaults.itemShape(1, 2),
        ) { Text(second) }
    }
}

/** Currency picker (UI.md §6.1). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CurrencyPickerScreen(vm: CurrencyPickerViewModel, onBack: () -> Unit, onDone: () -> Unit, onFailed: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val f = LocalFormatting.current

    LaunchedEffect(vm) {
        vm.events.collect {
            when (it) {
                PickerEvent.Done -> onDone()
                PickerEvent.Failed -> onFailed()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.currency_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            OutlinedTextField(
                value = state.query,
                onValueChange = vm::setQuery,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.currency_search)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("currency_search"),
            )
            if (state.results.isEmpty()) {
                Text(
                    stringResource(R.string.currency_no_match, state.query),
                    modifier = Modifier.padding(16.dp),
                )
            }
            LazyColumn {
                items(state.results, key = { it.code }) { currency ->
                    ListItem(
                        leadingContent = { Text(currency.symbol, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(56.dp)) },
                        headlineContent = { Text("${currency.code}  ${currency.name}") },
                        trailingContent = { Text(stringResource(R.string.currency_decimals, currency.decimals)) },
                        modifier = Modifier.clickable { vm.pick(currency) },
                    )
                }
            }
        }
    }

    val pending = state.pending
    val current = state.current
    if (pending != null && current != null) {
        val money: MoneyFormatter = f.money
        val old = money.format(pending.exampleMinor, current.currency, current.symbolAfter, SignStyle.BALANCE)
        val new = money.format(pending.exampleMinor, pending.target, pending.target.symbolAfterByDefault, SignStyle.BALANCE)
        ConfirmDialog(
            title = stringResource(R.string.currency_switch_title, pending.target.code),
            body = stringResource(R.string.currency_switch_body, old, new),
            confirmLabel = stringResource(R.string.currency_switch_confirm),
            dismissLabel = stringResource(R.string.currency_switch_cancel),
            onConfirm = vm::confirm,
            onDismiss = vm::cancel,
        )
    }
}

/** Settings › Manage categories (UI.md §6.3): rename and hide, no new categories. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesScreen(vm: CategoriesViewModel, onBack: () -> Unit, onFailure: (UserMessage) -> Unit) {
    val byKind by vm.byKind.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var renaming by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(vm) { vm.failures.collect(onFailure) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.categories_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            val kinds = listOf(TxType.EXPENSE to R.string.categories_tab_expense, TxType.INCOME to R.string.categories_tab_income)
            PrimaryTabRow(selectedTabIndex = tab) {
                kinds.forEachIndexed { index, (_, label) ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(stringResource(label)) })
                }
            }
            LazyColumn {
                items(byKind[kinds[tab].first].orEmpty(), key = { it.id }) { category ->
                    ListItem(
                        headlineContent = { Text(category.name) },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IconButton(onClick = { renaming = category.id to category.name }) {
                                    Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.categories_rename, category.name))
                                }
                                Text(stringResource(R.string.categories_visible), style = MaterialTheme.typography.labelMedium)
                                Switch(
                                    checked = !category.hidden,
                                    onCheckedChange = { vm.setVisible(category.id, it) },
                                    modifier = Modifier.testTag("visible_${category.seedKey}"),
                                )
                            }
                        },
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    renaming?.let { (id, original) ->
        RenameDialog(
            original = original,
            onSave = { name -> if (vm.rename(id, name)) renaming = null },
            onDismiss = { renaming = null },
        )
    }
}

@Composable
private fun RenameDialog(original: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(original) }
    var error by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.categories_rename_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    error = false
                },
                label = { Text(stringResource(R.string.categories_name)) },
                isError = error,
                supportingText = if (error) {
                    { Text(stringResource(R.string.categories_name_empty)) }
                } else {
                    null
                },
                singleLine = true,
                modifier = Modifier.testTag("rename_field"),
            )
        },
        confirmButton = {
            TextButton(onClick = { if (text.isBlank()) error = true else onSave(text) }) {
                Text(stringResource(R.string.categories_rename_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.categories_rename_cancel)) } },
    )
}
