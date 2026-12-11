package com.normans.financetracker.ui.capture

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.R
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.data.ReviewRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.WriteResult
import com.normans.financetracker.data.db.ReviewItemEntity
import com.normans.financetracker.notification.NotificationAccess
import com.normans.financetracker.ui.UserMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

/** What the Payment capture section of Settings shows (UI.md §6 states table). */
data class CaptureUiState(
    val accessGranted: Boolean,
    val enabled: Boolean,
    val selectedApps: Int,
    val reviewCount: Int,
) {
    /** Capture was on when the person revoked access in system settings. */
    val accessRevoked: Boolean get() = enabled && !accessGranted

    /** The switch reads off whenever the system will not deliver notifications. */
    val switchOn: Boolean get() = enabled && accessGranted
}

class CaptureSettingsViewModel(
    private val settings: SettingsRepository,
    reviews: ReviewRepository,
    private val access: NotificationAccess,
) : ViewModel() {
    private val accessGranted = MutableStateFlow(access.isGranted())

    val state: StateFlow<CaptureUiState?> = combine(settings.settings(), reviews.count(), accessGranted) { s, count, granted ->
        CaptureUiState(granted, s.captureEnabled, s.captureAppIds.size, count)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _failures = Channel<UserMessage>(Channel.BUFFERED)
    val failures: Flow<UserMessage> = _failures.receiveAsFlow()

    /** The person may have changed access in system settings while the app was in the background. */
    fun refreshAccess() {
        accessGranted.value = access.isGranted()
    }

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (settings.setCaptureEnabled(enabled) != WriteResult.Success) _failures.send(UserMessage(R.string.msg_setting_failed))
        }
    }
}

/** One launchable app for the Payment apps screen. */
data class InstalledApp(val packageName: String, val label: String, val icon: Drawable?)

fun interface InstalledApps {
    suspend fun load(): List<InstalledApp>
}

/** Lists apps with a launcher entry; needs only the `<queries>` element, not QUERY_ALL_PACKAGES. */
class LauncherApps(private val context: Context) : InstalledApps {
    override suspend fun load(): List<InstalledApp> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(launcher, 0)
            .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(pm).toString(), runCatching { it.loadIcon(pm) }.getOrNull()) }
            .distinctBy { it.packageName }
    }
}

data class PaymentAppsState(
    val loading: Boolean = true,
    val query: String = "",
    val apps: List<InstalledApp> = emptyList(),
    val selected: Set<String> = emptySet(),
    val failed: Boolean = false,
)

class PaymentAppsViewModel(
    private val settings: SettingsRepository,
    private val installed: InstalledApps,
) : ViewModel() {
    private val loaded = MutableStateFlow<List<InstalledApp>?>(null)
    private val query = MutableStateFlow("")
    private val failed = MutableStateFlow(false)

    val state: StateFlow<PaymentAppsState> = combine(loaded, query, settings.settings(), failed) { apps, q, s, error ->
        val selected = s.captureAppIds.toSet()
        val shown = apps.orEmpty()
            .filter { q.isBlank() || it.label.contains(q.trim(), ignoreCase = true) }
            .sortedWith(compareByDescending<InstalledApp> { it.packageName in selected }.thenBy { it.label.lowercase() })
        PaymentAppsState(loading = apps == null && !error, query = q, apps = shown, selected = selected, failed = error)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PaymentAppsState())

    private val _failures = Channel<UserMessage>(Channel.BUFFERED)
    val failures: Flow<UserMessage> = _failures.receiveAsFlow()

    init {
        viewModelScope.launch {
            try {
                loaded.value = installed.load()
            } catch (e: RuntimeException) {
                failed.value = true
            }
        }
    }

    fun setQuery(text: String) {
        query.value = text
    }

    fun setSelected(packageName: String, selected: Boolean) {
        viewModelScope.launch {
            val current = state.value.selected
            val next = if (selected) current + packageName else current - packageName
            if (settings.setCaptureApps(next.toList()) != WriteResult.Success) _failures.send(UserMessage(R.string.msg_setting_failed))
        }
    }
}

data class ReviewUiState(
    val loading: Boolean = true,
    val error: Boolean = false,
    val items: List<ReviewItemEntity> = emptyList(),
    val now: Instant = Instant.EPOCH,
)

/**
 * Needs review (UI.md §7). Dismiss hides the card at once; the item and its raw text are deleted only
 * when the Undo snackbar ends, or when the screen goes away with a dismissal still pending.
 */
class ReviewViewModel(private val reviews: ReviewRepository, private val time: TimeSource) : ViewModel() {
    private sealed interface Load {
        data object Failed : Load
        data class Items(val items: List<ReviewItemEntity>) : Load
    }

    private val reload = MutableStateFlow(0)
    private val hidden = MutableStateFlow<Set<String>>(emptySet())

    private val source: Flow<Load> = reload.flatMapLatest {
        reviews.items().map<List<ReviewItemEntity>, Load> { Load.Items(it) }.catch { emit(Load.Failed) }
    }

    val state: StateFlow<ReviewUiState> = combine(source, hidden) { load, gone ->
        when (load) {
            Load.Failed -> ReviewUiState(loading = false, error = true)
            is Load.Items -> ReviewUiState(loading = false, items = load.items.filter { it.id !in gone }, now = time.now())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReviewUiState())

    init {
        // No scheduler in this app (design.md, "Not used"): opening the screen is one purge trigger.
        viewModelScope.launch { reviews.purgeExpired() }
    }

    fun retry() {
        reload.value++
    }

    fun dismiss(id: String) {
        hidden.value = hidden.value + id
    }

    fun undo(id: String) {
        hidden.value = hidden.value - id
    }

    /** The snackbar ended without Undo: delete the item and its raw text for good. */
    fun confirmDismiss(id: String) {
        viewModelScope.launch {
            reviews.delete(id)
            hidden.value = hidden.value - id
        }
    }

    override fun onCleared() {
        val pending = hidden.value
        if (pending.isNotEmpty()) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { pending.forEach { reviews.delete(it) } }
        }
    }
}
