package com.normans.financetracker.ui.settings

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.MainDispatcherRule
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.data.AppSettings
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.data.WriteResult
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.data.db.SeedDefaults
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.WeekStart
import com.normans.financetracker.ui.NBSP
import com.normans.financetracker.ui.TestTheme
import com.normans.financetracker.ui.UserMessage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun displayNameIsTrimmedAndBlankFallsBack() {
        val base = AppSettings(null, ThemeSetting.SYSTEM, CurrencyCatalog.get("MYR"), false, WeekStart.MONDAY, false, emptyList())
        assertEquals("Alex", base.copy(displayName = "  Alex ").greetingName)
        assertNull(base.copy(displayName = "   ").greetingName)
        assertNull(base.greetingName)
    }

    @Test fun everySettingSurvivesClosingAndReopeningTheDatabaseFile() = runTest {
        val name = "settings-persist.db"
        context.deleteDatabase(name)
        val defaults = SeedDefaults("MYR", false, WeekStart.MONDAY)
        AppDatabase.build(context, defaults, name).let { db ->
            val repo = SettingsRepository(db)
            repo.setDisplayName("Alex")
            repo.setWeekStart(WeekStart.SUNDAY)
            repo.setTheme(ThemeSetting.DARK)
            repo.setCurrency(CurrencyCatalog.get("EUR"))
            repo.setSymbolAfter(false)
            db.close() // as after a force-quit: only what reached the file remains
        }
        AppDatabase.build(context, defaults, name).let { db ->
            val s = SettingsRepository(db).settings().first()
            assertEquals("Alex", s.displayName)
            assertEquals(WeekStart.SUNDAY, s.weekStart)
            assertEquals(ThemeSetting.DARK, s.theme)
            assertEquals("EUR", s.currency.code)
            assertEquals(false, s.symbolAfter)
            db.close()
        }
        context.deleteDatabase(name)
    }

    @Test fun failedWriteLeavesTheStoredValue() = runTest {
        val t = TestDb()
        val repo = SettingsRepository(t.db)
        t.db.openHelper.writableDatabase.execSQL("CREATE TEMP TRIGGER fail_settings BEFORE UPDATE ON settings BEGIN SELECT RAISE(ABORT, 'injected'); END")
        assertEquals(WriteResult.Failed, repo.setTheme(ThemeSetting.DARK))
        assertEquals(ThemeSetting.SYSTEM, repo.settings().first().theme)
        t.close()
    }

    @Test fun screenOffersNoAccountSyncOrBackupAndShowsThePreview() {
        val t = TestDb()
        val vm = SettingsViewModel(SettingsRepository(t.db))
        compose.setContent { TestTheme { SettingsScreen(vm, {}, {}, {}) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Display name")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("settings_preview").assertTextContains("RM${NBSP}1,240.50")
        compose.onNodeWithText("Works offline. Your data stays on this phone.").assertExists()
        for (word in listOf("Sign in", "Sign-in", "Log in", "Sync", "Backup", "Back up", "Cloud", "Email", "Password", "Photo", "Phone number")) {
            assertTrue(
                "Settings must not offer '$word'",
                compose.onAllNodes(hasText(word, substring = true, ignoreCase = true)).fetchSemanticsNodes().isEmpty(),
            )
        }
        t.close()
    }

    @Test fun failedNameWriteShowsTheMessageAndRevertsTheField() {
        val t = TestDb()
        val vm = SettingsViewModel(SettingsRepository(t.db))
        var message: UserMessage? = null
        compose.setContent { TestTheme { SettingsScreen(vm, {}, {}, { message = it }) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Display name")).fetchSemanticsNodes().isNotEmpty() }
        t.db.openHelper.writableDatabase.execSQL("CREATE TEMP TRIGGER fail_settings BEFORE UPDATE ON settings BEGIN SELECT RAISE(ABORT, 'injected'); END")
        compose.onNodeWithTag("settings_name").performTextInput("A")
        compose.waitForIdle()
        compose.waitUntil(5_000) { message != null }
        compose.waitForIdle()
        assertEquals(com.normans.financetracker.R.string.msg_setting_failed, message!!.text)
        assertEquals(null, runBlocking { SettingsRepository(t.db).settings().first().displayName })
        compose.onNodeWithTag("settings_name").assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasText("A")).fetchSemanticsNodes().isEmpty())
        t.close()
    }
}
