package com.normans.financetracker.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.R
import com.normans.financetracker.data.LedgerRepository
import com.normans.financetracker.data.WriteResult
import com.normans.financetracker.data.db.TransactionDetailRow
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.components.CategoryIcons
import com.normans.financetracker.ui.components.ConfirmDialog
import com.normans.financetracker.ui.components.LocalFormatting
import com.normans.financetracker.ui.components.MoneyText
import com.normans.financetracker.ui.components.NeutralMoneyText
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.YearMonth

data class DetailUiState(val loading: Boolean = true, val row: TransactionDetailRow? = null)

sealed interface DetailEvent {
    data class Deleted(val month: YearMonth) : DetailEvent
    data object DeleteFailed : DetailEvent
}

class DetailViewModel(private val id: String, private val ledger: LedgerRepository) : ViewModel() {
    val state: StateFlow<DetailUiState> = ledger.detail(id)
        .map { DetailUiState(loading = false, row = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUiState())

    private val _events = Channel<DetailEvent>(Channel.BUFFERED)
    val events: Flow<DetailEvent> = _events.receiveAsFlow()

    fun delete() {
        val month = state.value.row?.tx?.localDate?.let(YearMonth::from) ?: return
        viewModelScope.launch {
            val result = ledger.delete(id)
            _events.send(if (result == WriteResult.Success) DetailEvent.Deleted(month) else DetailEvent.DeleteFailed)
        }
    }
}

/** Transaction detail with its origin, edit, and delete (UI.md §4, PRD §16). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    vm: DetailViewModel,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onDeleted: (YearMonth) -> Unit,
    onDeleteFailed: () -> Unit,
    onBackToHome: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val row = state.row

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is DetailEvent.Deleted -> onDeleted(event.month)
                DetailEvent.DeleteFailed -> onDeleteFailed()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.detail_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (row != null) {
                        if (!row.tx.isAdjustment) {
                            IconButton(onClick = { onEdit(row.tx.id) }) {
                                Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.detail_edit))
                            }
                        }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.detail_delete))
                        }
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.loading -> Unit
            row == null -> NotFound(onBackToHome, Modifier.padding(padding))
            else -> DetailContent(row, onEdit, Modifier.padding(padding))
        }
    }

    if (confirmDelete && row != null) {
        val f = LocalFormatting.current
        val isAdjustment = row.tx.isAdjustment
        ConfirmDialog(
            title = stringResource(
                if (isAdjustment) R.string.detail_delete_adjustment_title else R.string.detail_delete_title,
            ),
            body = if (isAdjustment) {
                stringResource(R.string.detail_delete_adjustment_body)
            } else {
                stringResource(R.string.detail_delete_body, f.dates.monthName(YearMonth.from(row.tx.localDate)))
            },
            confirmLabel = stringResource(R.string.detail_delete_confirm),
            dismissLabel = stringResource(R.string.detail_delete_cancel),
            onConfirm = {
                confirmDelete = false
                vm.delete()
            },
            onDismiss = { confirmDelete = false },
            destructive = true,
        )
    }
}

@Composable
private fun DetailContent(row: TransactionDetailRow, onEdit: (String) -> Unit, modifier: Modifier) {
    val f = LocalFormatting.current
    val tx = row.tx
    val isAdjustment = tx.isAdjustment
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (isAdjustment) {
                NeutralMoneyText(
                    tx.amountMinor,
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.testTag("detail_amount"),
                )
                AssistChip(
                    onClick = {},
                    label = { Text(stringResource(R.string.row_balance_adjustment)) },
                    modifier = Modifier.testTag("detail_type_badge"),
                )
            } else {
                MoneyText(tx.amountMinor, tx.type, style = MaterialTheme.typography.headlineLarge)
                AssistChip(
                    onClick = {},
                    label = { Text(stringResource(if (tx.type == TxType.INCOME) R.string.form_type_income else R.string.form_type_expense)) },
                )
            }
        }
        if (isAdjustment) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("detail_adjustment_notice"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Text(
                    text = stringResource(R.string.detail_adjustment_notice),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        Field(
            stringResource(R.string.detail_field_title),
            if (isAdjustment) stringResource(R.string.row_balance_adjustment) else tx.title,
        )
        val dateOnly = !isAdjustment && tx.source == TxSource.IMPORT && f.dates.localTime(tx.occurredAt) == LocalTime.MIDNIGHT
        val displayInstant = if (isAdjustment) tx.occurredAt.plusMillis(1) else tx.occurredAt
        Field(
            stringResource(R.string.detail_field_date),
            if (dateOnly) f.dates.fullDate(tx.localDate) else f.dates.dateTime(displayInstant),
        )
        if (!isAdjustment) {
            if (row.categoryName != null) {
                Field(stringResource(R.string.detail_field_category), row.categoryName)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.detail_field_category), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(96.dp))
                    Text(stringResource(R.string.detail_no_category), style = MaterialTheme.typography.bodyLarge)
                    TextButton(onClick = { onEdit(tx.id) }) { Text(stringResource(R.string.detail_set_category)) }
                }
            }
        }
        tx.note?.takeIf { it.isNotBlank() }?.let { Field(stringResource(R.string.detail_field_note), it) }
        HorizontalDivider()
        Text(stringResource(R.string.detail_field_source), style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (isAdjustment) Icons.Outlined.Tune else CategoryIcons.forSource(tx.source),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(sourceText(row), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun sourceText(row: TransactionDetailRow): String {
    val f = LocalFormatting.current
    val tx = row.tx
    if (tx.isAdjustment) return stringResource(R.string.detail_source_adjustment)
    return when (tx.source) {
        TxSource.MANUAL -> stringResource(R.string.detail_source_typed)
        TxSource.IMPORT -> stringResource(
            R.string.detail_source_imported,
            row.batchFileName.orEmpty(),
            row.batchImportedAt?.let { f.dates.dayMonthYear(it) }.orEmpty(),
        )
        TxSource.NOTIFICATION -> stringResource(
            R.string.detail_source_captured,
            tx.sourceApp.orEmpty(),
            f.dates.shortDateTime(tx.occurredAt),
        )
    }
}

@Composable
private fun Field(label: String, value: String) {
    if (LocalDensity.current.fontScale >= 1.5f) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
    } else {
        Row {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(96.dp))
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun NotFound(onBackToHome: () -> Unit, modifier: Modifier) {
    Column(
        modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.detail_not_found), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.size(12.dp))
        Button(onClick = onBackToHome) { Text(stringResource(R.string.detail_back_home)) }
    }
}
