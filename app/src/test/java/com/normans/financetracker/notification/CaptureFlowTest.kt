package com.normans.financetracker.notification

import android.provider.Settings
import org.junit.Assert.assertNull
import org.robolectric.Shadows.shadowOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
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
import com.normans.financetracker.AppContainer
import com.normans.financetracker.FinanceTrackerApp
import com.normans.financetracker.MainActivity
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.core.time.FixedTimeSource
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.capture.InstalledApp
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
import java.time.YearMonth

/** Settings › Payment capture, Payment apps, Needs review, and the Home banner, on the whole app. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class CaptureFlowTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app: FinanceTrackerApp = ApplicationProvider.getApplicationContext()
    private val clock = FixedTimeSource.at(LocalDateTime.of(2026, 12, 9, 11, 43))
    private var scenario: ActivityScenario<MainActivity>? = null
    private var accessGranted = true

    private val pkg = "pay.example.app"
    private val apps = listOf(InstalledApp(pkg, "Example Pay", null), InstalledApp("other.app", "Other Thing", null))

    private fun launch(): AppContainer {
        app.containerFactory = {
            AppContainer(it, clock, null).also { c ->
                c.notificationAccess = NotificationAccess { accessGranted }
                c.installedApps = com.normans.financetracker.ui.capture.InstalledApps { apps }
            }
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitForText("December 2026")
        return app.container
    }

    @After fun tearDown() {
        scenario?.close()
        runCatching { app.container.db.close() }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitForTag(tag: String) {
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun gone(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty()

    private fun openSettings() {
        compose.onNodeWithText("Settings").performClick()
        waitForTag("capture_switch")
        compose.onNodeWithTag("capture_switch").performScrollTo()
    }

    private fun incoming(text: String, key: String = "k1", title: String? = "Pay") = IncomingNotification(
        packageName = pkg,
        appLabel = "Example Pay",
        key = key,
        createdAtMillis = key.hashCode().toLong(),
        postedAt = LocalDateTime.of(2026, 12, 8, 14, 2).atZone(clock.zone()).toInstant(),
        title = title,
        text = text,
    )

    private fun captureOn(c: AppContainer) = runBlocking {
        c.settings.setCurrency(CurrencyCatalog.get("MYR")) // the en-US test locale seeds USD
        c.settings.setCaptureEnabled(true)
        c.settings.setCaptureApps(listOf(pkg))
    }

    // ---- Settings states (UI.md §6)

    @Test fun accessNotGrantedDisablesTheSwitchAndOffersAllowAccess() {
        accessGranted = false
        launch()
        openSettings()
        compose.onNodeWithTag("capture_switch").assertIsNotEnabled().assertIsOff()
        compose.onNodeWithTag("capture_allow_access").assertIsDisplayed()
        compose.onNodeWithText("Allow notification access first.").assertIsDisplayed()
    }

    @Test fun at39_accessRevokedShowsTheBannerWithTheSwitchOffAndKeepsRows() {
        val c = launch()
        runBlocking {
            captureOn(c)
            c.capture.process(incoming("Paid RM 5.00 to Shop"))
        }
        accessGranted = false // revoked in system settings
        openSettings()
        waitForTag("capture_revoked_banner")
        compose.onNodeWithTag("capture_revoked_banner").assertIsDisplayed()
        compose.onNodeWithText("Notification access is off, so capture has stopped. Saved transactions are kept.").assertIsDisplayed()
        compose.onNodeWithTag("capture_switch").assertIsOff()
        assertEquals(1, runBlocking { c.db.transactions().count() })
    }

    private fun startedSettings(): String? = shadowOf(app).nextStartedActivity?.action

    private fun tapAllowAccess() {
        accessGranted = false
        launch()
        openSettings()
        while (shadowOf(app).nextStartedActivity != null) Unit
        compose.onNodeWithTag("capture_allow_access").performClick()
        waitForTag("capture_access_notice")
    }

    @Test fun allowAccessExplainsFirstThenOpensTheSystemSettings() {
        tapAllowAccess()
        compose.onNodeWithText("Android will warn", substring = true).assertIsDisplayed()
        assertNull(startedSettings())

        compose.onNodeWithText("Continue").performClick()
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, startedSettings())
        compose.onNodeWithTag("capture_access_notice").assertDoesNotExist()
    }

    @Test fun notNowLeavesAccessAlone() {
        tapAllowAccess()
        compose.onNodeWithText("Not now").performClick()
        compose.onNodeWithTag("capture_access_notice").assertDoesNotExist()
        assertNull(startedSettings())
    }

    @Test fun accessGrantedAllowsTurningCaptureOnAndOff() {
        val c = launch()
        openSettings()
        compose.onNodeWithTag("capture_switch").assertIsEnabled().assertIsOff()
        compose.onNodeWithText("Capture is off. Saved transactions are kept.").assertIsDisplayed()

        compose.onNodeWithTag("capture_switch").performClick()
        compose.waitUntil(10_000) { runBlocking { c.settings.current()!!.captureEnabled } }
        compose.onNodeWithTag("capture_switch").assertIsOn()
        waitForText("Nothing is watched until you choose at least one app.")

        compose.onNodeWithTag("capture_switch").performClick()
        compose.waitUntil(10_000) { !runBlocking { c.settings.current()!!.captureEnabled } }
        compose.onNodeWithTag("capture_switch").assertIsOff()
    }

    @Test fun paymentAppsSelectionIsSavedAndCounted() {
        val c = launch()
        openSettings()
        compose.onNodeWithTag("capture_apps_row").performScrollTo().performClick()
        waitForTag("app_$pkg")
        compose.onNodeWithText("Select at least one app to start capturing.").assertIsDisplayed()

        compose.onNodeWithTag("app_$pkg").performClick()
        compose.waitUntil(10_000) { runBlocking { c.settings.current()!!.captureAppIds } == listOf(pkg) }
        compose.waitUntil(10_000) { gone("Select at least one app") }
    }

    @Test fun paymentAppsSearchWithNoMatchShowsTheMessage() {
        launch()
        openSettings()
        compose.onNodeWithTag("capture_apps_row").performScrollTo().performClick()
        waitForTag("apps_search")
        compose.onNodeWithTag("apps_search").performTextInput("zzz")
        waitForText("No apps match 'zzz'")
    }

    // ---- Needs review (UI.md §7) and the Home banner

    @Test fun homeBannerAppearsOnlyWhenItemsExistAndOpensNeedsReview() {
        val c = launch()
        assertTrue(gone("need review"))
        runBlocking {
            captureOn(c)
            c.capture.process(incoming("You have a new transfer."))
        }
        waitForTag("review_banner")
        waitForText("1 notification needs review")
        compose.onNodeWithTag("review_banner").performClick()
        waitForTag("review_card")
        waitForText("No amount found")
        waitForText("You have a new transfer.")
    }

    @Test fun emptyNeedsReviewShowsTheEmptyMessage() {
        launch()
        openSettings()
        compose.onNodeWithTag("capture_review_row").performScrollTo().performClick()
        waitForTag("review_empty")
        compose.onNodeWithText("Nothing to review. Notifications without one clear amount will appear here.").assertIsDisplayed()
    }

    @Test fun at312_saveWritesTheRowDeletesTheItemAndShowsTheMonth() {
        val c = launch()
        runBlocking {
            captureOn(c)
            c.capture.process(incoming("Paid RM 12.50 to Kedai A. Balance RM 88.10"))
        }
        waitForTag("review_banner")
        compose.onNodeWithTag("review_banner").performClick()
        waitForText("2 amounts found")
        compose.onNodeWithTag("review_save").performClick()
        waitForText("Save from notification")
        waitForTag("amount_chip_8810")
        compose.onNodeWithTag("amount_chip_1250").performClick()
        compose.onNodeWithTag("form_save").performScrollTo().performClick()

        waitForText("Saved to December")
        compose.waitUntil(10_000) { runBlocking { c.db.reviewItems().all().first().isEmpty() } }
        val row = runBlocking { c.ledger.monthList(YearMonth.of(2026, 12), null).first().map { it.tx }.single() }
        assertEquals(1250L, row.amountMinor)
        assertEquals(TxType.EXPENSE, row.type)
        assertEquals("Kedai A", row.title)
        assertEquals(TxSource.NOTIFICATION, row.source)
        assertEquals("Example Pay", row.sourceApp)
        waitForTag("review_empty")
    }

    @Test fun at312_dismissHidesTheCardAndUndoRestoresIt() {
        val c = launch()
        runBlocking {
            captureOn(c)
            c.capture.process(incoming("You have a new transfer."))
        }
        waitForTag("review_banner")
        compose.onNodeWithTag("review_banner").performClick()
        waitForTag("review_dismiss")
        compose.onNodeWithTag("review_dismiss").performClick()
        waitForText("Dismissed")
        assertTrue(compose.onAllNodes(hasTestTag("review_card")).fetchSemanticsNodes().isEmpty())
        // The raw text is still stored while Undo is available.
        assertEquals(1, runBlocking { c.db.reviewItems().all().first().size })

        compose.onNodeWithText("Undo").performClick()
        waitForTag("review_card")
        assertEquals(1, runBlocking { c.db.reviewItems().all().first().size })
    }

    @Test fun at312_dismissDeletesTheItemWhenTheSnackbarEnds() {
        val c = launch()
        runBlocking {
            captureOn(c)
            c.capture.process(incoming("You have a new transfer."))
        }
        waitForTag("review_banner")
        compose.onNodeWithTag("review_banner").performClick()
        waitForTag("review_dismiss")
        compose.onNodeWithTag("review_dismiss").performClick()
        compose.waitUntil(15_000) { runBlocking { c.db.reviewItems().all().first().isEmpty() } }
        waitForTag("review_empty")
    }
}
