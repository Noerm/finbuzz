package com.normans.financetracker.statement

import com.normans.financetracker.domain.TxType
import java.time.LocalDate

enum class StatementKind { CSV, PDF }

/** One readable statement row, before duplicate checks. [amountMinor] is always positive. */
data class ParsedRow(
    val date: LocalDate,
    val type: TxType,
    val amountMinor: Long,
    val description: String,
    /** Source-hash input; defaults to the description. PDF layouts may pass more context. */
    val hashText: String = description,
)

/**
 * What a parser produced. Unreadable rows are only counted (PRD §12); zero-amount rows are dropped
 * and not counted at all.
 */
data class ParsedStatement(
    val kind: StatementKind,
    val fileName: String,
    val rows: List<ParsedRow>,
    val unreadable: Int,
    /** Data lines the parser looked at, for "None of the N lines could be read." */
    val dataLines: Int,
    /** Distinct currency markers seen in the file (codes, symbols, or a currency column). */
    val currenciesSeen: Set<String> = emptySet(),
)

/** File-level failures with their UI.md §5.1 messages. */
sealed interface StatementError {
    data object NoTextLayer : StatementError
    data object Unsupported : StatementError
    data object NoTransactions : StatementError
    data class NothingReadable(val lines: Int) : StatementError
    data object CannotOpen : StatementError
}
