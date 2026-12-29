package com.normans.financetracker.notification

import android.app.Notification
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.AppContainer
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.FinanceTrackerApp
import com.normans.financetracker.core.time.FixedTimeSource
import com.normans.financetracker.data.db.ReviewItemEntity
import com.normans.financetracker.domain.ReviewReason
import com.normans.financetracker.domain.TxSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowLog
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID

/** The service itself, thinly: it hands a system notification to the processor and logs only event names. */
@RunWith(AndroidJUnit4::class)
class PaymentNotificationListenerTest {
    private val app: FinanceTrackerApp = ApplicationProvider.getApplicationContext()
    private val clock = FixedTimeSource.at(LocalDateTime.of(2026, 12, 9, 11, 43))
    private lateinit var container: AppContainer
    private lateinit var service: PaymentNotificationListener

    // Invented payloads: nothing here is a real name, account, or bank text.
    private val amountText = "RM 12.50"
    private val payeeTitle = "Kedai Contoh"
    private val body = "Paid $amountText to $payeeTitle"

    @Before fun setUp() {
        app.containerFactory = { AppContainer(it, clock, null) }
        container = app.container
        runBlocking {
            container.settings.setCurrency(CurrencyCatalog.get("MYR")) // the en-US test locale seeds USD
            container.settings.setCaptureEnabled(true)
            container.settings.setCaptureApps(listOf("pay.example.app"))
        }
        ShadowLog.clear()
        service = Robolectric.setupService(PaymentNotificationListener::class.java)
    }

    @After fun tearDown() {
        container.db.close()
    }

    /** `StatusBarNotification`'s constructor is hidden, so build it by reflection. */
    private fun sbn(pkg: String, title: String?, text: String, whenMillis: Long = 1_000L, id: Int = 7): StatusBarNotification {
        val notification = Notification.Builder(app, "test").setContentTitle(title).setContentText(text).setWhen(whenMillis).build()
        val constructor = StatusBarNotification::class.java.constructors.first { it.parameterTypes.size == 10 && it.parameterTypes[6] == Notification::class.java }
        val postTime = clock.now().toEpochMilli()
        return constructor.newInstance(
            pkg, pkg, id, null, Process.myUid(), Process.myPid(), notification, UserHandle.getUserHandleForUid(Process.myUid()), null, postTime,
        ) as StatusBarNotification
    }

    private fun waitFor(what: () -> Boolean) {
        val deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (!what() && System.nanoTime() < deadline) Thread.sleep(20)
        assertTrue("timed out", what())
    }

    private fun rowCount() = runBlocking { container.db.transactions().count() }
    private fun reviewItems(): List<ReviewItemEntity> = runBlocking { container.db.reviewItems().all().first() }

    @Test fun aSelectedAppsPaymentBecomesOneRow() {
        service.onNotificationPosted(sbn("pay.example.app", "Pay", body))
        waitFor { rowCount() == 1 }
        val row = runBlocking { container.ledger.monthList(java.time.YearMonth.of(2026, 12), null).first().single().tx }
        assertEquals(1250L, row.amountMinor)
        assertEquals(TxSource.NOTIFICATION, row.source)
        assertEquals(payeeTitle, row.title)
    }

    @Test fun anUnselectedAppIsIgnoredWithoutStoringText() {
        service.onNotificationPosted(sbn("not.selected", "Pay", body))
        service.onNotificationPosted(sbn("not.selected", "Pay", "nothing to see"))
        Thread.sleep(300)
        assertEquals(0, rowCount())
        assertTrue(reviewItems().isEmpty())
    }

    @Test fun deliveringTheSameNotificationTwiceKeepsOneRow() {
        val n = sbn("pay.example.app", "Pay", body)
        service.onNotificationPosted(n)
        waitFor { rowCount() == 1 }
        service.onNotificationPosted(sbn("pay.example.app", "Pay", body))
        Thread.sleep(300)
        assertEquals(1, rowCount())
    }

    @Test fun at311_aNotificationPostedWhileCaptureWasOffIsNotCreatedWhenItTurnsOn() {
        runBlocking { container.settings.setCaptureEnabled(false) }
        service.onNotificationPosted(sbn("pay.example.app", "Pay", body))
        Thread.sleep(300)
        runBlocking { container.settings.setCaptureEnabled(true) }
        service.onListenerConnected() // reconnecting must not replay what was missed
        Thread.sleep(300)
        assertEquals(0, rowCount())
        assertTrue(reviewItems().isEmpty())
    }

    @Test fun at314_nothingLoggedContainsTheAmountTitleOrText() {
        service.onNotificationPosted(sbn("pay.example.app", "Pay", body, id = 1))
        service.onNotificationPosted(sbn("pay.example.app", "Pay", "Paid RM 1.00 to Kedai Lain. Balance RM 9.00", whenMillis = 2_000L, id = 2))
        waitFor { rowCount() == 1 && reviewItems().size == 1 }
        val logged = ShadowLog.getLogs().joinToString("\n") { "${it.tag} ${it.msg} ${it.throwable?.message.orEmpty()}" }
        listOf("12.50", "1250", payeeTitle, "Kedai Lain", "Balance", "Paid").forEach {
            assertFalse("log mentions \"$it\":\n$logged", logged.contains(it))
        }
    }

    @Test fun connectingPurgesReviewItemsOlderThan30DaysWithoutLedgerWrites() {
        runBlocking {
            container.db.reviewItems().insert(oldItem())
            container.db.reviewItems().insert(oldItem(createdAt = clock.now().minus(Duration.ofDays(1))))
        }
        service.onListenerConnected()
        waitFor { reviewItems().size == 1 }
        assertEquals(0, rowCount())
    }

    private fun oldItem(createdAt: java.time.Instant = clock.now().minus(Duration.ofDays(31))) = ReviewItemEntity(
        id = UUID.randomUUID().toString(), notificationKey = UUID.randomUUID().toString(), sourceApp = "Example Pay",
        postedAt = createdAt, utcOffsetMinutes = 480, reason = ReviewReason.NO_AMOUNT, rawText = "x", amountsMinor = "",
        guessedType = null, suggestedTitle = null, createdAt = createdAt,
    )
}
