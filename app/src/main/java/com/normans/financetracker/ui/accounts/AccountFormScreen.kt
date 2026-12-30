package com.normans.financetracker.ui.accounts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.normans.financetracker.R
import com.normans.financetracker.account.AccountAlias
import com.normans.financetracker.account.AccountFieldError
import com.normans.financetracker.core.money.SignStyle
import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.MatcherKind
import com.normans.financetracker.ui.capture.InstalledApp
import com.normans.financetracker.ui.components.ConfirmDialog
import com.normans.financetracker.ui.components.LocalFormatting
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Add and edit account screen (UI.md §P2.3, Requirements 66–69). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountFormScreen(
    vm: AccountFormViewModel,
    onSaved: (String) -> Unit,
    onNotFound: () -> Unit,
    onSaveFailed: (storageFull: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val f = LocalFormatting.current
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is AccountFormEvent.Saved -> onSaved(event.accountId)
                AccountFormEvent.NotFound -> onNotFound()
                is AccountFormEvent.SaveFailed -> onSaveFailed(event.storageFull)
            }
        }
    }

    val leave = { if (state.hasUnsavedChanges) confirmDiscard = true else onBack() }
    BackHandler(enabled = state.hasUnsavedChanges) { confirmDiscard = true }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (state.isEdit) R.string.account_form_edit_title else R.string.account_form_add_title,
                        ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = leave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        when {
            !state.loaded -> Unit
            state.notFound -> Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(R.string.account_not_found), style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onNotFound) { Text(stringResource(R.string.account_back_to_list)) }
            }
            else -> AccountFormBody(
                state = state,
                onName = vm::setName,
                onType = vm::setType,
                onProvider = vm::setProvider,
                onLast4 = vm::setLast4,
                onBalance = { vm.setBalanceText(it, f.currency) },
                onBalanceNegative = vm::setBalanceNegative,
                onOpeningIsAvailableCredit = vm::setOpeningIsAvailableCredit,
                onCreditLimit = { vm.setCreditLimitText(it, f.currency) },
                onPrincipal = { vm.setPrincipalText(it, f.currency) },
                onStatementDate = vm::setStatementDate,
                onDueDay = vm::setDueDayText,
                onToggleAppAlias = vm::toggleAppAlias,
                onAddKeywordAlias = vm::addKeywordAlias,
                onKeywordTextChanged = vm::onKeywordTextChanged,
                onRemoveAlias = vm::removeAlias,
                onSave = { vm.save(f.currency) },
                onCancel = leave,
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(16.dp),
            )
        }
    }

    if (confirmDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.account_form_discard_title),
            body = null,
            confirmLabel = stringResource(R.string.form_discard_confirm),
            dismissLabel = stringResource(R.string.form_discard_keep),
            onConfirm = {
                confirmDiscard = false
                onBack()
            },
            onDismiss = { confirmDiscard = false },
            destructive = true,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountFormBody(
    state: AccountFormUiState,
    onName: (String) -> Unit,
    onType: (AccountType) -> Unit,
    onProvider: (String) -> Unit,
    onLast4: (String) -> Unit,
    onBalance: (String) -> Unit,
    onBalanceNegative: (Boolean) -> Unit,
    onOpeningIsAvailableCredit: (Boolean) -> Unit,
    onCreditLimit: (String) -> Unit,
    onPrincipal: (String) -> Unit,
    onStatementDate: (LocalDate?) -> Unit,
    onDueDay: (String) -> Unit,
    onToggleAppAlias: (String) -> Unit,
    onAddKeywordAlias: (String) -> Boolean,
    onKeywordTextChanged: () -> Unit,
    onRemoveAlias: (AccountAlias) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val f = LocalFormatting.current
    val fields = state.fields
    val family = fields.type.family
    val placeholder = if (f.currency.decimals == 0) {
        "0"
    } else {
        "0" + f.money.decimalSeparator + "0".repeat(f.currency.decimals)
    }
    val currencySymbol: @Composable () -> Unit = { Text(f.currency.symbol) }

    var typeMenuOpen by remember { mutableStateOf(false) }
    var providerMenuOpen by remember { mutableStateOf(false) }
    var pickingStatementDate by rememberSaveable { mutableStateOf(false) }
    var pickingApps by rememberSaveable { mutableStateOf(false) }
    var keywordInput by rememberSaveable { mutableStateOf("") }
    val stackedControls = LocalDensity.current.fontScale >= 1.5f

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Account name (required)
        val nameBlank = AccountFieldError.NAME_BLANK in state.fieldErrors
        val nameNumber = AccountFieldError.NAME_HAS_FULL_NUMBER in state.fieldErrors
        val nameError = nameBlank || nameNumber
        OutlinedTextField(
            value = fields.name,
            onValueChange = onName,
            label = { Text(stringResource(R.string.account_form_name)) },
            isError = nameError,
            supportingText = if (nameError) {
                {
                    Text(
                        stringResource(
                            if (nameNumber) R.string.account_form_error_full_number else R.string.account_form_error_name,
                        ),
                    )
                }
            } else {
                null
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("account_name"),
        )

        // Account type (required; family locked on edit when transactions exist)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.account_form_type), style = MaterialTheme.typography.labelLarge)
            val canChangeType = state.allowedTypes.size > 1
            Box(Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { if (canChangeType) typeMenuOpen = true },
                    enabled = canChangeType,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("account_type"),
                ) {
                    Text(
                        text = accountTypeLabel(fields.type),
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
                }
                DropdownMenu(expanded = typeMenuOpen, onDismissRequest = { typeMenuOpen = false }) {
                    state.allowedTypes.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(accountTypeLabel(option)) },
                            onClick = {
                                onType(option)
                                typeMenuOpen = false
                            },
                            modifier = Modifier.testTag("account_type_option_${option.stored}"),
                        )
                    }
                }
            }
            if (AccountFieldError.TYPE_FAMILY_LOCKED in state.fieldErrors) {
                Text(
                    text = stringResource(R.string.account_form_error_type_locked),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (AccountFieldError.TYPE_SIDE_LOCKED in state.fieldErrors) {
                Text(
                    text = stringResource(R.string.account_form_error_type_side_locked),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (state.typeRestricted) {
                Text(
                    text = stringResource(
                        if (state.typeFamilyLocked) {
                            R.string.account_form_type_locked_helper
                        } else {
                            R.string.account_form_error_type_side_locked
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("account_type_locked_helper"),
                )
            }
        }

        // Bank or provider (required; suggestions + custom text)
        val providerBlank = AccountFieldError.PROVIDER_BLANK in state.fieldErrors
        val providerNumber = AccountFieldError.PROVIDER_HAS_FULL_NUMBER in state.fieldErrors
        val providerError = providerBlank || providerNumber
        Box(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = fields.provider,
                onValueChange = onProvider,
                label = { Text(stringResource(R.string.account_form_provider)) },
                isError = providerError,
                supportingText = if (providerError) {
                    {
                        Text(
                            stringResource(
                                if (providerNumber) R.string.account_form_error_full_number else R.string.account_form_error_provider,
                            ),
                        )
                    }
                } else {
                    null
                },
                trailingIcon = {
                    if (state.providerSuggestions.isNotEmpty()) {
                        IconButton(
                            onClick = { providerMenuOpen = !providerMenuOpen },
                            modifier = Modifier.testTag("account_provider_menu"),
                        ) {
                            Icon(
                                Icons.Outlined.ArrowDropDown,
                                contentDescription = stringResource(R.string.account_form_provider_suggestions),
                            )
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("account_provider"),
            )
            DropdownMenu(
                expanded = providerMenuOpen && state.providerSuggestions.isNotEmpty(),
                onDismissRequest = { providerMenuOpen = false },
                modifier = Modifier.heightIn(max = 280.dp),
            ) {
                state.providerSuggestions.forEach { suggestion ->
                    DropdownMenuItem(
                        text = { Text(suggestion) },
                        onClick = {
                            onProvider(suggestion)
                            providerMenuOpen = false
                        },
                    )
                }
            }
        }

        // Last 4 digits (optional, digits only, max 4)
        val last4Error = AccountFieldError.LAST4_NOT_FOUR_DIGITS in state.fieldErrors
        OutlinedTextField(
            value = fields.last4,
            onValueChange = onLast4,
            label = { Text(stringResource(R.string.account_form_last4)) },
            prefix = { Text(stringResource(R.string.account_form_last4_prefix)) },
            isError = last4Error,
            supportingText = {
                Text(
                    stringResource(
                        if (last4Error) R.string.account_form_error_last4 else R.string.account_form_last4_helper,
                    ),
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("account_last4"),
        )

        // Credit limit (Revolving only, editable in both Add and Edit)
        if (family == AccountFamily.REVOLVING) {
            val limitTooLarge = AccountAmountField.CREDIT_LIMIT in state.tooLargeFields
            val limitError = AccountFieldError.CREDIT_LIMIT_INVALID in state.fieldErrors || limitTooLarge
            OutlinedTextField(
                value = fields.creditLimitText,
                onValueChange = onCreditLimit,
                label = { Text(stringResource(R.string.account_form_credit_limit)) },
                prefix = if (f.symbolAfter) null else currencySymbol,
                suffix = if (f.symbolAfter) currencySymbol else null,
                placeholder = { Text(placeholder) },
                isError = limitError,
                supportingText = if (limitError) {
                    {
                        Text(
                            stringResource(
                                if (limitTooLarge) R.string.form_error_amount_large else R.string.account_form_error_credit_limit,
                            ),
                        )
                    }
                } else {
                    null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("account_credit_limit"),
            )
        }

        // Opening balance (Add only) or Edit balance notice (Requirement 66.5)
        if (state.isEdit) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Text(
                    text = stringResource(R.string.account_form_edit_balance_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(12.dp)
                        .testTag("account_edit_balance_note"),
                )
            }
        } else {
            OpeningBalanceSection(
                state = state,
                placeholder = placeholder,
                currencySymbol = currencySymbol,
                onBalance = onBalance,
                onBalanceNegative = onBalanceNegative,
                onOpeningIsAvailableCredit = onOpeningIsAvailableCredit,
            )
        }

        // Original principal (Loan only, optional, Add & Edit)
        if (family == AccountFamily.LOAN) {
            val principalTooLarge = AccountAmountField.PRINCIPAL in state.tooLargeFields
            val principalError = AccountFieldError.PRINCIPAL_NOT_POSITIVE in state.fieldErrors || principalTooLarge
            OutlinedTextField(
                value = fields.principalText,
                onValueChange = onPrincipal,
                label = { Text(stringResource(R.string.account_form_principal)) },
                prefix = if (f.symbolAfter) null else currencySymbol,
                suffix = if (f.symbolAfter) currencySymbol else null,
                placeholder = { Text(placeholder) },
                isError = principalError,
                supportingText = if (principalError) {
                    {
                        Text(
                            stringResource(
                                if (principalTooLarge) R.string.form_error_amount_large else R.string.account_form_error_principal,
                            ),
                        )
                    }
                } else {
                    null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("account_principal"),
            )
        }

        // Billing cycle (Debt families only: Revolving & Loan, Requirements 68.4, 68.5, 69.1)
        if (family.isDebt) {
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text(
                text = stringResource(R.string.account_form_billing_section).uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { heading() },
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val dateControls: @Composable () -> Unit = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { pickingStatementDate = true },
                            modifier = Modifier.testTag("account_statement_date"),
                        ) {
                            Icon(
                                Icons.Outlined.CalendarToday,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                fields.statementDate?.let { f.dates.dayMonthYear(it) }
                                    ?: stringResource(R.string.account_form_choose_date),
                            )
                        }
                        if (fields.statementDate != null) {
                            IconButton(
                                onClick = { onStatementDate(null) },
                                modifier = Modifier.testTag("account_statement_date_clear"),
                            ) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.account_form_clear_date),
                                )
                            }
                        }
                    }
                }
                if (stackedControls) {
                    Text(
                        text = stringResource(R.string.account_form_statement_date),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    dateControls()
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.account_form_statement_date),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        dateControls()
                    }
                }
                Text(
                    text = stringResource(R.string.account_form_statement_helper),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val dueDayError = AccountFieldError.DUE_DAY_OUT_OF_RANGE in state.fieldErrors
            OutlinedTextField(
                value = fields.dueDayText,
                onValueChange = onDueDay,
                label = { Text(stringResource(R.string.account_form_due_day)) },
                isError = dueDayError,
                supportingText = {
                    Text(
                        stringResource(
                            if (dueDayError) R.string.account_form_error_due_day else R.string.account_form_due_day_helper,
                        ),
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("account_due_day"),
            )
        }

        // Notification aliases (optional, Requirement 66.2)
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text(
            text = stringResource(R.string.account_form_aliases_section).uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )

        val appAliases = fields.aliases.filter { it.kind == MatcherKind.APP }
        val appLabelsByPackage = remember(state.installedApps) {
            state.installedApps.associate { it.packageName to it.label }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (stackedControls) {
                Text(
                    text = stringResource(R.string.account_form_linked_apps),
                    style = MaterialTheme.typography.bodyLarge,
                )
                OutlinedButton(
                    onClick = { pickingApps = true },
                    modifier = Modifier.testTag("account_pick_apps"),
                ) { Text(stringResource(R.string.account_form_pick_apps)) }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.account_form_linked_apps),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = { pickingApps = true },
                        modifier = Modifier.testTag("account_pick_apps"),
                    ) { Text(stringResource(R.string.account_form_pick_apps)) }
                }
            }
            if (appAliases.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    appAliases.forEach { alias ->
                        val display = appLabelsByPackage[alias.value] ?: alias.value
                        InputChip(
                            selected = false,
                            onClick = { onRemoveAlias(alias) },
                            label = { Text(display) },
                            trailingIcon = {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.account_form_remove_alias, display),
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            modifier = Modifier.testTag("alias_app_${alias.value}"),
                        )
                    }
                }
            }
        }

        val keywordAliases = fields.aliases.filter { it.kind == MatcherKind.KEYWORD }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.account_form_keywords), style = MaterialTheme.typography.bodyLarge)
            if (keywordAliases.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    keywordAliases.forEach { alias ->
                        InputChip(
                            selected = false,
                            onClick = { onRemoveAlias(alias) },
                            label = { Text(alias.value) },
                            trailingIcon = {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.account_form_remove_alias, alias.value),
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                    }
                }
            }
            val addCurrentKeyword = {
                if (onAddKeywordAlias(keywordInput)) {
                    keywordInput = ""
                }
            }
            val keywordNumberError = AccountFieldError.KEYWORD_HAS_FULL_NUMBER in state.fieldErrors
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = keywordInput,
                    onValueChange = {
                        keywordInput = it
                        onKeywordTextChanged()
                    },
                    label = { Text(stringResource(R.string.account_form_keyword_hint)) },
                    isError = keywordNumberError,
                    supportingText = if (keywordNumberError) {
                        { Text(stringResource(R.string.account_form_error_full_number)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { addCurrentKeyword() }),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("account_keyword_input"),
                )
                OutlinedButton(
                    onClick = addCurrentKeyword,
                    enabled = keywordInput.isNotBlank(),
                    modifier = Modifier.testTag("account_keyword_add"),
                ) { Text(stringResource(R.string.account_form_keyword_add)) }
            }
        }

        // Actions
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.form_cancel)) }
            Button(
                onClick = onSave,
                enabled = !state.saving,
                modifier = Modifier.testTag("account_save"),
            ) { Text(stringResource(R.string.form_save)) }
        }
    }

    if (pickingStatementDate) {
        StatementDateDialog(
            initial = fields.statementDate ?: state.defaultStatementDate,
            onDismiss = { pickingStatementDate = false },
            onPicked = { date ->
                onStatementDate(date)
                pickingStatementDate = false
            },
        )
    }

    if (pickingApps) {
        AliasAppsSheet(
            apps = state.installedApps,
            loading = state.appsLoading,
            selected = fields.aliases.filter { it.kind == MatcherKind.APP }.map { it.value }.toSet(),
            onToggle = onToggleAppAlias,
            onDismiss = { pickingApps = false },
        )
    }
}

@Composable
private fun OpeningBalanceSection(
    state: AccountFormUiState,
    placeholder: String,
    currencySymbol: @Composable () -> Unit,
    onBalance: (String) -> Unit,
    onBalanceNegative: (Boolean) -> Unit,
    onOpeningIsAvailableCredit: (Boolean) -> Unit,
) {
    val f = LocalFormatting.current
    val fields = state.fields
    val family = fields.type.family
    val tooLarge = AccountAmountField.BALANCE in state.tooLargeFields
    val missing = AccountFieldError.BALANCE_MISSING in state.fieldErrors
    val isError = missing || tooLarge

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (family == AccountFamily.ASSET) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !fields.balanceNegative,
                    onClick = { onBalanceNegative(false) },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier.testTag("account_balance_positive"),
                ) { Text(stringResource(R.string.account_form_balance_positive), maxLines = 2, overflow = TextOverflow.Ellipsis) }
                SegmentedButton(
                    selected = fields.balanceNegative,
                    onClick = { onBalanceNegative(true) },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier.testTag("account_balance_negative"),
                ) { Text(stringResource(R.string.account_form_balance_negative), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        } else if (family == AccountFamily.REVOLVING) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !fields.openingIsAvailableCredit,
                    onClick = { onOpeningIsAvailableCredit(false) },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier.testTag("account_mode_outstanding"),
                ) { Text(stringResource(R.string.account_form_mode_outstanding), maxLines = 2, overflow = TextOverflow.Ellipsis) }
                SegmentedButton(
                    selected = fields.openingIsAvailableCredit,
                    onClick = { onOpeningIsAvailableCredit(true) },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier.testTag("account_mode_available"),
                ) { Text(stringResource(R.string.account_form_mode_available), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            if (AccountFieldError.AVAILABLE_CREDIT_NOT_FOR_TYPE in state.fieldErrors) {
                Text(
                    text = stringResource(R.string.account_form_error_available_type),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        val labelRes = when (family) {
            AccountFamily.ASSET -> R.string.account_form_current_balance
            AccountFamily.REVOLVING -> if (fields.openingIsAvailableCredit) {
                R.string.account_form_available_credit
            } else {
                R.string.account_form_outstanding
            }
            AccountFamily.LOAN -> R.string.account_form_outstanding
        }
        val missingErrorRes = when (family) {
            AccountFamily.ASSET -> R.string.account_form_error_balance
            AccountFamily.REVOLVING -> if (fields.openingIsAvailableCredit) {
                R.string.account_form_error_available
            } else {
                R.string.account_form_error_outstanding
            }
            AccountFamily.LOAN -> R.string.account_form_error_outstanding
        }

        OutlinedTextField(
            value = fields.balanceText,
            onValueChange = onBalance,
            label = { Text(stringResource(labelRes)) },
            prefix = if (f.symbolAfter) null else currencySymbol,
            suffix = if (f.symbolAfter) currencySymbol else null,
            placeholder = { Text(placeholder) },
            isError = isError,
            supportingText = if (isError) {
                {
                    Text(
                        stringResource(
                            if (tooLarge) R.string.form_error_amount_large else missingErrorRes,
                        ),
                    )
                }
            } else {
                { Text(stringResource(R.string.account_form_anchor_note)) }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("account_balance"),
        )

        // Live computed counterpart preview for revolving accounts (computed via Kiro's BalanceMath).
        state.revolvingPreview?.let { preview ->
            val previewText = if (fields.openingIsAvailableCredit) {
                val outstanding = preview.outstandingMinor
                if (outstanding != null) {
                    if (outstanding < 0L) {
                        stringResource(R.string.account_in_credit_short, f.amount(outstanding, SignStyle.NONE))
                    } else {
                        stringResource(R.string.account_outstanding_short, f.amount(outstanding, SignStyle.NONE))
                    }
                } else {
                    null
                }
            } else {
                preview.availableCreditMinor?.let { available ->
                    stringResource(R.string.account_available_short, f.amount(available, SignStyle.BALANCE))
                }
            }
            if (previewText != null) {
                Text(
                    text = previewText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("account_revolving_preview"),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatementDateDialog(
    initial: LocalDate,
    onDismiss: () -> Unit,
    onPicked: (LocalDate) -> Unit,
) {
    // Material DatePicker works in UTC milliseconds at midnight (safe on minSdk 26).
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = pickerState.selectedDateMillis
                    if (millis != null) {
                        onPicked(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                    } else {
                        onDismiss()
                    }
                },
                modifier = Modifier.testTag("statement_date_ok"),
            ) { Text(stringResource(R.string.form_date_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.form_cancel)) }
        },
    ) {
        DatePicker(state = pickerState)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AliasAppsSheet(
    apps: List<InstalledApp>,
    loading: Boolean,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(apps, query, selected) {
        apps.filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }
            .sortedWith(compareByDescending<InstalledApp> { it.packageName in selected }.thenBy { it.label.lowercase() })
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.account_form_apps_sheet_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.account_form_apps_done))
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.apps_search)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("alias_apps_search"),
            )
            when {
                loading -> Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }
                filtered.isEmpty() -> Text(
                    text = stringResource(R.string.apps_no_match, query),
                    modifier = Modifier.padding(16.dp),
                )
                else -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(filtered, key = { it.packageName }) { app ->
                        val checked = app.packageName in selected
                        ListItem(
                            leadingContent = { AliasAppIcon(app) },
                            trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
                            modifier = Modifier
                                .clickable { onToggle(app.packageName) }
                                .testTag("alias_sheet_app_${app.packageName}"),
                        ) { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AliasAppIcon(app: InstalledApp) {
    val bitmap = remember(app.packageName) {
        app.icon?.let { runCatching { it.toBitmap(96, 96).asImageBitmap() }.getOrNull() }
    }
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = Modifier.size(40.dp))
    } else {
        Spacer(Modifier.size(40.dp))
    }
}
