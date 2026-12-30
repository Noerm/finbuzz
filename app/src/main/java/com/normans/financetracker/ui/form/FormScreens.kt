package com.normans.financetracker.ui.form

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.normans.financetracker.R
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.ui.components.LocalFormatting
import java.time.LocalDate

private fun FormUiState.hasInput(): Boolean =
    fields.amountText.isNotEmpty() || fields.title.isNotBlank() || fields.note.isNotBlank() ||
        fields.categoryId != null || fields.accountId != null

@Composable
private fun rememberCallbacks(vm: TransactionFormViewModel, onCancel: () -> Unit): FormCallbacks {
    val currency = LocalFormatting.current.currency
    return FormCallbacks(
        onType = vm::setType,
        onAmount = { vm.setAmount(it, currency) },
        onTitle = vm::setTitle,
        onDate = vm::setDate,
        onTime = vm::setTime,
        onCategory = vm::setCategory,
        onNote = vm::setNote,
        onSave = { vm.save(currency) },
        onCancel = onCancel,
        onAmountChip = { vm.pickAmount(it, currency) },
        onAccount = vm::setAccount,
    )
}

/** The Add tab: optional import card on top, then the form (UI.md §5). */
@Composable
fun AddScreen(
    vm: TransactionFormViewModel,
    prefillDate: LocalDate?,
    onPrefillConsumed: () -> Unit,
    onSaved: (TransactionEntity) -> Unit,
    onSaveFailed: (storageFull: Boolean) -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
    importCard: (@Composable () -> Unit)? = null,
    onSavedBalanceUnchanged: ((TransactionEntity) -> Unit)? = null,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val categories by vm.categoryChoices.collectAsStateWithLifecycle()
    val accounts by vm.accountChoices.collectAsStateWithLifecycle()
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(prefillDate) {
        if (prefillDate != null) {
            vm.prefillDate(prefillDate)
            onPrefillConsumed()
        }
    }
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is FormEvent.Saved -> if (event.balanceUnchanged && onSavedBalanceUnchanged != null) {
                    onSavedBalanceUnchanged(event.transaction)
                } else {
                    onSaved(event.transaction)
                }
                is FormEvent.SaveFailed -> onSaveFailed(event.storageFull)
                is FormEvent.Updated, FormEvent.ReadOnly -> Unit
            }
        }
    }

    val leave = { if (state.hasInput()) confirmDiscard = true else { vm.reset(); onLeave() } }
    BackHandler(enabled = state.hasInput()) { confirmDiscard = true }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
    ) {
        Text(
            stringResource(R.string.form_add_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier
                .padding(bottom = 12.dp)
                .semantics { heading() },
        )
        importCard?.invoke()
        TransactionForm(state, categories, rememberCallbacks(vm, leave), accounts = accounts)
    }

    if (confirmDiscard) {
        DiscardDraftDialog(
            onDiscard = {
                confirmDiscard = false
                vm.reset()
                onLeave()
            },
            onKeepEditing = { confirmDiscard = false },
        )
    }
}

/** Edit: same form, prefilled, titled "Edit transaction" (UI.md §4). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(
    vm: TransactionFormViewModel,
    onDone: () -> Unit,
    onSaveFailed: (storageFull: Boolean) -> Unit,
    onBack: () -> Unit,
    onDoneBalanceUnchanged: (() -> Unit)? = null,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val categories by vm.categoryChoices.collectAsStateWithLifecycle()
    val accounts by vm.accountChoices.collectAsStateWithLifecycle()
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is FormEvent.Updated -> if (event.balanceUnchanged && onDoneBalanceUnchanged != null) {
                    onDoneBalanceUnchanged()
                } else {
                    onDone()
                }
                is FormEvent.SaveFailed -> onSaveFailed(event.storageFull)
                FormEvent.ReadOnly -> onBack()
                is FormEvent.Saved -> Unit
            }
        }
    }
    val leave = { if (state.fields.touched) confirmDiscard = true else onBack() }
    BackHandler(enabled = state.fields.touched) { confirmDiscard = true }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.form_edit_title)) },
                navigationIcon = {
                    IconButton(onClick = leave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        if (state.loaded && !state.readOnly) {
            TransactionForm(
                state = state,
                categories = categories,
                callbacks = rememberCallbacks(vm, leave),
                modifier = Modifier
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(16.dp),
                accounts = accounts,
            )
        }
    }

    if (confirmDiscard) {
        DiscardDraftDialog(
            onDiscard = {
                confirmDiscard = false
                onBack()
            },
            onKeepEditing = { confirmDiscard = false },
        )
    }
}

/** Needs review → Save…: the same form, prefilled from the notification (UI.md §7). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveFromNotificationScreen(
    vm: TransactionFormViewModel,
    onSaved: (TransactionEntity) -> Unit,
    onSaveFailed: (storageFull: Boolean) -> Unit,
    onBack: () -> Unit,
    onSavedBalanceUnchanged: ((TransactionEntity) -> Unit)? = null,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val categories by vm.categoryChoices.collectAsStateWithLifecycle()
    val accounts by vm.accountChoices.collectAsStateWithLifecycle()
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is FormEvent.Saved -> if (event.balanceUnchanged && onSavedBalanceUnchanged != null) {
                    onSavedBalanceUnchanged(event.transaction)
                } else {
                    onSaved(event.transaction)
                }
                is FormEvent.SaveFailed -> onSaveFailed(event.storageFull)
                is FormEvent.Updated, FormEvent.ReadOnly -> Unit
            }
        }
    }
    val leave = { if (state.fields.touched) confirmDiscard = true else onBack() }
    BackHandler(enabled = state.fields.touched) { confirmDiscard = true }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.review_save_title)) },
                navigationIcon = {
                    IconButton(onClick = leave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        if (state.loaded) {
            TransactionForm(
                state = state,
                categories = categories,
                callbacks = rememberCallbacks(vm, leave),
                modifier = Modifier
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(16.dp),
                accounts = accounts,
            )
        }
    }

    if (confirmDiscard) {
        DiscardDraftDialog(
            onDiscard = {
                confirmDiscard = false
                onBack()
            },
            onKeepEditing = { confirmDiscard = false },
        )
    }
}
