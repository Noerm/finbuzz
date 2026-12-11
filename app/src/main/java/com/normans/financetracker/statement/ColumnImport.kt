package com.normans.financetracker.statement

import com.normans.financetracker.core.money.CurrencyInfo
import java.time.LocalDate

/**
 * A file read through its columns: a CSV file, or a PDF table rebuilt by the table reader. Match
 * columns, Change columns, and stored layouts work on this (design.md, "Dynamic statement import").
 */
data class ColumnSource(
    val kind: StatementKind,
    val table: StatementTable,
    /** A card statement's unmarked amounts are charges, and its balance is money owed. */
    val card: Boolean = false,
    /** The PDF's text, for the statement date (Requirement 60.7); null for CSV files. */
    val text: String? = null,
    /** Dated lines the PDF table reader found without an amount. */
    val extraUnreadable: Int = 0,
) {
    val signature: String get() = StatementHeaders.signature(table.header)
}

object ColumnImport {
    /**
     * Column detection. When a PDF table's dates fit both day-first and month-first (every day is 12
     * or less), the other dates on the statement decide; CSV files keep asking (Requirement 49).
     */
    fun detect(source: ColumnSource, localeOrder: DateOrder): DetectedMapping {
        val d = StatementHeaders.detect(source.table, localeOrder)
        if (d.date == null || d.dateOrder != null || source.text == null) return d
        val order = StatementDates.order(source.text)?.takeIf { it in DateParsing.infer(source.table.column(d.date)).candidates }
        return if (order != null) d.copy(dateOrder = order) else d
    }

    /** PRD §8.3's rules for CSV, Requirement 61 for PDF tables; null means Match columns asks. */
    fun automatic(source: ColumnSource, detected: DetectedMapping): ColumnMapping? = when (source.kind) {
        StatementKind.CSV -> detected.toMapping()
        StatementKind.PDF -> StatementHeaders.pdfMapping(source.table, detected, source.card)
    }

    fun parse(
        source: ColumnSource,
        mapping: ColumnMapping,
        fileName: String,
        currency: CurrencyInfo,
        localeDecimal: Char,
        today: LocalDate,
    ): ParsedStatement = TableParser.parse(
        table = source.table,
        mapping = mapping,
        fileName = fileName,
        currency = currency,
        localeDecimal = localeDecimal,
        today = today,
        kind = source.kind,
        yearAnchor = source.text?.let { StatementDates.anchor(it, mapping.dateOrder) },
        extraUnreadable = source.extraUnreadable,
        extraLines = source.extraUnreadable,
    )
}
