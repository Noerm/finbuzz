package com.normans.financetracker.statement

import com.normans.financetracker.core.money.CurrencyInfo
import com.normans.financetracker.domain.TxType
import java.math.BigDecimal
import java.time.LocalDate

/**
 * A statement as rows and columns: a CSV file, or a PDF table rebuilt from word positions
 * (design.md, "Dynamic statement import"). [openingBalance] is the figure printed above the first
 * row of a PDF table, used by the balance rule.
 */
data class StatementTable(
    val header: List<String>,
    val rows: List<List<String>>,
    val openingBalance: String? = null,
) {
    fun column(index: Int): List<String> = rows.map { it.getOrElse(index) { "" } }
    val columnCount: Int get() = maxOf(header.size, rows.maxOfOrNull { it.size } ?: 0)
}

/** How amounts are laid out (UI.md §5.2, extended by design.md "Dynamic statement import"). */
sealed interface AmountColumns {
    /** One column with signs or DR/CR markers. Unmarked amounts are income, or unreadable when [strict]. */
    data class Signed(val column: Int, val strict: Boolean = false) : AmountColumns

    data class Split(val debit: Int, val credit: Int) : AmountColumns

    /** Unmarked amounts whose direction comes from the change in [balance]; [owed] for card balances. */
    data class Balance(val amount: Int, val balance: Int, val owed: Boolean = false) : AmountColumns

    /** Charges unless marked as a credit (CR, plus, minus, or parentheses), as on card statements. */
    data class ChargesUnlessCredit(val column: Int) : AmountColumns
}

/** The four amount layouts on Match columns (Requirement 62.2), also kept in a stored layout. */
enum class AmountLayout(val stored: String) {
    SPLIT("split"),
    SIGNED("signed"),
    BALANCE("balance"),
    CHARGES_UNLESS_CREDIT("charges");

    companion object {
        fun from(stored: String): AmountLayout? = entries.firstOrNull { it.stored == stored }
    }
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
    val balance: Int? = null,
) {
    val useSplit: Boolean get() = debit != null || credit != null

    /** A complete mapping when nothing is ambiguous, by PRD §8.3's CSV rules. */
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

/** Column names shared by CSV and PDF, in English and Malay (design.md, "Table reader"). */
object StatementHeaders {
    enum class Field { DATE, DATE_LOW, DESCRIPTION, AMOUNT, DEBIT, CREDIT, BALANCE, CURRENCY }

    // Each list is ordered by priority: a higher entry wins when two columns match the same field.
    private val names: Map<Field, List<String>> = mapOf(
        Field.DATE to listOf(
            "transaction date", "tarikh transaksi", "tarikh urusniaga", "date", "tarikh", "txn date", "trans date",
            "tran date", "entry date", "tarikh masuk", "posting date", "posted date", "tarikh pos",
        ),
        Field.DATE_LOW to listOf("value date", "booking date", "effective date", "tarikh nilai"),
        Field.DESCRIPTION to listOf(
            "description", "transaction description", "butiran", "butir urusniaga", "butiran urusniaga", "huraian",
            "huraian transaksi", "keterangan", "perihal", "narration", "narrative", "details", "transaction details",
            "particulars", "memo", "payee", "remarks", "reference", "rujukan",
        ),
        // "Jumlah" alone means "total", so only "jumlah urusniaga" counts as an amount name.
        Field.AMOUNT to listOf("amount", "transaction amount", "amaun", "jumlah urusniaga", "amt"),
        Field.DEBIT to listOf(
            "debit", "debit amount", "withdrawal", "withdrawals", "withdrawal amount", "money out", "paid out", "debits",
            "dr", "pengeluaran",
        ),
        Field.CREDIT to listOf(
            "credit", "credit amount", "deposit", "deposits", "deposit amount", "money in", "paid in", "credits", "cr",
            "kredit",
        ),
        Field.BALANCE to listOf("balance", "statement balance", "running balance", "ledger balance", "baki", "baki penyata"),
        Field.CURRENCY to listOf("currency", "ccy", "currency code"),
    )

    private val amountFields = setOf(Field.AMOUNT, Field.DEBIT, Field.CREDIT, Field.BALANCE)

    fun normalize(h: String): String = h.lowercase()
        .replace(Regex("""\(.*?\)"""), " ")
        .replace(Regex("""[^a-z0-9 ]"""), " ")
        .trim()
        .replace(Regex("""\s+"""), " ")

    /** The names in one heading cell: "Posting Date / Tarikh Pos" has two. */
    fun parts(cell: String): List<String> = cell.split('/', '\n').map(::normalize).filter { it.isNotEmpty() }

    /** One cell's normalized form, used for stored layouts and signatures. */
    fun key(cell: String): String = parts(cell).joinToString(" / ")

    /** The heading's signature: every cell's key, in order. */
    fun signature(header: List<String>): String = header.joinToString("|", transform = ::key)

    /** The field a heading cell names, with its rank; null when unknown or when its parts disagree. */
    fun fieldOf(cell: String): Pair<Field, Int>? {
        val matches = parts(cell).mapNotNull { part ->
            names.entries.firstNotNullOfOrNull { (field, list) -> list.indexOf(part).takeIf { it >= 0 }?.let { field to it } }
        }
        if (matches.isEmpty()) return null
        if (matches.map { it.first }.toSet().size > 1) return null
        return matches.minBy { it.second }
    }

    /** True when the row looks like a header: a date name plus an amount, debit, or credit name. */
    fun isHeader(row: List<String>): Boolean {
        val fields = row.mapNotNull { fieldOf(it)?.first }
        return fields.any { it == Field.DATE || it == Field.DATE_LOW } &&
            fields.any { it == Field.AMOUNT || it == Field.DEBIT || it == Field.CREDIT }
    }

    /** A PDF heading may also be recognised by a balance column (Requirement 60.1). */
    fun isPdfHeading(cells: List<String>): Boolean {
        val fields = cells.mapNotNull { fieldOf(it)?.first }
        return fields.any { it == Field.DATE || it == Field.DATE_LOW } && fields.any { it in amountFields }
    }

    fun isAmountField(field: Field?): Boolean = field in amountFields

    /** The column for a field, or null when missing or when two columns tie on the best priority. */
    private fun pick(header: List<String>, field: Field): Int? {
        val ranked = header.mapIndexedNotNull { i, cell -> fieldOf(cell)?.takeIf { it.first == field }?.let { i to it.second } }
        if (ranked.isEmpty()) return null
        val best = ranked.minOf { it.second }
        return ranked.filter { it.second == best }.singleOrNull()?.first
    }

    fun detect(table: StatementTable, localeOrder: DateOrder): DetectedMapping {
        val header = table.header
        val hasDate = header.any { fieldOf(it)?.first == Field.DATE }
        val dateCol = if (hasDate) pick(header, Field.DATE) else pick(header, Field.DATE_LOW)
        val inference = dateCol?.let { DateParsing.infer(table.column(it)) }
        return DetectedMapping(
            date = dateCol,
            description = pick(header, Field.DESCRIPTION),
            signedAmount = pick(header, Field.AMOUNT),
            debit = pick(header, Field.DEBIT),
            credit = pick(header, Field.CREDIT),
            currency = pick(header, Field.CURRENCY),
            // A recognised date column where no cell parses at all is unreadable data, not an ambiguous
            // format: settle the order so parsing reports "None of the N lines could be read."
            dateOrder = inference?.order ?: inference?.takeIf { it.parsed == 0 }?.let { localeOrder },
            suggestedOrder = inference?.candidates?.takeIf { localeOrder in it }?.let { localeOrder }
                ?: inference?.candidates?.firstOrNull() ?: localeOrder,
            balance = pick(header, Field.BALANCE),
        )
    }

    /**
     * The mapping for a PDF table (Requirement 61): separate debit and credit columns, or one amount
     * column whose direction comes from its markers, the card-statement rule, or the balance column.
     * Null means Match columns must ask.
     */
    fun pdfMapping(table: StatementTable, d: DetectedMapping, cardStatement: Boolean): ColumnMapping? {
        val date = d.date ?: return null
        val description = d.description ?: return null
        val order = d.dateOrder ?: return null
        val amounts = when {
            d.debit != null && d.credit != null && d.signedAmount == null -> AmountColumns.Split(d.debit, d.credit)
            d.signedAmount != null && d.debit == null && d.credit == null ->
                direction(table, d.signedAmount, d.balance, cardStatement) ?: return null
            else -> return null
        }
        return ColumnMapping(date, description, amounts, order)
    }

    /** Requirement 61.2–61.7 for one amount column, plus the card-statement rule. */
    fun direction(table: StatementTable, amount: Int, balance: Int?, cardStatement: Boolean): AmountColumns? {
        val markers = table.column(amount).filter { it.isNotBlank() }.mapNotNull { AmountParsing.parse(it, '.')?.marker }
        val moneyOut = markers.count { it.moneyOut == true }
        val moneyIn = markers.count { it.moneyOut == false }
        return when {
            cardStatement && (balance == null || moneyOut + moneyIn > 0) -> AmountColumns.ChargesUnlessCredit(amount)
            cardStatement -> AmountColumns.Balance(amount, balance!!, owed = true)
            moneyOut > 0 && moneyIn > 0 -> AmountColumns.Signed(amount, strict = true)
            moneyOut > 0 -> AmountColumns.Signed(amount)
            moneyIn > 0 -> AmountColumns.ChargesUnlessCredit(amount)
            balance != null -> AmountColumns.Balance(amount, balance)
            else -> null
        }
    }
}

/** Card statements say what they are; their positive amounts are charges (design.md, "Direction rules"). */
object StatementKinds {
    private val cardWords = listOf("credit card", "kad kredit", "card statement", "charge card", "statement of card account")

    fun isCardStatement(text: String): Boolean {
        val lower = text.lowercase()
        if (cardWords.any { it in lower }) return true
        val minimum = "minimum payment" in lower || "bayaran minima" in lower
        val due = "payment due" in lower || "tarikh akhir pembayaran" in lower
        return minimum && due
    }
}

/** Applies a [ColumnMapping] to a [StatementTable], for CSV files and PDF tables alike. */
object TableParser {
    const val NO_DESCRIPTION = "No description"

    private val credits = setOf(Marker.CR, Marker.PLUS, Marker.MINUS, Marker.PARENS)

    /**
     * Rows with an unparseable date or amount, both debit and credit, too many digits, or more decimals
     * than the currency allows are unreadable; zero amounts are dropped without being counted.
     * [yearAnchor] (a statement date) resolves dates written without a year; [extraUnreadable] and
     * [extraLines] carry what a PDF table reader already counted.
     */
    fun parse(
        table: StatementTable,
        mapping: ColumnMapping,
        fileName: String,
        currency: CurrencyInfo,
        localeDecimal: Char,
        today: LocalDate,
        kind: StatementKind = StatementKind.CSV,
        yearAnchor: LocalDate? = null,
        extraUnreadable: Int = 0,
        extraLines: Int = 0,
    ): ParsedStatement {
        val amountCells = when (val a = mapping.amounts) {
            is AmountColumns.Signed -> table.column(a.column)
            is AmountColumns.Split -> table.column(a.debit) + table.column(a.credit)
            is AmountColumns.Balance -> table.column(a.amount) + table.column(a.balance)
            is AmountColumns.ChargesUnlessCredit -> table.column(a.column)
        }
        val decimal = AmountParsing.inferDecimalSeparator(amountCells, currency.decimals, localeDecimal)
        val anchor = yearAnchor ?: DateParsing.latestFullDate(table.column(mapping.date), mapping.dateOrder) ?: today
        val dates = table.rows.map { DateParsing.parse(it.getOrElse(mapping.date) { "" }, mapping.dateOrder)?.resolve(anchor) }
        val balanceTypes = (mapping.amounts as? AmountColumns.Balance)?.let { balanceDirections(table, it, decimal, dates) }
        val rows = mutableListOf<ParsedRow>()
        val currencies = mutableSetOf<String>()
        var unreadable = extraUnreadable

        for ((index, cells) in table.rows.withIndex()) {
            fun cell(i: Int) = cells.getOrElse(i) { "" }
            val date = dates[index]
            if (date == null) {
                unreadable++
                continue
            }
            val parsedAmount: Pair<TxType, BigDecimal>? = when (val a = mapping.amounts) {
                is AmountColumns.Signed, is AmountColumns.ChargesUnlessCredit -> {
                    val raw = cell(if (a is AmountColumns.Signed) a.column else (a as AmountColumns.ChargesUnlessCredit).column)
                    if (raw.isBlank()) {
                        null
                    } else {
                        val c = AmountParsing.parse(raw, decimal)
                        if (c == null || (a is AmountColumns.Signed && a.strict && c.marker == Marker.NONE)) {
                            unreadable++
                            continue
                        }
                        c.currency?.let(currencies::add)
                        val type = when (a) {
                            is AmountColumns.Signed -> if (c.negative) TxType.EXPENSE else TxType.INCOME
                            else -> if (c.marker in credits) TxType.INCOME else TxType.EXPENSE
                        }
                        type to c.magnitude
                    }
                }
                is AmountColumns.Balance -> {
                    val raw = cell(a.amount)
                    if (raw.isBlank()) {
                        null
                    } else {
                        val c = AmountParsing.parse(raw, decimal)
                        val type = balanceTypes?.get(index)
                        if (c == null || (type == null && c.magnitude.signum() != 0)) {
                            unreadable++
                            continue
                        }
                        c.currency?.let(currencies::add)
                        (type ?: TxType.EXPENSE) to c.magnitude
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
        return ParsedStatement(kind, fileName, rows, unreadable, table.rows.size + extraLines, currencies)
    }

    /**
     * Requirement 61.6: each row's direction from the change in the running balance, walking the rows
     * in date order (statements may list newest first). A row whose change doesn't equal its amount,
     * or whose earlier balance is unknown, gets no direction and is counted unreadable.
     */
    private fun balanceDirections(
        table: StatementTable,
        a: AmountColumns.Balance,
        decimal: Char,
        dates: List<LocalDate?>,
    ): Map<Int, TxType> {
        fun signed(raw: String?): BigDecimal? = raw?.takeIf { it.isNotBlank() }?.let { AmountParsing.parse(it, decimal) }
            ?.let { if (it.negative) it.magnitude.negate() else it.magnitude }
        val known = dates.filterNotNull()
        val newestFirst = known.size >= 2 && known.first() > known.last()
        val order = if (newestFirst) table.rows.indices.reversed() else table.rows.indices
        var previous = signed(table.openingBalance)
        val result = HashMap<Int, TxType>()
        for (i in order) {
            val cells = table.rows[i]
            val balance = signed(cells.getOrElse(a.balance) { "" })
            val amount = AmountParsing.parse(cells.getOrElse(a.amount) { "" }, decimal)?.magnitude
            if (balance != null && previous != null && amount != null && amount.signum() != 0) {
                val delta = balance.subtract(previous)
                if (delta.abs().compareTo(amount) == 0) {
                    val up = delta.signum() > 0
                    result[i] = if (up != a.owed) TxType.INCOME else TxType.EXPENSE
                }
            }
            if (balance != null) previous = balance
        }
        return result
    }
}
