package com.normans.financetracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.account.AccountFlow
import com.normans.financetracker.account.AccountForm
import com.normans.financetracker.account.AccountRules
import com.normans.financetracker.account.AdjustError
import com.normans.financetracker.account.OpeningBalance
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.notification.CaptureProcessor
import com.normans.financetracker.notification.CaptureResult
import com.normans.financetracker.notification.IncomingNotification
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

/** Adjust Balance and the Balance Adjustment entry (Requirement 71). Invented data, fixed clock. */
@RunWith(AndroidJUnit4::class)
class AdjustBalanceTest {
    private val t = TestDb()
    private val accounts = AccountRepository(t.db, t.time)
    private val day = LocalDate.of(2026, 12, 9)
    private val nextDay = LocalDate.of(2026, 12, 10)
    private var seq = 0

    @After fun close() = t.close()

    private fun savings(name: String = "Daily") = AccountForm(name, AccountType.SAVINGS, "Maybank")
    private fun card() = AccountForm("Card", AccountType.CREDIT_CARD, "CIMB", creditLimitMinor = 500_000)

    private suspend fun addAccount(form: AccountForm = savings(), opening: Long = 100_000): String =
        (accounts.add(form, OpeningBalance(opening)) as AccountSaveResult.Saved).accountId

    private fun clock(hour: Int, minute: Int, second: Int = 0) =
        t.time.setLocal(LocalDateTime.of(day, LocalTime.of(hour, minute, second)))

    private suspend fun shown(id: String) = accounts.observeAccount(id).first()!!.balance
    private suspend fun stored(id: String) = t.ledger.byId(id)!!
    private suspend fun rowsOf(accountId: String) = t.db.transactions().rowsOfAccount(accountId).first().map { it.tx }

    private suspend fun adjusted(id: String, entry: OpeningBalance): AdjustBalanceResult.Adjusted =
        accounts.adjustBalance(id, entry) as AdjustBalanceResult.Adjusted

    private suspend fun insertRow(
        accountId: String?,
        at: LocalDateTime,
        amount: Long = 100,
        type: TxType = TxType.EXPENSE,
        source: TxSource = TxSource.MANUAL,
        transferTo: String? = null,
        adjustment: Boolean = false,
        sourceApp: String? = null,
        key: String? = null,
        title: String = "Row",
    ): String {
        val id = "r${seq++}"
        val start = at.atZone(t.time.zone())
        t.db.transactions().insert(
            TransactionEntity(
                id = id, type = type, amountMinor = amount, currencyCode = "MYR", title = title,
                categoryId = null, note = null, occurredAt = start.toInstant(), utcOffsetMinutes = 480,
                localDate = at.toLocalDate(), source = source, importBatchId = null, sourceHash = null,
                sourceApp = sourceApp, notificationKey = key, createdAt = t.time.now(), updatedAt = t.time.now(),
                accountId = accountId, transferAccountId = transferTo, isAdjustment = adjustment,
            ),
        )
        return id
    }

    private fun at(hour: Int, minute: Int, second: Int = 0, date: LocalDate = day) =
        LocalDateTime.of(date, LocalTime.of(hour, minute, second))

    // ---- 71.2, 71.3: anchor, time, and one entry ----

    @Test fun adjustSetsTheAnchorAndTimeAndWritesOneEntryForTheDifference() = runTest {
        clock(11, 43, 20)
        val a = addAccount(opening = 100_000)
        clock(12, 10, 30)
        t.ledger.addManual(t.draft(TxType.EXPENSE, 4_000, day, time = LocalTime.of(12, 0)).copy(accountId = a), "MYR")
        assertEquals(96_000L, shown(a).balanceMinor)

        val r = adjusted(a, OpeningBalance(120_000))

        assertEquals(96_000L, r.plan.computedMinor)
        assertEquals(24_000L, r.plan.differenceMinor)
        val account = accounts.observeAccount(a).first()!!.account
        val anchorAt = AccountRules.anchorInstant(t.time.now())
        assertEquals(120_000L, account.anchorMinor)
        assertEquals(anchorAt, account.balanceAsOf)
        assertEquals(day, account.asOfDate)
        assertEquals(120_000L, shown(a).balanceMinor)

        val entries = rowsOf(a).filter { it.isAdjustment }
        assertEquals(1, entries.size)
        val e = entries.single()
        assertEquals(r.adjustmentId, e.id)
        assertEquals(TxType.INCOME, e.type)
        assertEquals(24_000L, e.amountMinor)
        assertNull(e.categoryId)
        assertEquals(a, e.accountId)
        assertEquals(anchorAt, e.occurredAt)
        assertEquals("Balance Adjustment", e.title)
        assertFalse(e.historyOnly)
    }

    @Test fun anEqualValueWritesNoEntryButStillMovesTheAnchor() = runTest {
        clock(11, 43, 20)
        val a = addAccount(opening = 100_000)
        clock(12, 10, 30)
        val r = adjusted(a, OpeningBalance(100_000))
        assertNull(r.adjustmentId)
        assertTrue(rowsOf(a).isEmpty())
        assertEquals(AccountRules.anchorInstant(t.time.now()), accounts.observeAccount(a).first()!!.account.balanceAsOf)
    }

    @Test fun aCardTakesAvailableCreditAndAnExpenseRaisesTheAmountOwed() = runTest {
        clock(11, 43, 20)
        val c = addAccount(card(), opening = 180_000)
        clock(12, 10, 30)
        val r = adjusted(c, OpeningBalance(250_000, isAvailableCredit = true))
        assertEquals(70_000L, r.plan.differenceMinor)
        assertEquals(320_000L, r.plan.computedAvailableCreditMinor)
        assertEquals(250_000L, shown(c).outstandingMinor)
        assertEquals(250_000L, shown(c).availableCreditMinor)
        val e = rowsOf(c).single { it.isAdjustment }
        assertEquals(TxType.EXPENSE, e.type)
        assertEquals(70_000L, e.amountMinor)
    }

    @Test fun twoAdjustmentsInTheSameMinuteEachLeaveTheEnteredValue() = runTest {
        clock(11, 43, 20)
        val a = addAccount(opening = 100_000)
        clock(12, 10, 30)
        adjusted(a, OpeningBalance(120_000))
        assertEquals(120_000L, shown(a).balanceMinor)
        adjusted(a, OpeningBalance(90_000))
        assertEquals(90_000L, shown(a).balanceMinor)
        val entries = rowsOf(a).filter { it.isAdjustment }.sortedBy { it.createdAt }
        assertEquals(2, entries.size)
        assertEquals(setOf(TxType.INCOME, TxType.EXPENSE), entries.map { it.type }.toSet())
    }

    // ---- 71.3: atomic ----

    @Test fun aFailurePartWayLeavesNothingChanged() = runTest {
        clock(11, 43, 20)
        val a = addAccount(opening = 100_000)
        clock(12, 10, 30)
        val later = insertRow(a, at(9, 0, date = nextDay))
        val before = accounts.observeAccount(a).first()!!.account
        // With no settings row the entry has no currency to be written in, after the anchor was already set.
        t.db.openHelper.writableDatabase.execSQL("DELETE FROM settings")

        assertEquals(AdjustBalanceResult.Failed, accounts.adjustBalance(a, OpeningBalance(120_000)))

        assertEquals(before, accounts.observeAccount(a).first()!!.account)
        assertTrue(rowsOf(a).none { it.isAdjustment })
        assertFalse(stored(later).historyOnly)
    }

    @Test fun refusedEntriesWriteNothing() = runTest {
        clock(11, 43, 20)
        val a = addAccount(opening = 100_000)
        val before = accounts.observeAccount(a).first()!!.account
        assertEquals(
            AdjustBalanceResult.Invalid(AdjustError.AVAILABLE_CREDIT_NOT_FOR_TYPE),
            accounts.adjustBalance(a, OpeningBalance(5, isAvailableCredit = true)),
        )
        assertEquals(AdjustBalanceResult.AccountNotFound, accounts.adjustBalance("nope", OpeningBalance(5)))
        assertEquals(before, accounts.observeAccount(a).first()!!.account)
    }

    // ---- 71.6: the entered value, whatever counted ----

    @Test fun rightAfterAdjustTheAccountShowsTheEnteredValueWhateverCountedBefore() = runTest {
        clock(11, 43, 20)
        val a = addAccount(savings("A"), 100_000)
        val b = addAccount(savings("B"), 50_000)
        clock(12, 10, 30) // the new anchor will be 12:09:59.999

        val old = insertRow(a, at(11, 0), amount = 9_000) // before the old anchor
        val between = insertRow(a, at(12, 0), amount = 50) // after the old anchor, before the new one
        val thisMinute = insertRow(a, at(12, 10), amount = 100)
        val captured = insertRow(
            a, at(12, 10, 15), amount = 300, type = TxType.INCOME, source = TxSource.NOTIFICATION,
            sourceApp = "Example Pay", key = "k1#1",
        )
        val later = insertRow(a, at(9, 0, date = nextDay), amount = 200)
        val statementToday = insertRow(a, at(0, 0), amount = 400, source = TxSource.IMPORT)
        val statementLater = insertRow(a, at(0, 0, date = nextDay), amount = 500, type = TxType.INCOME, source = TxSource.IMPORT)
        val statementOld = insertRow(a, at(0, 0, date = day.minusDays(1)), amount = 600, source = TxSource.IMPORT)
        val incoming = insertRow(b, at(12, 10, 10), amount = 700, transferTo = a)
        val outgoing = insertRow(a, at(12, 10, 20), amount = 800, transferTo = b)
        val bOnly = insertRow(b, at(12, 10, 25), amount = 900)

        // A: 100_000 - 50 - 100 + 300 - 200 - 400 + 500 + 700 - 800. B: 50_000 - 700 + 800 - 900.
        assertEquals(99_950L, shown(a).balanceMinor)
        assertEquals(49_200L, shown(b).balanceMinor)

        val preview = accounts.previewAdjustment(a, OpeningBalance(77_777)) as AdjustPreviewResult.Ready
        assertEquals(99_950L, preview.plan.computedMinor)
        assertEquals(-22_173L, preview.plan.differenceMinor)
        assertEquals(TxType.EXPENSE, preview.plan.adjustmentType)
        assertEquals(7, preview.rowsBecomingHistoryOnly)
        assertEquals(99_950L, shown(a).balanceMinor) // a preview writes nothing

        val r = adjusted(a, OpeningBalance(77_777))

        assertEquals(7, r.rowsMadeHistoryOnly)
        assertEquals(77_777L, shown(a).balanceMinor)
        for (id in listOf(thisMinute, captured, later, statementToday, statementLater, outgoing)) {
            assertTrue(id, stored(id).historyOnly)
        }
        assertTrue(stored(incoming).transferHistoryOnly)
        // Rows on the other account's side are not touched.
        assertFalse(stored(incoming).historyOnly)
        assertFalse(stored(outgoing).transferHistoryOnly)
        assertFalse(stored(bOnly).historyOnly)
        assertEquals(49_200L, shown(b).balanceMinor)
        // Rows that did not count before the new anchor are left as they were.
        for (id in listOf(old, between, statementOld)) assertFalse(id, stored(id).historyOnly)

        // The anchor works as usual afterwards: a later row moves the balance, an earlier one does not.
        clock(12, 11, 10)
        t.ledger.addManual(t.draft(TxType.EXPENSE, 1_000, day, time = LocalTime.of(12, 11)).copy(accountId = a), "MYR")
        t.ledger.addManual(t.draft(TxType.EXPENSE, 5_000, day, time = LocalTime.of(12, 5)).copy(accountId = a), "MYR")
        assertEquals(76_777L, shown(a).balanceMinor)
    }

    @Test fun aRowOnTheAccountMarkedHistoryOnlyAlreadyIsNotCountedAgain() = runTest {
        clock(11, 43, 20)
        val a = addAccount(opening = 100_000)
        clock(12, 10, 30)
        insertRow(a, at(12, 10, 5), amount = 100)
        t.db.openHelper.writableDatabase.execSQL("UPDATE transactions SET history_only = 1")
        val preview = accounts.previewAdjustment(a, OpeningBalance(100_000)) as AdjustPreviewResult.Ready
        assertEquals(0, preview.rowsBecomingHistoryOnly)
    }

    // ---- 71.4: left out of totals ----

    @Test fun adjustmentsCountInNoMonthlyTotalNorTheLedgerBalance() = runTest {
        clock(11, 43, 20)
        val a = addAccount(opening = 100_000)
        t.add(TxType.INCOME, 50_000, day, time = LocalTime.of(12, 0))
        t.add(TxType.EXPENSE, 2_000, day, time = LocalTime.of(12, 5))
        clock(12, 10, 30)
        adjusted(a, OpeningBalance(130_000)) // an income entry of 30_000
        adjusted(a, OpeningBalance(10_000)) // an expense entry of 120_000

        val dec = YearMonth.of(2026, 12)
        val totals = t.ledger.monthTotals(dec).first()
        assertEquals(50_000L, totals.incomeMinor)
        assertEquals(2_000L, totals.expenseMinor)
        assertEquals(4, totals.rowCount)
        assertEquals(48_000L, t.ledger.balance().first())
        // The month list shows them; an Income or Expenses filter shows only ordinary rows.
        assertEquals(4, t.ledger.monthList(dec, null).first().size)
        assertEquals(1, t.ledger.monthList(dec, TxType.INCOME).first().size)
        assertEquals(1, t.ledger.monthList(dec, TxType.EXPENSE).first().size)
        assertTrue(t.ledger.monthList(dec, null).first().filter { it.tx.isAdjustment }.all { it.categoryName == null })
    }

    @Test fun anAdjustmentNeverMovesAnAccountBalanceEvenIfItIsDatedAfterTheAnchor() = runTest {
        clock(11, 43, 20)
        val a = addAccount(opening = 100_000)
        insertRow(a, at(13, 0), amount = 999, adjustment = true) // as if the clock had gone backwards
        insertRow(a, at(13, 1), amount = 10)
        val flows = t.db.accounts().flows().first().single().toFlow()
        assertEquals(AccountFlow(0, 10), flows)
        assertEquals(flows, t.db.accounts().flowOf(a)!!.toFlow())
        assertNull(t.db.accounts().flowOf("nope"))
        assertEquals(99_990L, shown(a).balanceMinor)
        val list = accounts.observeTransactions(a).first()
        assertEquals(listOf(true, false), list.map { it.countsInBalance }) // the plain row at 13:01, then the entry
    }

    // ---- 71.5: read-only, and deleting changes no balance ----

    @Test fun anAdjustmentEntryCannotBeEditedOrReassigned() = runTest {
        clock(11, 43, 20)
        val a = addAccount(opening = 100_000)
        clock(12, 10, 30)
        val id = adjusted(a, OpeningBalance(120_000)).adjustmentId!!
        val other = addAccount(savings("Other"))

        assertEquals(
            WriteResult.Failed,
            t.ledger.update(id, t.draft(TxType.EXPENSE, 1, day, title = "Hacked"), includeAccount = true),
        )
        assertEquals(WriteResult.Failed, t.ledger.update(id, t.draft(TxType.INCOME, 24_000, day)))
        assertEquals(AssignResult.ReadOnly, accounts.assignAccount(id, other))
        assertEquals(AssignResult.ReadOnly, accounts.assignAccount(id, null))
        val e = stored(id)
        assertEquals("Balance Adjustment", e.title)
        assertEquals(20_000L, e.amountMinor)
        assertEquals(a, e.accountId)
    }

    @Test fun deletingAnAdjustmentEntryChangesNoBalance() = runTest {
        clock(11, 43, 20)
        val a = addAccount(opening = 100_000)
        clock(12, 10, 30)
        val id = adjusted(a, OpeningBalance(120_000)).adjustmentId!!
        val anchorBefore = accounts.observeAccount(a).first()!!.account

        assertEquals(WriteResult.Success, t.ledger.delete(id))

        assertNull(t.ledger.byId(id))
        assertEquals(anchorBefore, accounts.observeAccount(a).first()!!.account)
        assertEquals(120_000L, shown(a).balanceMinor)
        assertEquals(0L, t.ledger.balance().first())
    }

    // ---- never a duplicate, never a prefill ----

    @Test fun importNeverTakesAnAdjustmentForADuplicate() = runTest {
        insertRow(null, at(0, 0), amount = 1_250, title = "Balance Adjustment", adjustment = true)
        val ordinary = insertRow(null, at(0, 0), amount = 1_250, title = "Cafe")
        val found = ImportRepository(t.db, t.time).storedEntries(day..day)
        assertEquals(listOf(ordinary), found.map { it.id })
    }

    @Test fun captureNeverTakesAnAdjustmentForTheSamePayment() = runTest {
        val pkg = "pay.example.app"
        val settings = SettingsRepository(t.db)
        settings.setCaptureEnabled(true)
        settings.setCaptureApps(listOf(pkg))
        val processor = CaptureProcessor(t.db, settings, t.time)
        val posted = at(11, 40).atZone(t.time.zone()).toInstant()
        val n = IncomingNotification(
            pkg, "Example Pay", "0|pay.example.app|1|null|10001", 1_000L, posted, "Pay", "Payment of RM 12.50 succeeded",
        )
        // An entry shaped exactly like the payment: same app, amount, time, title, and notification identity.
        val entry = insertRow(
            null, at(11, 40), amount = 1_250, source = TxSource.NOTIFICATION, sourceApp = "Example Pay",
            key = n.identity, title = "Example Pay", adjustment = true,
        )

        assertEquals(CaptureResult.Inserted, processor.process(n))

        val rows = t.ledger.monthList(YearMonth.of(2026, 12), null).first().map { it.tx }
        assertEquals(2, rows.size)
        assertEquals(1_250L, stored(entry).amountMinor)
        assertTrue(stored(entry).isAdjustment)
    }

    @Test fun aNewestAdjustmentIsNotUsedAsAnExampleAmount() = runTest {
        t.add(TxType.EXPENSE, 4_210, day, time = LocalTime.of(10, 0))
        insertRow(null, at(12, 0), amount = 99_999, adjustment = true)
        assertEquals(4_210L, t.ledger.latestAmount())
    }
}
