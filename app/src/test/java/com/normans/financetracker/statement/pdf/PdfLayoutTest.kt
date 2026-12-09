package com.normans.financetracker.statement.pdf

import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.ImportPlanner
import com.normans.financetracker.statement.SourceHash
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PdfLayoutTest {
    private val ctx = PdfParseContext("statement_mar.pdf", CurrencyCatalog.get("MYR"), LocalDate.of(2026, 12, 9), DateOrder.DMY)
    private val pages = MaybankFixture.pageTexts()

    @Test fun maybankStatementsPickTheMaybankLayout() {
        assertTrue(MaybankSavingsLayout.matches(pages))
        assertFalse(MaybankSavingsLayout.matches(listOf("Some Other Bank\n01/03/2026 Coffee 4.50 DR 95.50")))
    }

    @Test fun everyRowIsFoundIncludingGluedLinesAndPageBreaks() {
        val s = PdfStatementParser.parse(pages, ctx)
        assertEquals(MaybankFixture.rows.size, s.rows.size)
        assertEquals(0, s.unreadable)
        assertEquals(MaybankFixture.rows.map { it.expectedTitle }, s.rows.map { it.description })
    }

    @Test fun trailingSignGivesTheType() {
        val s = PdfStatementParser.parse(pages, ctx)
        assertEquals(MaybankFixture.rows.map { if (it.sign == '+') TxType.INCOME else TxType.EXPENSE }, s.rows.map { it.type })
        assertEquals(215_000L, s.rows.first { it.description == "JABATAN CONTOH" }.amountMinor)
        assertEquals(LocalDate.of(2026, 3, 2), s.rows.first().date)
    }

    @Test fun parsedSumsMatchTheStatementTotals() {
        val s = PdfStatementParser.parse(pages, ctx)
        val totals = MaybankSavingsLayout.statementTotals(pages, 2)
        val credit = s.rows.filter { it.type == TxType.INCOME }.sumOf { it.amountMinor }
        val debit = s.rows.filter { it.type == TxType.EXPENSE }.sumOf { it.amountMinor }
        assertEquals(totals.totalCredit, credit)
        assertEquals(totals.totalDebit, debit)
        assertEquals(totals.ending, totals.beginning!! + credit - debit)
    }

    @Test fun balancesAndTotalsNeverBecomeRows() {
        val s = PdfStatementParser.parse(pages, ctx)
        assertTrue(s.rows.none { it.description.contains("BALANCE") || it.description.contains("TOTAL") })
    }

    @Test fun reparsingGivesTheSameHashesSoAReimportIsAllDuplicates() {
        val first = PdfStatementParser.parse(pages, ctx)
        val again = PdfStatementParser.parse(MaybankFixture.pageTexts(), ctx)
        assertEquals(SourceHash.all(first.rows), SourceHash.all(again.rows))
        val stored = first.rows.zip(SourceHash.all(first.rows)).mapIndexed { i, (r, h) ->
            com.normans.financetracker.data.db.StoredEntryRow("s$i", r.description, r.date, r.amountMinor, h)
        }
        assertTrue(ImportPlanner.plan(again, stored).allDuplicates)
    }

    @Test fun aDatedLineThatIsNotATransactionIsCountedUnreadable() {
        val broken = pages.toMutableList()
        broken[0] = broken[0].replace("BEGINNING BALANCE", "03/03/26 SOMETHING WITHOUT AMOUNTS\nBEGINNING BALANCE")
        val s = PdfStatementParser.parse(broken, ctx)
        assertEquals(1, s.unreadable)
        assertEquals(MaybankFixture.rows.size, s.rows.size)
    }

    @Test fun titleRulesOnTheirOwn() {
        assertEquals("AHMAD BIN ALI · Rent", MaybankSavingsLayout.title("IBK FUND TFR FR A/C", listOf("AHMAD BIN ALI *", "Rent", "MBB CT")))
        assertEquals("SALE DEBIT · SEREMBAN", MaybankSavingsLayout.title("SALE DEBIT", listOf("SEREMBAN, MY", "SALE DEBIT")))
        assertEquals("AMANAH CONTOH", MaybankSavingsLayout.title("PYT FR AMANAH", listOf("AMANAH CONTOH", "FMG00012345678", "PYT FR AMANAH*")))
        // A merchant with a few digits (fewer than 6) is a name, not a reference.
        assertEquals("2744-7-ELEVEN-CONTOH", MaybankSavingsLayout.title("SALE DEBIT", listOf("2744-7-ELEVEN-CONTOH*", "SELANGOR, MY")))
    }

    // --- Generic layout for other banks ---

    private val generic = PdfParseContext("other.pdf", CurrencyCatalog.get("MYR"), LocalDate.of(2026, 12, 9), DateOrder.DMY)

    @Test fun genericLayoutReadsMarkersAndRunningBalance() {
        val text = """
            Other Bank Statement   Statement date 31/03/2026
            Date Description Amount Balance
            01/03/2026 Opening balance 1,000.00
            02/03/2026 Coffee shop 4.50 DR 995.50
            03/03/2026 Salary 2,000.00 CR 2,995.50
            04/03/2026 Card payment (100.00) 2,895.50
            05/03/2026 Transfer in 50.00 2,945.50
            06/03/2026 Book store 20.00 2,925.50
            07/03/2026 Mystery 10.00 2,925.50
            08/03/2026 Zero line 0.00 CR 2,925.50
            Total 2,050.00
        """.trimIndent()
        val s = GenericLineLayout.parse(listOf(text), generic)
        assertEquals(listOf("Coffee shop", "Salary", "Card payment", "Transfer in", "Book store"), s.rows.map { it.description })
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME, TxType.EXPENSE, TxType.INCOME, TxType.EXPENSE), s.rows.map { it.type })
        // "Opening balance" has one money token and no direction; "Mystery" does not match the balance change.
        assertEquals(2, s.unreadable)
    }

    @Test fun genericLayoutInfersTheYearAcrossNewYear() {
        val text = """
            Statement date 05/01/2027
            28/12 Hotel 100.00 DR 900.00
            02/01 Refund 10.00 CR 910.00
        """.trimIndent()
        val s = GenericLineLayout.parse(listOf(text), generic)
        assertEquals(listOf(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 2)), s.rows.map { it.date })
    }

    @Test fun nonMaybankTextFallsThroughToTheGenericLayout() {
        val s = PdfStatementParser.parse(listOf("01/03/2026 Coffee 4.50 DR 95.50"), generic)
        assertEquals(listOf("Coffee"), s.rows.map { it.description })
    }
}
