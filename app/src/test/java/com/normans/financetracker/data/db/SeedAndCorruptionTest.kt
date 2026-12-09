package com.normans.financetracker.data.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.domain.WeekStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class SeedAndCorruptionTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun seedsThePrdCategoriesInOrder() = runTest {
        val db = AppDatabase.build(context, SeedDefaults("MYR", false, WeekStart.MONDAY), name = null)
        try {
            val categories = db.categories().allOnce()
            assertEquals(
                listOf("Food", "Transport", "Groceries", "Housing", "Utilities", "Health", "Entertainment",
                    "Shopping", "Education", "Other"),
                categories.filter { it.kind == TxType.EXPENSE }.map { it.name },
            )
            assertEquals(
                listOf("Salary", "Freelance", "Gift", "Refund", "Interest", "Other"),
                categories.filter { it.kind == TxType.INCOME }.map { it.name },
            )
            assertTrue(categories.none { it.hidden })
        } finally {
            db.close()
        }
    }

    @Test fun seedsTheSettingsRowWithFirstLaunchDefaults() = runTest {
        val db = AppDatabase.build(context, SeedDefaults("USD", false, WeekStart.SUNDAY), name = null)
        try {
            val settings = db.settings().settings().first()!!
            assertNull(settings.displayName)
            assertEquals(ThemeSetting.SYSTEM, settings.theme)
            assertEquals("USD", settings.currencyCode)
            assertEquals(WeekStart.SUNDAY, settings.weekStart)
            assertEquals(false, settings.captureEnabled)
            assertEquals("", settings.captureAppIds)
            assertEquals(0, db.transactions().count())
        } finally {
            db.close()
        }
    }

    @Test fun localeDefaultsMapRegionToCurrencyWithMyrFallback() {
        assertEquals("MYR", SeedDefaults.forLocale(Locale.forLanguageTag("en-MY")).currencyCode)
        assertEquals("USD", SeedDefaults.forLocale(Locale.US).currencyCode)
        assertEquals(WeekStart.SUNDAY, SeedDefaults.forLocale(Locale.US).weekStart)
        assertEquals("EUR", SeedDefaults.forLocale(Locale.GERMANY).currencyCode)
        assertEquals(true, SeedDefaults.forLocale(Locale.GERMANY).symbolAfter)
        // No region, or a region whose currency is not in the catalog, falls back to MYR.
        assertEquals("MYR", SeedDefaults.forLocale(Locale.ENGLISH).currencyCode)
        assertEquals("MYR", SeedDefaults.forLocale(Locale.forLanguageTag("en-AQ")).currencyCode)
    }

    @Test fun healthyDatabasePassesTheStartupCheck() {
        val db = AppDatabase.build(context, SeedDefaults("MYR", false, WeekStart.MONDAY), name = "healthy.db")
        try {
            assertEquals(DbHealth.HEALTHY, DatabaseHealth.check(db))
        } finally {
            db.close()
            context.deleteDatabase("healthy.db")
        }
    }

    @Test fun corruptFileIsReportedAndLeftByteForByte() {
        val name = "corrupt.db"
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        val garbage = ByteArray(8192) { (it * 31 + 7).toByte() }
        file.writeBytes(garbage)

        val db = AppDatabase.build(context, SeedDefaults("MYR", false, WeekStart.MONDAY), name = name)
        val health = DatabaseHealth.check(db)
        runCatching { db.close() }

        assertEquals(DbHealth.CORRUPT, health)
        assertTrue("the damaged file must stay in place", file.exists())
        assertArrayEquals("the damaged file must not be modified", garbage, file.readBytes())
        file.delete()
    }
}
