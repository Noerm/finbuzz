package com.normans.financetracker

import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * AT-3.13 (PRD §8.2 bullet 5, §8.4 bullet 6, §8.5 bullet 2) on a real system notification service.
 *
 * The notifications are posted by the shell (`cmd notification post`), so they come from another
 * package, exactly as a payment app's would, and the system delivers them to the listener. The shell
 * package is selected as the "payment app". Payloads are invented.
 *
 * Run on the Pixel 3a AVD only: this wipes the app's transactions and review items.
 */
@RunWith(AndroidJUnit4::class)
class NotificationCaptureOnDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val app = context.applicationContext as FinanceTrackerApp
    private val service = "${context.packageName}/com.normans.financetracker.notification.PaymentNotificationListener"
    private val poster = "com.android.shell"
    private var airplaneWasOn = false

    private fun shell(cmd: String): String =
        instrumentation.uiAutomation.executeShellCommand(cmd).use { fd ->
            java.io.FileInputStream(fd.fileDescriptor).bufferedReader().readText()
        }

    /**
     * UiAutomation splits a command on whitespace and ignores quotes, so a multi-word text has to go
     * through a script file the shell user can read (the app's external files directory).
     */
    private fun post(tag: String, text: String) {
        val script = java.io.File(context.getExternalFilesDir(null), "post.sh")
        script.writeText("cmd notification post -t Pay $tag '$text'\n")
        shell("sh ${script.absolutePath}")
    }

    private fun airplaneOn() = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1

    private fun waitUntil(timeoutMs: Long = 20_000, what: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (what()) return true
            Thread.sleep(250)
        }
        return what()
    }

    private fun capturedRows() = runBlocking {
        val cursor = app.container.db.openHelper.readableDatabase.query(
            "SELECT type, amount_minor, source, source_app FROM transactions WHERE source = 'notification'",
        )
        cursor.use { c ->
            buildList {
                while (c.moveToNext()) add(Captured(c.getString(0), c.getLong(1), c.getString(2), c.getString(3)))
            }
        }
    }

    private data class Captured(val type: String, val amountMinor: Long, val source: String, val sourceApp: String)

    @Before fun grantAccessAndSelectThePoster() {
        airplaneWasOn = airplaneOn()
        shell("cmd notification allow_listener $service")
        assertTrue("notification access was not granted", waitUntil { context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context) })
        runBlocking {
            app.container.db.openHelper.writableDatabase.execSQL("DELETE FROM transactions")
            app.container.db.openHelper.writableDatabase.execSQL("DELETE FROM review_items")
            app.container.settings.setCurrency(CurrencyCatalog.get("MYR")) // an en-US emulator seeds USD
            app.container.settings.setCaptureApps(listOf(poster))
            app.container.settings.setCaptureEnabled(true)
        }
        // Give the system time to bind the listener before the first post (a post made earlier is never replayed).
        Thread.sleep(3_000)
    }

    @After fun restore() {
        shell("cmd notification disallow_listener $service")
        if (!airplaneWasOn) shell("cmd connectivity airplane-mode disable")
        runBlocking { app.container.settings.setCaptureEnabled(false) }
    }

    /**
     * Posts until one row exists. A post made while the system is still binding the listener is lost
     * for good, so retry; the two-minute rule (same app, amount, title) folds every attempt into one row.
     */
    private fun postUntilCaptured(text: String, expectedMinor: Long) {
        val tag = "at313-${UUID.randomUUID().toString().take(8)}"
        val captured = waitUntil(30_000) {
            post(tag, text)
            Thread.sleep(1_000)
            capturedRows().any { it.amountMinor == expectedMinor }
        }
        assertTrue("no row for \"$text\" after posting", captured)
    }

    @Test fun aNotificationPostedAfterTheAppIsSweptAwayStillRegisters() {
        // Open the app, then leave it: the activity is finished and the task is gone, like a swipe from Recents.
        ActivityScenario.launch(MainActivity::class.java).close()
        shell("input keyevent KEYCODE_HOME")
        Thread.sleep(1_000)

        postUntilCaptured("Payment of RM 12.50 succeeded", 1250)

        val rows = capturedRows().filter { it.amountMinor == 1250L }
        assertEquals("posting retries must fold into one row", 1, rows.size)
        assertEquals(TxType.EXPENSE.stored, rows.single().type)
        assertEquals(TxSource.NOTIFICATION.stored, rows.single().source)
        assertTrue(rows.single().sourceApp.isNotBlank())
    }

    /** AT-3.9: once the person revokes access, the system stops delivering and nothing new is created. */
    @Test fun nothingIsCapturedAfterNotificationAccessIsRevoked() {
        postUntilCaptured("Payment of RM 2.20 succeeded", 220)
        assertEquals(1, capturedRows().size)

        shell("cmd notification disallow_listener $service")
        assertTrue(
            "access should be revoked",
            waitUntil(10_000) { context.packageName !in NotificationManagerCompat.getEnabledListenerPackages(context) },
        )
        Thread.sleep(2_000)
        post("at39-after", "Payment of RM 9.90 succeeded")
        Thread.sleep(6_000)

        assertEquals("the saved row stays and no new row appears", listOf(220L), capturedRows().map { it.amountMinor })
    }

    @Test fun aNotificationPostedInAirplaneModeStillRegisters() {
        shell("cmd connectivity airplane-mode enable")
        assertTrue("airplane mode should be on", waitUntil(10_000) { airplaneOn() })

        postUntilCaptured("Payment of RM 7.25 succeeded", 725)

        assertTrue(airplaneOn())
        assertEquals(1, capturedRows().count { it.amountMinor == 725L })
    }
}
