package com.normans.financetracker.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.normans.financetracker.R
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.components.MonthSwitcher
import com.normans.financetracker.ui.components.SummaryHeader
import com.normans.financetracker.ui.components.TransactionRow
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    highlightId: String?,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onToday: () -> Unit,
    onFilter: (TxType?) -> Unit,
    onRetry: () -> Unit,
    onAddInMonth: () -> Unit,
    onOpenTransaction: (String) -> Unit,
    onHighlightShown: () -> Unit,
    modifier: Modifier = Modifier,
    banner: (@Composable () -> Unit)? = null,
) {
    val listState = rememberLazyListState()
    // Header items before the rows: greeting, switcher, summary, optional banner, then the sticky filter.
    val headerCount = 3 + (if (banner != null) 1 else 0) + 1

    if (highlightId != null) {
        val index = state.rows.indexOfFirst { it.tx.id == highlightId }
        LaunchedEffect(highlightId, index) {
            if (index >= 0) {
                listState.animateScrollToItem(headerCount + index)
                delay(1_500)
                onHighlightShown()
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .testTag("home_list"),
    ) {
        item(key = "greeting") {
            Text(
                text = state.greetingName ?: stringResource(R.string.home_greeting_default),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                    .semantics { heading() },
            )
        }
        item(key = "month") {
            MonthSwitcher(
                month = state.month,
                isCurrentMonth = state.isCurrentMonth,
                onPrevious = onPreviousMonth,
                onNext = onNextMonth,
                onToday = onToday,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        item(key = "summary") {
            if (state.error) {
                ErrorCard(onRetry, Modifier.padding(horizontal = 16.dp))
            } else {
                SummaryHeader(
                    balanceMinor = state.balanceMinor,
                    incomeMinor = state.totals?.incomeMinor,
                    expenseMinor = state.totals?.expenseMinor,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .testTag("summary"),
                )
            }
        }
        if (banner != null) item(key = "banner") { banner() }
        stickyHeader(key = "filter") {
            Surface(color = MaterialTheme.colorScheme.surface) {
                FilterBar(
                    selected = state.filter,
                    onSelect = onFilter,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        when {
            state.error || state.loading -> Unit
            state.monthEmpty -> item(key = "empty_month") {
                EmptyState(
                    message = stringResource(R.string.home_empty_month),
                    action = stringResource(R.string.home_empty_add),
                    onAction = onAddInMonth,
                    primary = true,
                )
            }
            state.filterEmpty -> item(key = "empty_filter") {
                EmptyState(
                    message = stringResource(
                        if (state.filter == TxType.INCOME) R.string.home_empty_income else R.string.home_empty_expenses,
                    ),
                    action = stringResource(R.string.home_show_all),
                    onAction = { onFilter(null) },
                    primary = false,
                )
            }
            else -> items(state.rows, key = { it.tx.id }) { row ->
                val target = if (row.tx.id == highlightId) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                val background by animateColorAsState(target, label = "highlight")
                TransactionRow(
                    row = row,
                    onClick = { onOpenTransaction(row.tx.id) },
                    containerColor = background,
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun FilterBar(selected: TxType?, onSelect: (TxType?) -> Unit, modifier: Modifier = Modifier) {
    val options = listOf(
        null to R.string.home_filter_all,
        TxType.INCOME to R.string.home_filter_income,
        TxType.EXPENSE to R.string.home_filter_expenses,
    )
    SingleChoiceSegmentedButtonRow(modifier) {
        options.forEachIndexed { index, (type, label) ->
            SegmentedButton(
                selected = selected == type,
                onClick = { onSelect(type) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(stringResource(label)) }
        }
    }
}

@Composable
private fun EmptyState(message: String, action: String, onAction: () -> Unit, primary: Boolean) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(message, style = MaterialTheme.typography.bodyLarge)
        if (primary) Button(onClick = onAction) { Text(action) } else TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun ErrorCard(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.home_load_error), color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = onRetry) { Text(stringResource(R.string.home_try_again)) }
        }
    }
}
