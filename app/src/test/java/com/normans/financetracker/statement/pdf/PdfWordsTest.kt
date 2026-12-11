package com.normans.financetracker.statement.pdf

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.statement.pdf.PositionedPdf.Align
import com.normans.financetracker.statement.pdf.PositionedPdf.Cell
import com.normans.financetracker.statement.pdf.PositionedPdf.Line
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Task 6.1: word positions from PDFBox, grouped into lines and phrases (invented data only). */
@RunWith(AndroidJUnit4::class)
class PdfWordsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun words(pages: List<List<Line>>): List<List<PdfWord>> = runBlocking {
        (PdfTextExtractor.extract(context, PositionedPdf.build(context, pages), null) as PdfExtraction.Pages).words
    }

    private fun near(expected: Float, actual: Float) = assertTrue("expected $expected, was $actual", abs(expected - actual) < 0.6f)

    @Test fun wordsLandInTheirLinesInLeftToRightOrder() {
        val page = listOf(
            Line(100f, listOf(Cell(40f, "01/11/2026"), Cell(110f, "KEDAI CONTOH"), Cell(400f, "12.50", Align.RIGHT), Cell(500f, "1,000.00", Align.RIGHT))),
            // Drawn right to left: extraction still reads the line left to right.
            Line(111f, listOf(Cell(500f, "987.50", Align.RIGHT), Cell(110f, "SECOND LINE"), Cell(40f, "02/11/2026"))),
            Line(122f, listOf(Cell(110f, "continued text"))),
        )
        val lines = PdfLines.group(words(listOf(page)).single())
        assertEquals(3, lines.size)
        assertEquals("01/11/2026 KEDAI CONTOH 12.50 1,000.00", lines[0].text)
        assertEquals("02/11/2026 SECOND LINE 987.50", lines[1].text)
        assertEquals("continued text", lines[2].text)

        val first = lines[0].words
        assertEquals(listOf("01/11/2026", "KEDAI", "CONTOH", "12.50", "1,000.00"), first.map { it.text })
        near(40f, first[0].x0)
        near(110f, first[1].x0)
        near(400f, first[3].x1)
        near(500f, first[4].x1)
        assertTrue("baselines grow downward", lines[0].y < lines[1].y && lines[1].y < lines[2].y)
        assertTrue(first.all { it.page == 1 && it.height > 0f })
    }

    @Test fun phrasesSplitAtColumnGapsButNotAtSpaces() {
        val page = listOf(Line(100f, listOf(Cell(40f, "01/11"), Cell(80f, "PAYMENT RECEIVED THANK YOU"), Cell(400f, "50.00 CR", Align.RIGHT))))
        val line = PdfLines.group(words(listOf(page)).single()).single()
        assertEquals(listOf("01/11", "PAYMENT RECEIVED THANK YOU", "50.00 CR"), PdfLines.phrases(line).map { it.text })
    }

    @Test fun eachPageKeepsItsOwnWords() {
        val pages = listOf(
            listOf(Line(100f, listOf(Cell(40f, "first page of text")))),
            listOf(Line(100f, listOf(Cell(40f, "second page of text")))),
        )
        val w = words(pages)
        assertEquals(listOf("first page of text", "second page of text"), w.map { p -> PdfLines.group(p).joinToString { it.text } })
        assertEquals(listOf(1, 2), w.map { p -> p.first().page })
    }

    @Test fun plainTextIsWhatPdfTextStripperWritesSoTheMaybankReadersAreUnaffected() = runBlocking {
        for (texts in listOf(MaybankFixture.pageTexts(), MaybankCardFixture.pageTexts())) {
            val bytes = PdfFixtures.textPdf(context, texts)
            val pages = (PdfTextExtractor.extract(context, bytes, null) as PdfExtraction.Pages).pages
            val expected = PDDocument.load(bytes).use { doc ->
                val stripper = PDFTextStripper().apply { sortByPosition = true }
                (1..doc.numberOfPages).map { p ->
                    stripper.startPage = p
                    stripper.endPage = p
                    stripper.getText(doc)
                }
            }
            assertEquals(expected, pages)
        }
    }
}
