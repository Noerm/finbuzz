package com.normans.financetracker.statement.csv

import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.DateParsing
import com.normans.financetracker.statement.StatementError
import com.normans.financetracker.statement.StatementHeaders
import com.normans.financetracker.statement.StatementTable

/** CSV-specific reading: decoding, splitting, and finding the header row (design.md, CSV steps 1–3). */
object CsvStatementParser {
    private const val HEADER_SEARCH_ROWS = 20

    fun readTable(bytes: ByteArray): Result<StatementTable> {
        val text = TextDecoding.decode(bytes)
        val delimiter = CsvReader.detectDelimiter(text)
        val all = CsvReader.parse(text, delimiter).filterNot(CsvReader::isBlankRow)
        if (all.isEmpty()) return Result.failure(StatementFailure(StatementError.NoTransactions))
        val headerIndex = all.take(HEADER_SEARCH_ROWS).indexOfFirst(StatementHeaders::isHeader).takeIf { it >= 0 }
            ?: if (looksLikeData(all.first())) {
                return Result.failure(StatementFailure(StatementError.NoTransactions))
            } else {
                0
            }
        val rows = all.drop(headerIndex + 1)
        if (rows.isEmpty()) return Result.failure(StatementFailure(StatementError.NoTransactions))
        return Result.success(StatementTable(all[headerIndex].map { it.trim() }, rows))
    }

    private fun looksLikeData(row: List<String>) = row.any { cell -> DateOrder.entries.any { DateParsing.parse(cell, it) != null } }
}

/** Carries a [StatementError] through [Result]. */
class StatementFailure(val error: StatementError) : Exception()
