package com.normans.financetracker.statement.csv

import com.normans.financetracker.core.money.CurrencyInfo
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.AmountParsing
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.DateParsing
import com.normans.financetracker.statement.ParsedRow
import com.normans.financetracker.statement.ParsedStatement
import com.normans.financetracker.statement.StatementError
import com.normans.financetracker.statement.StatementKind
import java.time.LocalDate

/** How amounts are laid out (UI.md §5.2). */
sealed interface AmountColumns {
    data class Signed(val column: Int) : AmountColumns
    data class Split(val debit: Int, val credit: Int) : AmountColumns
}

data class ColumnMapping(
    val date: Int,
    val description: Int,
    val amounts: AmountColumns,
    val dateOrder: DateOrder,
    val currency: Int? = null,
)

/** What detection found; null fields are unresolved and open Match columns (UI.md §5.2). */
data class DetectedMapping(
    val date: Int?,
    val description: Int?,
    val signedAmount: Int?,
    val debit: Int?,
    val credit: Int?,
    val currency: Int?,
    val dateOrder: DateOrder?,
    /** Preselected order for the Date format dropdown when [dateOrder] is ambiguous. */
    val suggestedOrder: DateOrder,
) {
    val useSplit: Boolean get() = debit != null || credit != null

    /** A complete mapping when nothing is ambiguous. */
    fun toMapping(): ColumnMapping? {
        val d = date ?: return null
        val desc = description ?: return null
        val order = dateOrder ?: return null
        val amounts = when {
            debit != null && credit != null && signedAmount == null -> AmountColumns.Split(debit, credit)
            signedAmount != null && debit == null && credit == null -> AmountColumns.Signed(signedAmount)
            else -> return null
        }
        return ColumnMapping(d, desc, amounts, order, currency)
    }
}

/** The CSV after decoding and splitting: the header row and the data rows under it. */
data class CsvTable(val header: List<String>, val rows: List<List<String>>) {
    fun column(index: Int): List<String> = rows.map { it.getOrElse(index) { "" } }
    val columnCount: Int get() = maxOf(header.size, rows.maxOfOrNull { it.size } ?: 0)
}

object CsvHeaders {
    // Ordered by priority: a higher entry wins when two columns match the same field.
    private val date = listOf("transaction date", "date", "txn date", "trans date", "tran date", "posting date", "posted date")
    private val dateLow = listOf("value date", "booking date", "effective date")
    private val description = listOf(
        "description", "transaction description", "narration", "narrative", "details", "transaction details",
        "particulars", "memo", "payee", "remarks", "reference",
    )
    private val amount = listOf("amount", "transaction amount", "amt")
    private val debit = listOf("debit", "debit amount", "withdrawal", "withdrawals", "withdrawal amount", "money out", "paid out", "debits", "dr")
    private val credit = listOf("credit", "credit amount", "deposit", "deposits", "deposit amount", "money in", "paid in", "credits", "cr")
    private val currency = listOf("currency", "ccy", "currency code")

    fun normalize(h: String): String = h.lowercase()
        .replace(Regex("""\(.*?\)"""), " ")
        .replace(Regex("""[^a-z0-9 ]"""), " ")
        .trim()
        .replace(Regex("""\s+"""), " ")

    /** True when the row looks like a header: a date header plus an amount, debit, or credit header. */
    fun isHeader(row: List<String>): Boolean {
        val names = row.map(::normalize)
        return names.any { it in date || it in dateLow } && names.any { it in amount || it in debit || it in credit }
    }

    /** The column for a field, or null when missing or when two columns tie on the best priority. */
    private fun pick(names: List<String>, priority: List<String>): Int? {
        val ranked = names.mapIndexedNotNull { i, n -> priority.indexOf(n).takeIf { it >= 0 }?.let { i to it } }
        if (ranked.isEmpty()) return null
        val best = ranked.minOf { it.second }
        val top = ranked.filter { it.second == best }
        return top.singleOrNull()?.first
    }

    private fun present(names: List<String>, priority: List<String>) = names.any { it in priority }

    fun detect(table: CsvTable, localeOrder: DateOrder): DetectedMapping {
        val names = table.header.map(::normalize)
        val dateCol = if (present(names, date)) pick(names, date) else pick(names, dateLow)
        val inference = dateCol?.let { DateParsing.infer(table.column(it)) }
        return DetectedMapping(
            date = dateCol,
            description = pick(names, description),
            signedAmount = pick(names, amount),
            debit = pick(names, debit),
            credit = pick(names, credit),
            currency = pick(names, currency),
            // A recognised date column where no cell parses at all is unreadable data, not an ambiguous
            // format: settle the order so parsing reports "None of the N lines could be read."
            dateOrder = inference?.order ?: inference?.takeIf { it.parsed == 0 }?.let { localeOrder },
            suggestedOrder = inference?.candidates?.takeIf { localeOrder in it }?.let { localeOrder }
                ?: inference?.candidates?.firstOrNull() ?: localeOrder,
        )
    }
}

object CsvStatementParser {
    private const val HEADER_SEARCH_ROWS = 20
    const val NO_DESCRIPTION = "No description"

    /** Decodes and splits the file, finding the header row (design.md, CSV steps 1–3). */
    fun readTable(bytes: ByteArray): Result<CsvTable> {
        val text = TextDecoding.decode(bytes)
        val delimiter = CsvReader.detectDelimiter(text)
        val all = CsvReader.parse(text, delimiter).filterNot(CsvReader::isBlankRow)
        if (all.isEmpty()) return Result.failure(StatementFailure(StatementError.NoTransactions))
        val headerIndex = all.take(HEADER_SEARCH_ROWS).indexOfFirst(CsvHeaders::isHeader).takeIf { it >= 0 }
            ?: if (looksLikeData(all.first())) {
                return Result.failure(StatementFailure(StatementError.NoTransactions))
            } else {
                0
            }
        val rows = all.drop(headerIndex + 1)
        if (rows.isEmpty()) return Result.failure(StatementFailure(StatementError.NoTransactions))
        return Result.success(CsvTable(all[headerIndex].map { it.trim() }, rows))
    }

    private fun looksLikeData(row: List<String>) = row.any { cell -> DateOrder.entries.any { DateParsing.parse(cell, it) != null } }

    /**
     * Applies [mapping] to every data row (design.md, CSV steps 5–8). Rows with an unparseable date or
     * amount, both debit and credit, too many digits, or more decimals than the currency allows are
     * unreadable; zero amounts are dropped without being counted.
     */
    fun parse(
        table: CsvTable,
        mapping: ColumnMapping,
        fileName: String,
        currency: CurrencyInfo,
        localeDecimal: Char,
        today: LocalDate,
    ): ParsedStatement {
        val amountCells = when (val a = mapping.amounts) {
            is AmountColumns.Signed -> table.column(a.column)
            is AmountColumns.Split -> table.column(a.debit) + table.column(a.credit)
        }
        val decimal = AmountParsing.inferDecimalSeparator(amountCells, currency.decimals, localeDecimal)
        val anchor = DateParsing.latestFullDate(table.column(mapping.date), mapping.dateOrder) ?: today
        val rows = mutableListOf<ParsedRow>()
        val currencies = mutableSetOf<String>()
        var unreadable = 0

        for (cells in table.rows) {
            fun cell(i: Int) = cells.getOrElse(i) { "" }
            val date = DateParsing.parse(cell(mapping.date), mapping.dateOrder)?.resolve(anchor)
            if (date == null) {
                unreadable++
                continue
            }
            val parsedAmount: Pair<TxType, java.math.BigDecimal>? = when (val a = mapping.amounts) {
                is AmountColumns.Signed -> {
                    val raw = cell(a.column)
                    if (raw.isBlank()) {
                        null
                    } else {
                        val c = AmountParsing.parse(raw, decimal)
                        if (c == null) {
                            unreadable++
                            continue
                        }
                        c.currency?.let(currencies::add)
                        (if (c.negative) TxType.EXPENSE else TxType.INCOME) to c.magnitude
                    }
                }
                is AmountColumns.Split -> {
                    val debitRaw = cell(a.debit)
                    val creditRaw = cell(a.credit)
                    val debit = if (debitRaw.isBlank()) null else AmountParsing.parse(debitRaw, decimal)
                    val credit = if (creditRaw.isBlank()) null else AmountParsing.parse(creditRaw, decimal)
                    if ((debitRaw.isNotBlank() && debit == null) || (creditRaw.isNotBlank() && credit == null)) {
                        unreadable++
                        continue
                    }
                    debit?.currency?.let(currencies::add)
                    credit?.currency?.let(currencies::add)
                    val debitNonZero = debit != null && debit.magnitude.signum() != 0
                    val creditNonZero = credit != null && credit.magnitude.signum() != 0
                    when {
                        debitNonZero && creditNonZero -> { unreadable++; continue }
                        debitNonZero -> TxType.EXPENSE to debit.magnitude
                        creditNonZero -> TxType.INCOME to credit.magnitude
                        else -> null
                    }
                }
            }
            if (parsedAmount == null || parsedAmount.second.signum() == 0) continue // zero amount: drop (PRD §12)
            val minor = AmountParsing.toMinor(parsedAmount.second, currency.decimals)
            if (minor == null) {
                unreadable++
                continue
            }
            mapping.currency?.let { cell(it).trim().uppercase().takeIf(String::isNotEmpty)?.let(currencies::add) }
            val description = cell(mapping.description).trim().replace(Regex("""\s+"""), " ").ifEmpty { NO_DESCRIPTION }
            rows += ParsedRow(date, parsedAmount.first, minor, description)
        }
        return ParsedStatement(StatementKind.CSV, fileName, rows, unreadable, table.rows.size, currencies)
    }
}

/** Carries a [StatementError] through [Result]. */
class StatementFailure(val error: StatementError) : Exception()
