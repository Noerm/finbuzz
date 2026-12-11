package com.normans.financetracker.statement.pdf

import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.data.db.StoredEntryRow
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.ImportPlanner
import com.normans.financetracker.statement.SourceHash
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Maybank credit card statements (reported 2026-12-11: only the two CR rows were imported). */
class MaybankCardLayoutTest {
    // MDY on purpose: card statements are always day/month, whatever the phone's locale.
    private val ctx = PdfParseContext("card_nov.pdf", CurrencyCatalog.get("MYR"), LocalDate.of(2026, 12, 11), DateOrder.MDY)
    private val pages = MaybankCardFixture.pageTexts()

    @Test fun cardStatementsPickTheCardLayout() {
        assertTrue(MaybankCardLayout.matches(pages))
        assertFalse(MaybankSavingsLayout.matches(pages))
        assertFalse(MaybankCardLayout.matches(MaybankFixture.pageTexts()))
        assertEquals(MaybankCardLayout, PdfStatementParser.layouts.first { it.matches(pages) })
    }

    @Test fun everyChargeAndCreditIsFound() {
        val s = PdfStatementParser.parse(pages, ctx)
        assertEquals(MaybankCardFixture.rows.size, s.rows.size)
        assertEquals(MaybankCardFixture.rows.map { it.expectedTitle }, s.rows.map { it.description })
        assertEquals(MaybankCardFixture.rows.map { if (it.credit) TxType.INCOME else TxType.EXPENSE }, s.rows.map { it.type })
        assertEquals(124_590L, s.rows[1].amountMinor)
    }

    @Test fun theProfitRateNoticeIsCountedUnreadable() {
        val s = PdfStatementParser.parse(pages, ctx)
        assertEquals(1, s.unreadable)
        assertTrue(s.rows.none { it.description.contains("PROFIT") })
    }

    @Test fun rowsUseTheTransactionDateNotThePostingDate() {
        val s = PdfStatementParser.parse(pages, ctx)
        val cashBack = s.rows.single { it.description == "CASH BACK" }
        assertEquals(LocalDate.of(2026, 10, 31), cashBack.date) // posted 01/11, transacted 31/10
        assertEquals(LocalDate.of(2026, 10, 9), s.rows.first().date)
    }

    @Test fun yearsComeFromTheStatementDateAcrossNewYear() {
        val rows = listOf(
            MaybankCardFixture.Row("29/12", "28/12", "KEDAI CONTOH SP IPOH MY", "10.00", false, "KEDAI CONTOH SP IPOH"),
            MaybankCardFixture.Row("03/01", "02/01", "KEDAI LAIN SP IPOH MY", "20.00", false, "KEDAI LAIN SP IPOH"),
        )
        val january = MaybankCardFixture.pageTexts(statementDate = "08 JAN 27", rowsOverride = rows, rateLine = false)
        val s = PdfStatementParser.parse(january, ctx.copy(today = LocalDate.of(2027, 6, 1)))
        assertEquals(listOf(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 2)), s.rows.map { it.date })
    }

    @Test fun parsedSumsMatchTheStatementTotals() {
        val s = PdfStatementParser.parse(pages, ctx)
        val totals = MaybankCardLayout.statementTotals(pages, 2)
        val credit = s.rows.filter { it.type == TxType.INCOME }.sumOf { it.amountMinor }
        val debit = s.rows.filter { it.type == TxType.EXPENSE }.sumOf { it.amountMinor }
        assertEquals(totals.totalCredit, credit)
        assertEquals(totals.totalDebit, debit)
        assertEquals(totals.subTotal, totals.previous!! + debit - credit)
    }

    @Test fun zeroAmountRowsAreDroppedWithoutBeingCounted() {
        val rows = MaybankCardFixture.rows + MaybankCardFixture.Row("07/11", "07/11", "ADJUSTMENT", "0.00", false, "ADJUSTMENT")
        val s = PdfStatementParser.parse(MaybankCardFixture.pageTexts(rowsOverride = rows), ctx)
        assertEquals(MaybankCardFixture.rows.size, s.rows.size)
        assertEquals(1, s.unreadable) // still only the profit rate notice
    }

    @Test fun reparsingGivesTheSameHashesSoAReimportIsAllDuplicates() {
        val first = PdfStatementParser.parse(pages, ctx)
        val again = PdfStatementParser.parse(MaybankCardFixture.pageTexts(), ctx)
        assertEquals(SourceHash.all(first.rows), SourceHash.all(again.rows))
        val stored = first.rows.zip(SourceHash.all(first.rows)).mapIndexed { i, (r, h) ->
            StoredEntryRow("s$i", r.description, r.date, r.amountMinor, h)
        }
        assertTrue(ImportPlanner.plan(again, stored).allDuplicates)
    }

    @Test fun genericLayoutNoLongerPutsASecondDateInTheTitle() {
        val s = GenericLineLayout.parse(listOf("01/11 31/10 CASH BACK 8.34CR"), ctx.copy(dateOrder = DateOrder.DMY))
        assertEquals(listOf("CASH BACK"), s.rows.map { it.description })
    }
}
