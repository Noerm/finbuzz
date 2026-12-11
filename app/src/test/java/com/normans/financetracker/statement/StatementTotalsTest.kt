package com.normans.financetracker.statement

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.pdf.PdfExtraction
import com.normans.financetracker.statement.pdf.PdfTextExtractor
import com.normans.financetracker.statement.pdf.PositionedPdf
import com.normans.financetracker.statement.pdf.PositionedPdf.Align
import com.normans.financetracker.statement.pdf.PositionedPdf.Cell
import com.normans.financetracker.statement.pdf.PositionedPdf.Line
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Task 6.7: the totals check, and the statement date that anchors year-less dates (invented data). */
@RunWith(AndroidJUnit4::class)
class StatementTotalsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val day = LocalDate.of(2026, 11, 2)

    private fun row(type: TxType, minor: Long) = ParsedRow(day, type, minor, "ROW")
    private val rows = listOf(row(TxType.EXPENSE, 1_250), row(TxType.EXPENSE, 8_820), row(TxType.INCOME, 300_000))

    private fun printed(lines: List<Line>, card: Boolean = false): PrintedTotals = runBlocking {
        val doc = (PdfTextExtractor.extract(context, PositionedPdf.build(context, listOf(lines)), null) as PdfExtraction.Pages).document
        StatementTotals.find(doc, 2, card)
    }

    @Test fun totalsThatAddUpMatch() {
        val p = PrintedTotals(debit = 10_070, credit = 300_000, opening = 100_000, closing = 389_930)
        assertEquals(TotalsCheck.Matches, StatementTotals.check(p, rows))
    }

    @Test fun aMissingRowShowsTheSizeOfTheDifference() {
        // The statement printed one more debit of 45.00 than was read.
        val p = PrintedTotals(debit = 14_570, credit = 300_000, opening = 100_000, closing = 385_430)
        assertEquals(TotalsCheck.Mismatch(4_500), StatementTotals.check(p, rows))
    }

    @Test fun aCardBalanceIsMoneyOwedSoChargesRaiseIt() {
        val card = listOf(row(TxType.EXPENSE, 21_730), row(TxType.INCOME, 50_500))
        // Owed 500.00 before, 212.30 after: down by the credits less the charges.
        assertEquals(TotalsCheck.Matches, StatementTotals.check(PrintedTotals(opening = 50_000, closing = 21_230), card))
    }

    @Test fun noPrintedTotalsShowNothing() {
        assertNull(StatementTotals.check(PrintedTotals(), rows))
        assertNull(StatementTotals.check(PrintedTotals(opening = 100_000), rows))
    }

    @Test fun labelsAreFoundBesideOrUnderTheirFiguresInEnglishAndMalay() {
        val lines = listOf(
            Line(100f, listOf(Cell(40f, "Baki Awal / Opening Balance"), Cell(300f, "1,000.00", Align.RIGHT))),
            // A summary box: names on one line, figures under them.
            Line(130f, listOf(Cell(40f, "Jumlah Debit"), Cell(200f, "Jumlah Kredit"), Cell(360f, "Baki Akhir"))),
            Line(141f, listOf(Cell(40f, "100.70"), Cell(200f, "3,000.00"), Cell(360f, "3,899.30"))),
        )
        assertEquals(PrintedTotals(debit = 10_070, credit = 300_000, opening = 100_000, closing = 389_930), printed(lines))
    }

    @Test fun aCardBalanceInCreditIsNegative() {
        val lines = listOf(
            Line(100f, listOf(Cell(40f, "Previous Balance"), Cell(300f, "500.00", Align.RIGHT))),
            Line(111f, listOf(Cell(40f, "New Balance"), Cell(300f, "20.00CR", Align.RIGHT))),
        )
        val p = printed(lines, card = true)
        assertEquals(PrintedTotals(opening = 50_000, closing = -2_000), p)
        // A payment of 520.00 took the card from owing 500.00 to 20.00 in credit.
        assertEquals(TotalsCheck.Matches, StatementTotals.check(p, listOf(row(TxType.INCOME, 52_000))))
    }

    @Test fun theStatementDateAnchorsTheYearAndOtherwiseTheLatestFullDate() {
        val text = "CONTOH BANK\nStatement Date/\nTarikh Penyata Payment Due Date\n08 NOV 26 28 NOV 26\n"
        assertEquals(LocalDate.of(2026, 11, 8), StatementDates.anchor(text, DateOrder.DMY))
        assertEquals(LocalDate.of(2026, 3, 31), StatementDates.anchor("TARIKH PENYATA\n: 31/03/26", DateOrder.DMY))
        assertEquals(LocalDate.of(2026, 11, 28), StatementDates.anchor("Printed 01/11/2026, due 28/11/2026", DateOrder.DMY))
        assertNull(StatementDates.anchor("no dates here 12.50", DateOrder.DMY))
    }

    @Test fun theStatementsOtherDatesSettleDayFirstOrMonthFirst() {
        assertEquals(DateOrder.DMY, StatementDates.order("Statement Date: 30/11/2026\n02/11/2026 COFFEE 12.50"))
        assertEquals(DateOrder.MDY, StatementDates.order("Statement Date: 11/30/2026\n11/02/2026 COFFEE 12.50"))
        assertNull(StatementDates.order("02/11/2026 COFFEE 12.50"))
    }
}
