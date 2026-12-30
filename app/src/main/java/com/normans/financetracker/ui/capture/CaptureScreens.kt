package com.normans.financetracker.ui.capture

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.normans.financetracker.R
import com.normans.financetracker.data.db.ReviewItemEntity
import com.normans.financetracker.domain.ReviewReason
import com.normans.financetracker.ui.UserMessage
import com.normans.financetracker.ui.components.LocalFormatting
import com.normans.financetracker.ui.settings.SectionHeader
import kotlinx.coroutines.launch
import java.time.Duration
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement.spacedBy

/** The Payment capture section of Settings (UI.md §6). Android only; the iOS build omits it. */
@Composable
fun CaptureSection(
    vm: CaptureSettingsViewModel,
    onOpenApps: () -> Unit,
    onOpenReview: () -> Unit,
    onFailure: (UserMessage) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val s = state ?: return
    val context = LocalContext.current

    LifecycleResumeEffect(vm) {
        vm.refreshAccess()
        onPauseOrDispose { }
    }
    LaunchedEffect(vm) { vm.failures.collect(onFailure) }

    var explainingAccess by rememberSaveable { mutableStateOf(false) }
    val openAccessSettings = {
        try {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            onFailure(UserMessage(R.string.capture_settings_unavailable))
        }
    }

    if (explainingAccess) {
        AccessNotice(
            onContinue = {
                explainingAccess = false
                openAccessSettings()
            },
            onDismiss = { explainingAccess = false },
        )
    }

    Column {
        SectionHeader(stringResource(R.string.settings_section_capture))
        if (s.accessRevoked) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .testTag("capture_revoked_banner"),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        stringResource(R.string.capture_revoked),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    TextButton(onClick = { explainingAccess = true }, modifier = Modifier.testTag("capture_turn_on_again")) {
                        Text(stringResource(R.string.capture_turn_on_again))
                    }
                }
            }
        }
        Text(stringResource(R.string.capture_explainer), style = MaterialTheme.typography.bodyMedium)

        ListItem(
            trailingContent = {
                if (s.accessGranted) {
                    Text("● " + stringResource(R.string.capture_access_on), modifier = Modifier.testTag("capture_access_state"))
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.capture_access_off), modifier = Modifier.testTag("capture_access_state"))
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { explainingAccess = true }, modifier = Modifier.testTag("capture_allow_access")) {
                            Text(stringResource(R.string.capture_allow_access))
                        }
                    }
                }
            },
        ) { Text(stringResource(R.string.capture_access)) }

        val helper = when {
            !s.accessGranted -> R.string.capture_helper_need_access
            !s.enabled -> R.string.capture_helper_off
            s.selectedApps == 0 -> R.string.capture_helper_no_apps
            else -> null
        }
        ListItem(
            supportingContent = helper?.let { { Text(stringResource(it)) } },
            trailingContent = {
                Switch(
                    checked = s.switchOn,
                    onCheckedChange = vm::setEnabled,
                    enabled = s.accessGranted,
                    modifier = Modifier.testTag("capture_switch"),
                )
            },
        ) { Text(stringResource(R.string.capture_switch)) }

        ListItem(
            supportingContent = {
                Text(
                    if (s.selectedApps == 0) {
                        stringResource(R.string.capture_apps_none)
                    } else {
                        pluralStringResource(R.plurals.capture_apps_selected, s.selectedApps, s.selectedApps)
                    },
                )
            },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
            modifier = Modifier
                .clickable(onClick = onOpenApps)
                .testTag("capture_apps_row"),
        ) { Text(stringResource(R.string.capture_apps)) }

        ListItem(
            supportingContent = { Text(pluralStringResource(R.plurals.capture_review_count, s.reviewCount, s.reviewCount)) },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
            modifier = Modifier
                .clickable(onClick = onOpenReview)
                .testTag("capture_review_row"),
        ) { Text(stringResource(R.string.capture_review)) }
    }
}

/** Shown before Android's own warning, which says the app can read every notification. */
@Composable
private fun AccessNotice(onContinue: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.capture_notice_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = spacedBy(12.dp)) {
                Text(stringResource(R.string.capture_notice_android))
                Text(stringResource(R.string.capture_notice_reads))
            }
        },
        confirmButton = { TextButton(onClick = onContinue) { Text(stringResource(R.string.capture_notice_continue)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.capture_notice_dismiss)) } },
        modifier = Modifier.testTag("capture_access_notice"),
    )
}

/** Settings › Payment apps (UI.md §6.2): installed launchable apps with a checkbox each. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentAppsScreen(vm: PaymentAppsViewModel, onBack: () -> Unit, onFailure: (UserMessage) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(vm) { vm.failures.collect(onFailure) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.apps_title)) },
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
                placeholder = { Text(stringResource(R.string.apps_search)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("apps_search"),
            )
            when {
                state.loading -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.testTag("apps_loading"))
                }
                state.apps.isEmpty() -> Text(
                    stringResource(R.string.apps_no_match, state.query),
                    modifier = Modifier
                        .padding(16.dp)
                        .testTag("apps_no_match"),
                )
                else -> LazyColumn(Modifier.weight(1f)) {
                    items(state.apps, key = { it.packageName }) { app ->
                        val checked = app.packageName in state.selected
                        ListItem(
                            leadingContent = { AppIcon(app) },
                            trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
                            modifier = Modifier
                                .clickable { vm.setSelected(app.packageName, !checked) }
                                .testTag("app_${app.packageName}"),
                        ) { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
            if (state.selected.isEmpty() && !state.loading) {
                Text(
                    stringResource(R.string.apps_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .padding(16.dp)
                        .testTag("apps_hint"),
                )
            }
        }
    }
}

@Composable
private fun AppIcon(app: InstalledApp) {
    val bitmap = remember(app.packageName) { app.icon?.let { runCatching { it.toBitmap(96, 96).asImageBitmap() }.getOrNull() } }
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = Modifier.size(40.dp))
    } else {
        Spacer(Modifier.size(40.dp))
    }
}

/** Home banner "3 notifications need review ›", shown only when the count is above 0 (UI.md §3). */
@Composable
fun ReviewBanner(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("review_banner"),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Text(
                pluralStringResource(R.plurals.home_review_banner, count, count),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

/** Needs review (UI.md §7). Raw notification text appears on this screen only. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NeedsReviewScreen(vm: ReviewViewModel, onBack: () -> Unit, onSave: (String) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current

    val dismiss = { id: String ->
        vm.dismiss(id)
        scope.launch {
            val result = snackbar.showSnackbar(
                message = resources.getString(R.string.review_dismissed),
                actionLabel = resources.getString(R.string.review_undo),
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) vm.undo(id) else vm.confirmDismiss(id)
        }
        Unit
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.review_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.error -> Column(Modifier.padding(16.dp).testTag("review_error")) {
                    Text(stringResource(R.string.review_load_error))
                    TextButton(onClick = vm::retry) { Text(stringResource(R.string.review_try_again)) }
                }
                state.items.isEmpty() -> Text(
                    stringResource(R.string.review_empty),
                    modifier = Modifier
                        .padding(16.dp)
                        .testTag("review_empty"),
                )
                else -> LazyColumn(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.testTag("review_list"),
                ) {
                    item(key = "intro") {
                        Text(stringResource(R.string.review_intro), style = MaterialTheme.typography.bodyMedium)
                    }
                    items(state.items, key = { it.id }) { item ->
                        ReviewCard(item, state.now, onDismiss = { dismiss(item.id) }, onSave = { onSave(item.id) })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewCard(item: ReviewItemEntity, now: java.time.Instant, onDismiss: () -> Unit, onSave: () -> Unit) {
    val f = LocalFormatting.current
    val days = Duration.between(now, item.createdAt.plus(com.normans.financetracker.data.ReviewRepository.RETENTION)).toDays().toInt()
    Card(Modifier.fillMaxWidth().testTag("review_card")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.review_card_header, item.sourceApp, f.dates.shortDateTime(item.postedAt)),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() },
            )
            FlowRow {
                AssistChip(
                    onClick = {},
                    label = {
                        Text(
                            when (item.reason) {
                                ReviewReason.NO_AMOUNT -> stringResource(R.string.review_reason_no_amount)
                                ReviewReason.MULTIPLE_AMOUNTS -> stringResource(R.string.review_reason_multiple, item.amounts.size)
                                ReviewReason.DIRECTION_UNCLEAR -> stringResource(R.string.review_reason_direction)
                                ReviewReason.OTHER_CURRENCY -> stringResource(R.string.review_reason_currency)
                            },
                        )
                    },
                )
            }
            Text("“${item.rawText}”", style = MaterialTheme.typography.bodyMedium)
            Text(
                if (days <= 0) stringResource(R.string.review_removed_today) else pluralStringResource(R.plurals.review_removed_in, days, days),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = spacedBy(8.dp, Alignment.End)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.testTag("review_dismiss")) {
                    Text(stringResource(R.string.review_dismiss))
                }
                Button(onClick = onSave, modifier = Modifier.testTag("review_save")) { Text(stringResource(R.string.review_save)) }
            }
        }
    }
}
