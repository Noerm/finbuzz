package com.normans.financetracker.notification

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.data.ReviewRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.data.TransactionDraft
import com.normans.financetracker.data.WriteResult
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.core.time.Occurrence
import com.normans.financetracker.domain.ReviewReason
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime

/** Capture rules against a real Room database: PRD §8.2 acceptance, §10 duplicates, §12 edge cases. */
@RunWith(AndroidJUnit4::class)
class CaptureProcessorTest {
    private val t = TestDb()
    private val settings = SettingsRepository(t.db)
    private val processor = CaptureProcessor(t.db, settings, t.time)
    private val reviews = ReviewRepository(t.db, t.time)

    private val pkg = "pay.example.app"
    private val label = "Example Pay"
    private val base: Instant = LocalDateTime.of(2026, 12, 9, 11, 40).atZone(t.time.zone()).toInstant()

    @Before fun captureOnForOneApp() = runTest {
        settings.setCaptureEnabled(true)
        settings.setCaptureApps(listOf(pkg))
    }

    @After fun close() = t.close()

    private fun note(
        text: String?,
        title: String? = "Pay",
        key: String = "0|pay.example.app|1|null|10001",
        created: Long = 1_000L,
        posted: Instant = base,
        packageName: String = pkg,
    ) = IncomingNotification(packageName, label, key, created, posted, title, text)

    private suspend fun rows() = t.db.transactions().let { dao ->
        t.ledger.monthList(java.time.YearMonth.of(2026, 12), null).first().map { it.tx }
    }

    @Test fun at31_paymentSucceededCreatesOneExpense() = runTest {
        assertEquals(CaptureResult.Inserted, processor.process(note("Payment of RM 12.50 succeeded")))
        val row = rows().single()
        assertEquals(TxType.EXPENSE, row.type)
        assertEquals(1250L, row.amountMinor)
        assertEquals(TxSource.NOTIFICATION, row.source)
        assertEquals(label, row.sourceApp)
        assertEquals(label, row.title)
        assertNull(row.categoryId)
        assertEquals(base, row.occurredAt)
        assertEquals(-1250L, t.ledger.balance().first())
    }

    @Test fun at32_sameNotificationAgainLeavesOneRow() = runTest {
        processor.process(note("Payment of RM 12.50 succeeded"))
        assertEquals(CaptureResult.Updated, processor.process(note("Payment of RM 12.50 succeeded")))
        assertEquals(1, rows().size)
    }

    @Test fun at33_twoMinuteRuleUpdatesAt119sAndInsertsAt121s() = runTest {
        processor.process(note("Paid RM 5.00 to Kedai A.", key = "k1"))
        assertEquals(
            CaptureResult.Updated,
            processor.process(note("Paid RM 5.00 to kedai  a.", key = "k2", created = 2_000L, posted = base.plusSeconds(119))),
        )
        assertEquals(1, rows().size)
        // The row moved to the latest post time, so measure the next gap from there.
        assertEquals(
            CaptureResult.Inserted,
            processor.process(note("Paid RM 5.00 to Kedai A.", key = "k3", created = 3_000L, posted = base.plusSeconds(119 + 121))),
        )
        assertEquals(2, rows().size)
    }

    @Test fun at34_noAmountCreatesReviewItemAndLeavesBalance() = runTest {
        assertEquals(CaptureResult.Reviewed, processor.process(note("You have a new transfer.")))
        val item = t.db.reviewItems().all().first().single()
        assertEquals(ReviewReason.NO_AMOUNT, item.reason)
        assertEquals(0, t.db.transactions().count())
        assertEquals(0L, t.ledger.balance().first())
    }

    @Test fun at35_twoAmountsCreateReviewItem() = runTest {
        processor.process(note("Paid RM 12.50 to Kedai A. Balance RM 88.10"))
        val item = t.db.reviewItems().all().first().single()
        assertEquals(ReviewReason.MULTIPLE_AMOUNTS, item.reason)
        assertEquals(listOf(1250L, 8810L), item.amounts)
        assertEquals(0L, t.ledger.balance().first())
    }

    @Test fun at36_unclearDirectionCreatesReviewItem() = runTest {
        processor.process(note("RM 12.50 Kedai A"))
        assertEquals(ReviewReason.DIRECTION_UNCLEAR, t.db.reviewItems().all().first().single().reason)
    }

    private suspend fun useYen() = settings.setCurrency(CurrencyCatalog.get("JPY"))

    @Test fun rmAmountIsNotSavedUnderAnotherCurrency() = runTest {
        useYen()
        assertEquals(CaptureResult.Reviewed, processor.process(note("Paid RM 12.50 to Kedai A.")))
        val item = t.db.reviewItems().all().first().single()
        assertEquals(ReviewReason.OTHER_CURRENCY, item.reason)
        assertEquals(TxType.EXPENSE, item.guessedType)
        assertEquals("Kedai A", item.suggestedTitle)
        assertTrue(item.amounts.isEmpty())
        assertEquals(0, t.db.transactions().count())
    }

    @Test fun rmAmountsAreNotOfferedUnderAnotherCurrency() = runTest {
        useYen()
        processor.process(note("Paid RM 12.50 to Kedai A. Balance RM 88.10"))
        val item = t.db.reviewItems().all().first().single()
        assertEquals(ReviewReason.OTHER_CURRENCY, item.reason)
        assertTrue(item.amounts.isEmpty())
    }

    @Test fun noAmountKeepsItsReasonUnderAnotherCurrency() = runTest {
        useYen()
        processor.process(note("You have a new transfer."))
        assertEquals(ReviewReason.NO_AMOUNT, t.db.reviewItems().all().first().single().reason)
    }

    @Test fun savedRowDeliveredAgainAfterACurrencyChangeIsLeftAlone() = runTest {
        processor.process(note("Paid RM 12.50 to Kedai A."))
        useYen()
        assertEquals(CaptureResult.Ignored, processor.process(note("Paid RM 12.50 to Kedai A.")))
        assertEquals(1, rows().size)
        assertEquals(0, t.db.reviewItems().all().first().size)
    }

    @Test fun reviewItemDeliveredTwiceIsStoredOnce() = runTest {
        processor.process(note("You have a new transfer."))
        processor.process(note("You have a new transfer."))
        assertEquals(1, t.db.reviewItems().all().first().size)
    }

    @Test fun at37_unselectedPackageStoresNothing() = runTest {
        assertEquals(CaptureResult.Ignored, processor.process(note("Paid RM 5.00 to Shop", packageName = "other.app")))
        assertEquals(CaptureResult.Ignored, processor.process(note("no amount here", packageName = "other.app")))
        assertEquals(0, t.db.transactions().count())
        assertTrue(t.db.reviewItems().all().first().isEmpty())
    }

    @Test fun at38_captureOffCreatesNothingAndKeepsEarlierRows() = runTest {
        processor.process(note("Paid RM 5.00 to Shop"))
        settings.setCaptureEnabled(false)
        assertEquals(CaptureResult.Ignored, processor.process(note("Paid RM 7.00 to Shop", key = "k2", created = 2_000L)))
        assertEquals(listOf(500L), rows().map { it.amountMinor })
    }

    @Test fun emptySelectionCapturesNothing() = runTest {
        settings.setCaptureApps(emptyList())
        assertEquals(CaptureResult.Ignored, processor.process(note("Paid RM 5.00 to Shop")))
    }

    @Test fun at310_updateWithLaterPostTimeMovesTheRow() = runTest {
        processor.process(note("Paid RM 5.00 to Shop"))
        val later = base.plusSeconds(30)
        assertEquals(CaptureResult.Updated, processor.process(note("Paid RM 5.00 to Shop", posted = later)))
        assertEquals(later, rows().single().occurredAt)
    }

    @Test fun at315_reusedNotificationIdWithNewCreatedTimeIsANewPayment() = runTest {
        processor.process(note("Paid RM 5.00 to Shop", created = 1_000L))
        // Different amount so the two-minute rule cannot be what separates them.
        processor.process(note("Paid RM 9.00 to Shop", created = 5_000L, posted = base.plusSeconds(600)))
        assertEquals(setOf(500L, 900L), rows().map { it.amountMinor }.toSet())
    }

    @Test fun at316_ownAccountTransfer() = runTest {
        processor.process(
            note(
                "You’ve transferred RM 12.50 to your own account ending 0000. Did not perform this…",
                title = "Maybank2u: Transfer",
            ),
        )
        val row = rows().single()
        assertEquals(1250L, row.amountMinor)
        assertEquals(TxType.EXPENSE, row.type)
        assertEquals("Own account ending 0000", row.title)
    }

    @Test fun at317_scanAndPayTransfer() = runTest {
        processor.process(
            note("You’ve transferred RM 25.00 to AHMAD BIN ALI. REF: 123456789Q.", title = "Maybank2u: Scan & Pay"),
        )
        val row = rows().single()
        assertEquals(2500L, row.amountMinor)
        assertEquals("AHMAD BIN ALI", row.title)
    }

    // AT-3.12: Needs review lifecycle.

    @Test fun at312_saveWritesNotificationRowAndDeletesItemAndText() = runTest {
        processor.process(note("Paid RM 12.50 to Kedai A. Balance RM 88.10"))
        val item = t.db.reviewItems().all().first().single()
        val draft = TransactionDraft(
            TxType.EXPENSE, 1250, "Kedai A", null, null,
            Occurrence(item.postedAt, 480, item.postedAt.atZone(t.time.zone()).toLocalDate()),
        )
        val (result, saved) = reviews.saveAsTransaction(item.id, draft, "MYR")
        assertEquals(WriteResult.Success, result)
        assertEquals(TxSource.NOTIFICATION, saved!!.source)
        assertEquals(label, saved.sourceApp)
        assertTrue(t.db.reviewItems().all().first().isEmpty())
        assertEquals(1, t.db.transactions().count())
    }

    @Test fun at312_saveOfAMissingItemWritesNothing() = runTest {
        val draft = TransactionDraft(TxType.EXPENSE, 1250, "X", null, null, Occurrence(base, 480, base.atZone(t.time.zone()).toLocalDate()))
        val (result, saved) = reviews.saveAsTransaction("nope", draft, "MYR")
        assertEquals(WriteResult.Failed, result)
        assertNull(saved)
        assertEquals(0, t.db.transactions().count())
    }

    @Test fun at312_deleteRemovesItem() = runTest {
        processor.process(note("no amount"))
        val item = t.db.reviewItems().all().first().single()
        reviews.delete(item.id)
        assertTrue(t.db.reviewItems().all().first().isEmpty())
    }

    @Test fun at312_itemsOlderThan30DaysArePurgedWithoutLedgerWrites() = runTest {
        processor.process(note("no amount", key = "old"))
        t.time.instant = t.time.instant.plus(Duration.ofDays(31))
        processor.process(note("still no amount", key = "new", created = 9_000L))
        reviews.purgeExpired()
        val left = t.db.reviewItems().all().first()
        assertEquals(1, left.size)
        assertTrue(left.single().rawText.contains("still"))
        assertEquals(0, t.db.transactions().count())
    }

    @Test fun itemJustUnder30DaysOldIsKept() = runTest {
        processor.process(note("no amount"))
        t.time.instant = t.time.instant.plus(Duration.ofDays(30)).minusSeconds(1)
        reviews.purgeExpired()
        assertEquals(1, t.db.reviewItems().all().first().size)
    }

    @Test fun ignoredMessageStoresNothing() = runTest {
        assertEquals(CaptureResult.Ignored, processor.process(note("You have a transaction to be approved")))
        assertEquals(0, t.db.transactions().count())
        assertTrue(t.db.reviewItems().all().first().isEmpty())
    }

    private suspend fun timesRead(packageName: String): Int {
        var reads = 0
        processor.deliver(packageName) {
            reads++
            note("Paid RM 5.00 to Shop", packageName = packageName)
        }
        return reads
    }

    @Test fun contentIsReadOnlyForASelectedAppWhileCaptureIsOn() = runTest {
        assertEquals(0, timesRead("other.app"))
        settings.setCaptureEnabled(false)
        assertEquals(0, timesRead(pkg))
        settings.setCaptureEnabled(true)
        assertEquals(1, timesRead(pkg))
        assertEquals(1, rows().size)
    }

    @Test fun storedTextWithASecurityCodeIsDeleted() = runTest {
        processor.process(note("You have a new transfer.", key = "keep"))
        // An item queued by an earlier version of the app, which kept such messages.
        val kept = t.db.reviewItems().all().first().single()
        t.db.reviewItems().insert(kept.copy(id = "old", notificationKey = "old", rawText = "Pay\nTAC 000000"))
        reviews.purgeExpired()
        assertEquals(listOf(kept.id), t.db.reviewItems().all().first().map { it.id })
    }

    @Test fun clearUpdateRemovesTheEarlierReviewItem() = runTest {
        processor.process(note("You have a new transfer."))
        assertEquals(CaptureResult.Inserted, processor.process(note("Paid RM 5.00 to Shop")))
        assertTrue(t.db.reviewItems().all().first().isEmpty())
        assertEquals(1, rows().size)
    }

    private suspend fun saveOnlyReviewItem() {
        val item = t.db.reviewItems().all().first().single()
        val date = item.postedAt.atZone(t.time.zone()).toLocalDate()
        val draft = TransactionDraft(TxType.EXPENSE, 500, "Shop", null, null, Occurrence(item.postedAt, 480, date))
        assertEquals(WriteResult.Success, reviews.saveAsTransaction(item.id, draft, "MYR").first)
    }

    @Test fun savedReviewItemDeliveredAgainIsNotQueuedAgain() = runTest {
        processor.process(note("RM 5.00 Shop"))
        saveOnlyReviewItem()
        assertEquals(CaptureResult.Ignored, processor.process(note("RM 5.00 Shop")))
        assertTrue(t.db.reviewItems().all().first().isEmpty())
        assertEquals(1, rows().size)
    }

    @Test fun savedPaymentLaterReportedFailedIsStillHeldForReview() = runTest {
        processor.process(note("Paid RM 5.00 to Shop"))
        assertEquals(CaptureResult.Reviewed, processor.process(note("Payment of RM 5.00 to Shop failed")))
        assertEquals(1, t.db.reviewItems().all().first().size)
    }
}
