package com.normans.financetracker.data.db

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.domain.WeekStart
import java.time.DayOfWeek
import java.time.temporal.WeekFields
import java.util.Currency
import java.util.Locale
import java.util.UUID

/** First-launch defaults taken from the phone (PRD §8.5 Lifecycle). */
data class SeedDefaults(val currencyCode: String, val symbolAfter: Boolean, val weekStart: WeekStart) {
    companion object {
        /** Currency from the locale's region; MYR when the region is missing or not a supported currency. */
        fun forLocale(locale: Locale): SeedDefaults {
            val regionCode = runCatching { Currency.getInstance(locale)?.currencyCode }.getOrNull()
            val currency = CurrencyCatalog.find(regionCode) ?: CurrencyCatalog.get(CurrencyCatalog.FALLBACK_CODE)
            val firstDay = runCatching { WeekFields.of(locale).firstDayOfWeek }.getOrDefault(DayOfWeek.MONDAY)
            val week = if (firstDay == DayOfWeek.SUNDAY) WeekStart.SUNDAY else WeekStart.MONDAY
            return SeedDefaults(currency.code, currency.symbolAfterByDefault, week)
        }
    }
}

/** The PRD §8.2 built-in categories, in PRD order. */
object CategorySeed {
    data class Entry(val key: String, val name: String, val kind: TxType)

    val all: List<Entry> = listOf(
        "food" to "Food", "transport" to "Transport", "groceries" to "Groceries", "housing" to "Housing",
        "utilities" to "Utilities", "health" to "Health", "entertainment" to "Entertainment",
        "shopping" to "Shopping", "education" to "Education", "other" to "Other",
    ).map { (key, name) -> Entry("expense.$key", name, TxType.EXPENSE) } + listOf(
        "salary" to "Salary", "freelance" to "Freelance", "gift" to "Gift", "refund" to "Refund",
        "interest" to "Interest", "other" to "Other",
    ).map { (key, name) -> Entry("income.$key", name, TxType.INCOME) }
}

/** Seeds categories and the settings row inside Room's schema-creation transaction. */
class SeedCallback(private val defaults: SeedDefaults) : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        CategorySeed.all.forEachIndexed { index, entry ->
            db.execSQL(
                "INSERT INTO categories (id, seed_key, name, kind, sort_order, hidden) VALUES (?, ?, ?, ?, ?, 0)",
                arrayOf<Any>(UUID.randomUUID().toString(), entry.key, entry.name, entry.kind.stored, index),
            )
        }
        db.execSQL(
            "INSERT INTO settings (id, display_name, theme, currency_code, symbol_after, week_start, " +
                "capture_enabled, capture_app_ids) VALUES (1, NULL, ?, ?, ?, ?, 0, '')",
            arrayOf<Any>(
                ThemeSetting.SYSTEM.stored,
                defaults.currencyCode,
                if (defaults.symbolAfter) 1 else 0,
                defaults.weekStart.stored,
            ),
        )
    }
}
