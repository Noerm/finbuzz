package com.normans.financetracker

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.core.time.FixedTimeSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** Whole-app checks on Robolectric: launch, add, back, and the corrupt-database gate. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AppFlowTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app: FinanceTrackerApp = ApplicationProvider.getApplicationContext()
    private val clock = FixedTimeSource.at(LocalDateTime.of(2026, 12, 9, 11, 43))
    private var scenario: ActivityScenario<MainActivity>? = null

    private fun launch(databaseName: String? = null): AppContainer {
        app.containerFactory = { AppContainer(it, clock, databaseName) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        return app.container
    }

    private fun waitForText(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    @After fun tearDown() {
        scenario?.close()
        runCatching { app.container.db.close() }
    }

    @Test fun launchOpensHomeOnThePhonesCurrentMonthWithNoSignIn() {
        launch()
        waitForText("December 2026")
        compose.onNodeWithText("Your money").assertIsDisplayed()
        compose.onNodeWithText("No transactions this month").assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasText("Sign in", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test fun addingATransactionReturnsToHomeAndUpdatesTheSummary() {
        val container = launch()
        waitForText("December 2026")
        compose.onNodeWithText("Add").performClick()
        waitForText("Add transaction")
        compose.onNodeWithTag("form_amount").performTextInput("42.10")
        compose.onNodeWithTag("form_title").performTextInput("Grocery")
        compose.onNodeWithTag("form_save").performScrollTo().performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription("Expense, Grocery, minus ", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        waitForText("Saved")
        assertEquals(-4_210L, runBlocking { container.ledger.balance().first() })
        assertTrue(compose.onAllNodes(hasText("No transactions this month")).fetchSemanticsNodes().isEmpty())
    }

    @Test fun backFromTheAddTabGoesToHome() {
        launch()
        waitForText("December 2026")
        compose.onNodeWithText("Add").performClick()
        waitForText("Add transaction")
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForText("December 2026")
        compose.onNodeWithText("Your money").assertIsDisplayed()
    }

    @Test fun corruptDatabaseShowsOnlyTheBlockingScreen() {
        val name = "corrupt-launch.db"
        val file = app.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        val garbage = ByteArray(4096) { 0x5A }
        file.writeBytes(garbage)

        launch(name)
        waitForText("Finance Tracker can't open its data.")
        compose.onNodeWithText("Your data file was left untouched. Reinstalling the app will delete it.").assertIsDisplayed()
        compose.onNodeWithText("Close app").assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasText("Start fresh", substring = true, ignoreCase = true)).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("Home")).fetchSemanticsNodes().isEmpty())
        assertTrue(file.readBytes().contentEquals(garbage))
    }
}
