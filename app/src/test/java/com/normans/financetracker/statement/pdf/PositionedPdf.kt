package com.normans.financetracker.statement.pdf

import android.content.Context
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.ByteArrayOutputStream

/**
 * Draws invented statement text at exact positions, the way bank statements place each cell
 * (design.md, "Testing"). [Line.y] is measured from the top of the page, like PDFBox's word
 * positions; [Cell.x] is the left edge, the right edge, or the centre, by [Align].
 */
object PositionedPdf {
    enum class Align { LEFT, RIGHT, CENTRE }

    data class Cell(val x: Float, val text: String, val align: Align = Align.LEFT)

    data class Line(val y: Float, val cells: List<Cell>, val size: Float = 8f)

    // Read on use: PDFBox's fonts need PdfTextExtractor.init first.
    private val font: PDType1Font get() = PDType1Font.HELVETICA

    private fun width(text: String, size: Float): Float = font.getStringWidth(text) / 1000f * size

    fun build(context: Context, pages: List<List<Line>>): ByteArray {
        PdfTextExtractor.init(context)
        PDDocument().use { doc ->
            for (lines in pages) {
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                val height = page.mediaBox.height
                PDPageContentStream(doc, page).use { cs ->
                    for (line in lines) {
                        for (cell in line.cells) {
                            val w = width(cell.text, line.size)
                            val left = when (cell.align) {
                                Align.LEFT -> cell.x
                                Align.RIGHT -> cell.x - w
                                Align.CENTRE -> cell.x - w / 2
                            }
                            cs.beginText()
                            cs.setFont(font, line.size)
                            cs.newLineAtOffset(left, height - line.y)
                            cs.showText(cell.text)
                            cs.endText()
                        }
                    }
                }
            }
            val out = ByteArrayOutputStream()
            doc.save(out)
            return out.toByteArray()
        }
    }

    /** One column of a drawn table: where its cells are anchored, and how. */
    data class Column(val x: Float, val align: Align = Align.LEFT)

    /** Lays out a page line by line; a null cell leaves that column empty on the line. */
    class Page(private val columns: List<Column>, startY: Float = 60f, private val gap: Float = 11f, private val size: Float = 8f) {
        val lines = mutableListOf<Line>()
        var y = startY
            private set

        fun row(vararg cells: String?) {
            lines += Line(y, columns.zip(cells).mapNotNull { (c, t) -> t?.let { Cell(c.x, it, c.align) } }, size)
            y += gap
        }

        fun text(x: Float, text: String, align: Align = Align.LEFT) {
            lines += Line(y, listOf(Cell(x, text, align)), size)
            y += gap
        }

        /** Several cells on one line at free positions. */
        fun cells(vararg cells: Cell) {
            lines += Line(y, cells.toList(), size)
            y += gap
        }

        fun skip(points: Float = gap) {
            y += points
        }
    }
}
