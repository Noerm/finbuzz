package com.normans.financetracker.statement.pdf

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.AmountColumns
import com.normans.financetracker.statement.ColumnImport
import com.normans.financetracker.statement.ColumnSource
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.ImportPlanner
import com.normans.financetracker.statement.ParsedStatement
import com.normans.financetracker.statement.StatementTotals
import com.normans.financetracker.statement.TotalsCheck
import com.normans.financetracker.statement.pdf.PositionedPdf.Line
import com.normans.financetracker.statement.pdf.TableFixtures.Expected
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Task 6.3 and 6.8: the table reader and the reader order, on synthetic positioned statements. */
@RunWith(AndroidJUnit4::class)
class PdfTableReaderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val myr = CurrencyCatalog.get("MYR")
    private val today = LocalDate.of(2026, 12, 11)
    private val ctx = PdfParseContext("statement.pdf", myr, today, DateOrder.DMY)

    private fun document(pages: List<List<Line>>): PdfDocumentText = document(PositionedPdf.build(context, pages))

    private fun document(bytes: ByteArray): PdfDocumentText = runBlocking {
        (PdfTextExtractor.extract(context, bytes, null) as PdfExtraction.Pages).document
    }

    private fun table(doc: PdfDocumentText): PdfReading.Table = PdfReaders.read(doc, ctx) as PdfReading.Table

    /** Detection and parsing as the import does them when no Match columns is needed. */
    private fun parse(source: ColumnSource): ParsedStatement {
        val mapping = ColumnImport.automatic(source, ColumnImport.detect(source, DateOrder.DMY))
            ?: throw AssertionError("columns or direction not settled for ${source.table.header}")
        return ColumnImport.parse(source, mapping, "statement.pdf", myr, '.', today)
    }

    private fun assertRows(expected: List<Expected>, s: ParsedStatement) {
        assertEquals(expected.map { it.title }, s.rows.map { it.description })
        assertEquals(expected.map { LocalDate.parse(it.date) }, s.rows.map { it.date })
        assertEquals(expected.map { it.amount }, s.rows.map { it.amountMinor })
        assertEquals(expected.map { if (it.income) TxType.INCOME else TxType.EXPENSE }, s.rows.map { it.type })
    }

    private fun totals(doc: PdfDocumentText, s: ParsedStatement, card: Boolean = false) =
        StatementTotals.check(StatementTotals.find(doc, 2, card), s.rows)

    @Test fun savingsTableWithDebitCreditAndBalanceColumnsAcrossTwoPages() {
        val doc = document(TableFixtures.savings())
        val t = table(doc)
        assertEquals(listOf("Date", "Description", "Debit", "Credit", "Balance"), t.read.table.header)
        assertEquals("1,000.00", t.read.table.openingBalance)
        assertEquals("the rate notice has a date and no amount", 1, t.read.unreadable)
        val s = parse(t.source)
        assertRows(TableFixtures.savingsExpected, s)
        assertEquals(1, s.unreadable)
        assertEquals(TableFixtures.savingsExpected.size + 1, s.dataLines)
        assertEquals(TotalsCheck.Matches, totals(doc, s))
    }

    @Test fun malayHeadingsLeftAlignedOverRightAlignedFiguresWithOneSignedColumn() {
        val doc = document(TableFixtures.malaySigned())
        val t = table(doc)
        assertEquals(listOf("Tarikh", "Keterangan", "Amaun (RM)", "Baki (RM)"), t.read.table.header)
        val d = ColumnImport.detect(t.source, DateOrder.DMY)
        // Only minus signs appear, so unmarked amounts are money in (Requirement 61.4).
        assertEquals(AmountColumns.Signed(2), ColumnImport.automatic(t.source, d)!!.amounts)
        assertRows(TableFixtures.malayExpected, parse(t.source))
    }

    @Test fun twoLineBilingualHeadingsWithUnmarkedAmountsUseTheBalance() {
        val doc = document(TableFixtures.bilingualBalance())
        val t = table(doc)
        assertEquals(listOf("Transaction Date", "Description / Butiran", "Amount / Amaun", "Balance / Baki"), t.read.table.header)
        assertEquals("1,200.00", t.read.table.openingBalance)
        val d = ColumnImport.detect(t.source, DateOrder.DMY)
        assertEquals(AmountColumns.Balance(2, 3), ColumnImport.automatic(t.source, d)!!.amounts)
        val s = parse(t.source)
        // "02 Sep" has no year: it comes from the statement date, 30 Sep 2026 (Requirement 60.7).
        assertRows(TableFixtures.bilingualExpected, s)
        assertEquals(TotalsCheck.Matches, totals(doc, s))
    }

    @Test fun cardStatementUsesTheTransactionDateAndCrMarksCredits() {
        val doc = document(TableFixtures.card())
        val t = table(doc)
        assertTrue(t.source.card)
        assertEquals(
            listOf("Posting Date / Tarikh Pos", "Transaction Date / Tarikh Transaksi", "Transaction Description / Huraian Transaksi", "Amount (RM) / Amaun (RM)"),
            t.read.table.header,
        )
        val d = ColumnImport.detect(t.source, DateOrder.DMY)
        assertEquals(1, d.date) // transaction date over posting date (Requirement 60.6)
        assertEquals(AmountColumns.ChargesUnlessCredit(3), ColumnImport.automatic(t.source, d)!!.amounts)
        val s = parse(t.source)
        assertRows(TableFixtures.cardExpected, s)
        assertEquals(0, s.unreadable)
        assertEquals(TotalsCheck.Matches, totals(doc, s, card = true))
    }

    @Test fun centredNamesNewestFirstAndAnOpeningBalanceBelowTheRows() {
        val doc = document(TableFixtures.centredNewestFirst())
        val t = table(doc)
        assertEquals("1,250.00", t.read.table.openingBalance)
        val s = parse(t.source)
        assertRows(TableFixtures.centredExpected, s)
        // An opening balance alone is nothing to compare, so the Preview shows no totals line (Requirement 64.5).
        assertNull(totals(doc, s))
    }

    /** Reported 2026-12-11: a card statement with boxed cells read as one credit and 18 unreadable lines. */
    @Test fun boxedCardStatementWithCentredHeadingsAndTwoCards() {
        val doc = document(AllianceStyleFixture.pages())
        val reading = PdfReaders.read(doc, ctx)
        assertTrue("read as ${reading::class.simpleName}", reading is PdfReading.Table)
        val t = reading as PdfReading.Table
        val s = parse(t.source)
        assertEquals(AllianceStyleFixture.expected.map { it.title }, s.rows.map { it.description })
        assertEquals(AllianceStyleFixture.expected.map { LocalDate.parse(it.date) }, s.rows.map { it.date })
        assertEquals(AllianceStyleFixture.expected.map { it.amount }, s.rows.map { it.amountMinor })
        assertEquals(AllianceStyleFixture.expected.map { if (it.income) TxType.INCOME else TxType.EXPENSE }, s.rows.map { it.type })
        assertEquals(0, s.unreadable)
    }

    @Test fun theLineReaderTreatsUnmarkedCardAmountsAsChargesAndCrAsCredits() {
        val lines = listOf(
            "Statement of Credit Card Account",
            "27/10/26 27/10/26 FPX PAYMENT- THANK YOU 500.00 CR",
            "14/10/26 15/10/26 KEDAI CONTOH SEPANG MYS 23.00",
            "15/10/26 17/10/26 KEDAI LAIN PUTRAJAYA MYS 20.00",
        )
        val s = GenericLineLayout.parse(listOf(lines.joinToString("\n")), ctx)
        assertEquals(listOf(TxType.INCOME, TxType.EXPENSE, TxType.EXPENSE), s.rows.map { it.type })
        assertEquals(0, s.unreadable)
        // Without the card wording the same lines still have no direction: counted, never guessed.
        val plain = GenericLineLayout.parse(listOf(lines.drop(1).joinToString("\n")), ctx)
        assertEquals(listOf(TxType.INCOME), plain.rows.map { it.type })
        assertEquals(2, plain.unreadable)
    }

    @Test fun aStatementWithoutAHeadingFallsBackToTheLineReader() {
        val doc = document(TableFixtures.noHeading())
        assertNull(PdfTableReader.read(doc.words))
        val s = (PdfReaders.read(doc, ctx) as PdfReading.Rows).statement
        assertEquals(listOf("COFFEE CONTOH", "SALARY CONTOH"), s.rows.map { it.description })
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME), s.rows.map { it.type })
    }

    @Test fun anUnsettledDirectionLeavesTheChoiceToMatchColumns() {
        val t = table(document(TableFixtures.unsettled()))
        val d = ColumnImport.detect(t.source, DateOrder.DMY)
        assertEquals(listOf(0, 1, 2), listOf(d.date, d.description, d.signedAmount))
        assertNull(ColumnImport.automatic(t.source, d))
    }

    @Test fun maybankLookingFileWithNoRowsReachesTheTableReader() {
        val doc = document(TableFixtures.maybankLooking())
        assertTrue(MaybankSavingsLayout.matches(doc.pages))
        assertTrue(MaybankSavingsLayout.parse(doc.pages, ctx).rows.isEmpty())
        assertRows(TableFixtures.maybankLookingExpected, parse(table(doc).source))
    }

    @Test fun maybankStatementsStillUseTheirOwnReaders() {
        val savings = PdfReaders.read(document(PdfFixtures.textPdf(context, MaybankFixture.pageTexts())), ctx) as PdfReading.Rows
        assertEquals(MaybankFixture.rows.map { it.expectedTitle }, savings.statement.rows.map { it.description })
        val card = PdfReaders.read(document(PdfFixtures.textPdf(context, MaybankCardFixture.pageTexts())), ctx) as PdfReading.Rows
        assertEquals(MaybankCardFixture.rows.map { it.expectedTitle }, card.statement.rows.map { it.description })
    }

    @Test fun fiveHundredRowPdfReachesThePreviewWithinFiveSeconds() {
        val bytes = PositionedPdf.build(context, TableFixtures.large(500))
        val began = System.nanoTime()
        val doc = runBlocking { (PdfTextExtractor.extract(context, bytes, null) as PdfExtraction.Pages).document }
        val t = table(doc)
        val s = parse(t.source)
        val plan = ImportPlanner.plan(s, emptyList())
        val ms = (System.nanoTime() - began) / 1_000_000
        assertEquals(500, plan.rows.size)
        assertEquals(0, s.unreadable)
        assertTrue("took $ms ms", ms < 5_000)
    }
}
