package com.normans.financetracker.data

import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.core.money.CurrencyInfo
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.data.db.SettingsEntity
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.WeekStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map

/** Settings as the UI uses them (PRD §8.4). */
data class AppSettings(
    val displayName: String?,
    val theme: ThemeSetting,
    val currency: CurrencyInfo,
    val symbolAfter: Boolean,
    val weekStart: WeekStart,
    val captureEnabled: Boolean,
    val captureAppIds: List<String>,
) {
    /** Trimmed display name, or null when blank (Home then shows "Your money"). */
    val greetingName: String? get() = displayName?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        fun from(entity: SettingsEntity) = AppSettings(
            displayName = entity.displayName,
            theme = entity.theme,
            currency = CurrencyCatalog.get(entity.currencyCode),
            symbolAfter = entity.symbolAfter,
            weekStart = entity.weekStart,
            captureEnabled = entity.captureEnabled,
            captureAppIds = entity.captureAppIds.split(',').filter { it.isNotBlank() },
        )
    }
}

class SettingsRepository(db: AppDatabase) {
    private val dao = db.settings()

    fun settings(): Flow<AppSettings> = dao.settings().filterNotNull().map(AppSettings::from)

    suspend fun current(): AppSettings? = dao.current()?.let(AppSettings::from)

    suspend fun setDisplayName(name: String): WriteResult = runWrite("settings_name") {
        dao.setDisplayName(name.ifEmpty { null })
    }

    suspend fun setTheme(theme: ThemeSetting): WriteResult = runWrite("settings_theme") { dao.setTheme(theme) }

    suspend fun setWeekStart(weekStart: WeekStart): WriteResult =
        runWrite("settings_week") { dao.setWeekStart(weekStart) }

    suspend fun setSymbolAfter(symbolAfter: Boolean): WriteResult =
        runWrite("settings_symbol") { dao.setSymbolAfter(symbolAfter) }

    suspend fun setCaptureEnabled(enabled: Boolean): WriteResult =
        runWrite("settings_capture") { dao.setCaptureEnabled(enabled) }

    /** Package names never contain a comma, so the comma-separated column is safe (PRD §9). */
    suspend fun setCaptureApps(packages: List<String>): WriteResult =
        runWrite("settings_capture_apps") { dao.setCaptureAppIds(packages.distinct().joinToString(",")) }

    /** Changes only the currency code and symbol position; stored amounts never change (PRD §8.4). */
    suspend fun setCurrency(currency: CurrencyInfo): WriteResult = runWrite("settings_currency") {
        dao.setCurrency(currency.code, currency.symbolAfterByDefault)
    }
}
