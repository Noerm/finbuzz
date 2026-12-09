package com.normans.financetracker.ui

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.normans.financetracker.AppContainer
import com.normans.financetracker.data.AppSettings
import com.normans.financetracker.data.ImportResult
import com.normans.financetracker.data.db.DatabaseHealth
import com.normans.financetracker.data.db.DbHealth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

enum class StartupState { LOADING, READY, CORRUPT }

/** A snackbar message, resolved to text in the UI. */
data class UserMessage(@param:StringRes val text: Int)

/**
 * Activity-scoped state shared by the tabs: startup, the selected month (the current month whenever
 * the activity is created, so every launch opens on today's month), the row to highlight after a
 * save, the Add prefill date, and snackbar messages.
 */
class MainViewModel(private val container: AppContainer) : ViewModel() {
    private val _startup = MutableStateFlow(StartupState.LOADING)
    val startup: StateFlow<StartupState> = _startup.asStateFlow()

    val settings: StateFlow<AppSettings?> = _startup
        .flatMapLatest { if (it == StartupState.READY) container.settings.settings() else flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _selectedMonth = MutableStateFlow(container.time.currentMonth())
    val selectedMonth: StateFlow<YearMonth> = _selectedMonth.asStateFlow()

    private val _highlightId = MutableStateFlow<String?>(null)
    val highlightId: StateFlow<String?> = _highlightId.asStateFlow()

    private val _addPrefill = MutableStateFlow<LocalDate?>(null)
    val addPrefill: StateFlow<LocalDate?> = _addPrefill.asStateFlow()

    private val _importResult = MutableStateFlow<ImportResult?>(null)
    val importResult: StateFlow<ImportResult?> = _importResult.asStateFlow()

    private val _pickerRequested = MutableStateFlow(false)
    val pickerRequested: StateFlow<Boolean> = _pickerRequested.asStateFlow()

    private val _messages = Channel<UserMessage>(Channel.BUFFERED)
    val messages: Flow<UserMessage> = _messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            val health = withContext(Dispatchers.IO) { DatabaseHealth.check(container.db) }
            if (health == DbHealth.CORRUPT) {
                _startup.value = StartupState.CORRUPT
            } else {
                withContext(Dispatchers.IO) { container.settings.settings().first() }
                _startup.value = StartupState.READY
            }
        }
    }

    val currentMonth: YearMonth get() = container.time.currentMonth()

    fun selectMonth(month: YearMonth) {
        _selectedMonth.value = month
    }

    fun previousMonth() = selectMonth(_selectedMonth.value.minusMonths(1))
    fun nextMonth() = selectMonth(_selectedMonth.value.plusMonths(1))
    fun goToToday() = selectMonth(container.time.currentMonth())

    /** After Add → Save: Home shows the row's month and highlights the row (UI.md §5). */
    fun showSaved(month: YearMonth, transactionId: String) {
        _selectedMonth.value = month
        _highlightId.value = transactionId
    }

    fun consumeHighlight() {
        _highlightId.value = null
    }

    /** The Home empty-state button opens Add with a date inside the selected month (UI.md §3). */
    fun requestAddInSelectedMonth() {
        val month = _selectedMonth.value
        val today = container.time.today()
        _addPrefill.value = if (YearMonth.from(today) == month) today else month.atDay(1)
    }

    fun consumeAddPrefill() {
        _addPrefill.value = null
    }

    /** After an import: Home opens on the latest month that received rows (UI.md §5.4). */
    fun showImportResult(result: ImportResult) {
        result.latestMonth?.let { _selectedMonth.value = it }
        _importResult.value = result
    }

    fun consumeImportResult() {
        _importResult.value = null
    }

    /** "Choose another file" returns to Add and reopens the picker. */
    fun requestPicker() {
        _pickerRequested.value = true
    }

    fun consumePickerRequest() {
        _pickerRequested.value = false
    }

    fun post(message: UserMessage) {
        _messages.trySend(message)
    }
}
