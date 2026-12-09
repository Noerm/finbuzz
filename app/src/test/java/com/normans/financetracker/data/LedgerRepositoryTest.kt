package com.normans.financetracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/** Balance and month totals (agents/kiro.md test list; PRD §8.1). */
@RunWith(AndroidJUnit4::class)
class LedgerRepositoryTest {
    private val t = TestDb()
    private val ledger = t.ledger
    private val nov = YearMonth.of(2026, 11)
    private val dec = YearMonth.of(2026, 12)

    @After fun close() = t.close()

    @Test fun balanceIsAllTimeIncomeMinusAllTimeExpenses() = runTest {
        t.add(TxType.INCOME, 300_000, LocalDate.of(2026, 10, 25))
        t.add(TxType.EXPENSE, 4_210, LocalDate.of(2026, 11, 3))
        t.add(TxType.EXPENSE, 320, LocalDate.of(2026, 12, 8))
        t.add(TxType.INCOME, 80_000, LocalDate.of(2027, 1, 2)) // future month still counts
        assertEquals(300_000L - 4_210 - 320 + 80_000, ledger.balance().first())
    }

    @Test fun balanceCanBeNegative() = runTest {
        t.add(TxType.INCOME, 1_000, LocalDate.of(2026, 12, 1))
        t.add(TxType.EXPENSE, 13_000, LocalDate.of(2026, 12, 2))
        assertEquals(-12_000L, ledger.balance().first())
    }

    @Test fun monthTotalsCountOnlyThatMonthIncludingItsFirstAndLastDay() = runTest {
        t.add(TxType.INCOME, 1, LocalDate.of(2026, 11, 30), time = LocalTime.of(23, 59))
        t.add(TxType.INCOME, 10, LocalDate.of(2026, 12, 1), time = LocalTime.of(0, 0))
        t.add(TxType.EXPENSE, 100, LocalDate.of(2026, 12, 15))
        t.add(TxType.EXPENSE, 1_000, LocalDate.of(2026, 12, 31), time = LocalTime.of(23, 59))
        t.add(TxType.EXPENSE, 10_000, LocalDate.of(2027, 1, 1), time = LocalTime.of(0, 0))

        val totals = ledger.monthTotals(dec).first()
        assertEquals(3, totals.rowCount)
        assertEquals(10L, totals.incomeMinor)
        assertEquals(1_100L, totals.expenseMinor)
        assertEquals(1L, ledger.monthTotals(nov).first().incomeMinor)
    }

    @Test fun switchingMonthChangesTotalsButNotTheBalance() = runTest {
        t.add(TxType.INCOME, 50_000, LocalDate.of(2026, 11, 5))
        t.add(TxType.EXPENSE, 2_000, LocalDate.of(2026, 12, 5))
        val balance = ledger.balance().first()
        assertEquals(50_000L, ledger.monthTotals(nov).first().incomeMinor)
        assertEquals(0L, ledger.monthTotals(dec).first().incomeMinor)
        assertEquals(balance, ledger.balance().first())
    }

    @Test fun emptyMonthHasZeroTotals() = runTest {
        t.add(TxType.INCOME, 50_000, LocalDate.of(2026, 11, 5))
        val totals = ledger.monthTotals(YearMonth.of(2027, 3)).first()
        assertEquals(0, totals.rowCount)
        assertEquals(0L, totals.incomeMinor)
        assertEquals(0L, totals.expenseMinor)
    }

    @Test fun monthListIsNewestFirstAndFilterOnlyNarrowsTheList() = runTest {
        t.add(TxType.EXPENSE, 320, LocalDate.of(2026, 12, 7), "Transit", LocalTime.of(8, 0))
        t.add(TxType.INCOME, 80_000, LocalDate.of(2026, 12, 7), "Salary", LocalTime.of(9, 0))
        t.add(TxType.EXPENSE, 4_210, LocalDate.of(2026, 12, 8), "Grocery", LocalTime.of(18, 42))

        assertEquals(listOf("Grocery", "Salary", "Transit"), ledger.monthList(dec, null).first().map { it.tx.title })
        assertEquals(listOf("Salary"), ledger.monthList(dec, TxType.INCOME).first().map { it.tx.title })
        assertEquals(listOf("Grocery", "Transit"), ledger.monthList(dec, TxType.EXPENSE).first().map { it.tx.title })
        // Totals are the full month whatever the filter.
        val totals = ledger.monthTotals(dec).first()
        assertEquals(80_000L, totals.incomeMinor)
        assertEquals(4_530L, totals.expenseMinor)
    }

    @Test fun savedRowCarriesCurrencySourceAndOccurrence() = runTest {
        val row = t.add(TxType.EXPENSE, 4_210, LocalDate.of(2026, 12, 8), "Grocery", LocalTime.of(18, 42))
        val stored = ledger.byId(row.id)!!
        assertEquals("MYR", stored.currencyCode)
        assertEquals(TxSource.MANUAL, stored.source)
        assertEquals(480, stored.utcOffsetMinutes)
        assertEquals(LocalDate.of(2026, 12, 8), stored.localDate)
    }

    @Test fun deletingTheOnlyTransactionReturnsBalanceToZeroAndEmptiesTheMonth() = runTest {
        val row = t.add(TxType.EXPENSE, 4_210, LocalDate.of(2026, 12, 8))
        assertEquals(WriteResult.Success, ledger.delete(row.id))
        assertEquals(0L, ledger.balance().first())
        assertEquals(0, ledger.monthTotals(dec).first().rowCount)
        assertTrue(ledger.monthList(dec, null).first().isEmpty())
        assertFalse(ledger.hasAny().first())
    }

    @Test fun editMovingARowToAnotherMonthUpdatesBothMonths() = runTest {
        val row = t.add(TxType.EXPENSE, 4_210, LocalDate.of(2026, 12, 8), "Grocery")
        val result = ledger.update(row.id, t.draft(TxType.EXPENSE, 5_000, LocalDate.of(2026, 11, 20), "Grocery"))
        assertEquals(WriteResult.Success, result)
        assertEquals(0L, ledger.monthTotals(dec).first().expenseMinor)
        assertEquals(5_000L, ledger.monthTotals(nov).first().expenseMinor)
        assertEquals(TxSource.MANUAL, ledger.byId(row.id)!!.source)
    }

    @Test fun deletingAMissingRowFailsWithoutSideEffects() = runTest {
        t.add(TxType.INCOME, 100, LocalDate.of(2026, 12, 1))
        assertEquals(WriteResult.Failed, ledger.delete("missing"))
        assertEquals(100L, ledger.balance().first())
    }

    @Test fun fullStorageReportsStorageFullAndLeavesTheDatabaseUnchanged() = runTest {
        val sqlite = t.db.openHelper.writableDatabase
        val pages = sqlite.query("PRAGMA page_count").use { it.moveToFirst(); it.getLong(0) }
        sqlite.query("PRAGMA max_page_count = ${pages + 2}").use { it.moveToFirst() }

        val bigNote = "x".repeat(2_000)
        var lastGood = 0
        var result: WriteResult = WriteResult.Success
        while (result == WriteResult.Success && lastGood < 1_000) {
            result = ledger.addManual(t.draft(TxType.EXPENSE, 100, LocalDate.of(2026, 12, 1), note = bigNote), "MYR").first
            if (result == WriteResult.Success) lastGood++
        }

        assertEquals(WriteResult.StorageFull, result)
        assertEquals(lastGood, t.db.transactions().count())
        assertEquals(-100L * lastGood, ledger.balance().first())
    }
}
