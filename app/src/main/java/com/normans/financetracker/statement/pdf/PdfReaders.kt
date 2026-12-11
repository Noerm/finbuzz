package com.normans.financetracker.statement.pdf

import com.normans.financetracker.statement.ColumnSource
import com.normans.financetracker.statement.ParsedStatement
import com.normans.financetracker.statement.StatementKind
import com.normans.financetracker.statement.StatementKinds

/** What the PDF readers produced: rows ready for the Preview, or a table to read through its columns. */
sealed interface PdfReading {
    data class Rows(val statement: ParsedStatement) : PdfReading

    data class Table(val source: ColumnSource, val read: PdfTableRead) : PdfReading
}

/**
 * Requirement 65: the bank-specific readers first, then the table reader, and the line reader when
 * no heading is found. A bank-specific reader that recognises a file but reads no rows passes it on.
 * Stored layouts and Match columns apply to the table, in the import flow.
 */
object PdfReaders {
    fun read(document: PdfDocumentText, ctx: PdfParseContext): PdfReading {
        var recognised: ParsedStatement? = null
        for (layout in PdfStatementParser.bankLayouts) {
            if (!layout.matches(document.pages)) continue
            val s = layout.parse(document.pages, ctx)
            if (s.rows.isNotEmpty()) return PdfReading.Rows(s)
            if (recognised == null || s.dataLines > recognised.dataLines) recognised = s
        }
        val read = PdfTableReader.read(document.words)
        if (read != null && read.table.rows.isNotEmpty()) {
            val text = document.text
            val source = ColumnSource(StatementKind.PDF, read.table, StatementKinds.isCardStatement(text), text, read.unreadable)
            return PdfReading.Table(source, read)
        }
        val lines = GenericLineLayout.parse(document.pages, ctx)
        // With no rows anywhere, report the reader that saw the most dated lines.
        val best = if (lines.rows.isEmpty() && recognised != null && recognised.dataLines > lines.dataLines) recognised else lines
        return PdfReading.Rows(best)
    }
}
