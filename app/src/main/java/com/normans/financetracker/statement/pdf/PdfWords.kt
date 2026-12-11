package com.normans.financetracker.statement.pdf

import kotlin.math.abs
import kotlin.math.max

/**
 * One word as PDFBox placed it on the page (design.md, "Word positions"). Coordinates are in PDF
 * points with y growing downward; [y] is the baseline and [height] the glyph height.
 */
data class PdfWord(
    val text: String,
    val x0: Float,
    val x1: Float,
    val y: Float,
    val height: Float,
    val page: Int,
) {
    val centre: Float get() = (x0 + x1) / 2
}

/** What a PDF holds: each page's plain text (for the bank-specific readers) and its positioned words. */
data class PdfDocumentText(val pages: List<String>, val words: List<List<PdfWord>>) {
    val text: String get() = pages.joinToString("\n")
}

/** Words that share a baseline, left to right. */
data class PdfLine(val words: List<PdfWord>) {
    val y: Float get() = words.first().y
    val height: Float get() = words.maxOf { it.height }
    val x0: Float get() = words.first().x0
    val text: String get() = words.joinToString(" ") { it.text }
}

object PdfLines {
    /** Groups one page's words into lines by baseline, within half a line height. */
    fun group(words: List<PdfWord>): List<PdfLine> {
        val sorted = words.filter { it.text.isNotBlank() }.sortedWith(compareBy({ it.y }, { it.x0 }))
        val lines = mutableListOf<MutableList<PdfWord>>()
        for (w in sorted) {
            val current = lines.lastOrNull()
            val reference = current?.first()
            if (reference != null && abs(w.y - reference.y) <= max(max(w.height, reference.height), 1f) / 2) {
                current.add(w)
            } else {
                lines += mutableListOf(w)
            }
        }
        return lines.map { line -> PdfLine(line.sortedBy { it.x0 }) }
    }
}
