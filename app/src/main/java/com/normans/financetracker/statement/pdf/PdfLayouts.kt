package com.normans.financetracker.statement.pdf

import com.normans.financetracker.core.money.CurrencyInfo
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.AmountParsing
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.DateParsing
import com.normans.financetracker.statement.ParsedRow
import com.normans.financetracker.statement.ParsedStatement
import com.normans.financetracker.statement.StatementKind
import com.normans.financetracker.statement.csv.CsvStatementParser
import java.math.BigDecimal
import java.time.DateTimeException
import java.time.LocalDate

data class PdfParseContext(
    val fileName: String,
    val currency: CurrencyInfo,
    val today: LocalDate,
    val dateOrder: DateOrder,
)

/** A bank-specific way to read extracted PDF text (design.md, slice 5). */
interface PdfLayout {
    fun matches(pages: List<String>): Boolean
    fun parse(pages: List<String>, ctx: PdfParseContext): ParsedStatement
}

object PdfStatementParser {
    /** Bank layouts first; the generic line layout catches everything else. */
    val layouts: List<PdfLayout> = listOf(MaybankSavingsLayout, GenericLineLayout)

    fun parse(pages: List<String>, ctx: PdfParseContext): ParsedStatement =
        layouts.first { it.matches(pages) }.parse(pages, ctx)
}

private fun collapse(s: String) = s.trim().replace(Regex("""\s+"""), " ")

/**
 * Maybank savings-account statements, built from the sample shared in the review (2026-12-09):
 * entry date `dd/MM/yy`, the bank's transaction type, an amount ending in `-` (debit) or `+`
 * (credit), and the running statement balance, followed by detail lines that may continue on the
 * next page. Page headers, footers, the beginning and ending balance, and the totals are ignored.
 */
object MaybankSavingsLayout : PdfLayout {
    private val tableHeader = Regex("""ENTRY DATE.*STATEMENT BALANCE""", RegexOption.IGNORE_CASE)
    private val furniture = listOf("MALAYAN BANKING BERHAD", "PERHATION / NOTE", "ENDING BALANCE", "TOTAL CREDIT", "TOTAL DEBIT")

    // Not anchored to the line start: extractors sometimes glue the previous row's last detail line on.
    val rowHeader = Regex("""(?<!\d)(\d{2})/(\d{2})/(\d{2})\s+(.+?)\s+(\d{1,3}(?:,\d{3})*\.\d{2})([+-])\s+(\d{1,3}(?:,\d{3})*\.\d{2})-?""")
    private val leadingDate = Regex("""^(\d{2})/(\d{2})/(\d{2})\b""")

    private val channels = setOf("MBB CT", "MBB CT-", "DUITNOW QR", "DUITNOW QR-", "MAE QR", "MAE QR-", "SALE DEBIT", "REFUND SALE")
    private val autodebit = Regex("""^AUTODEBIT \d+$""")
    private val countryCodes = setOf(
        "MY", "SG", "US", "GB", "AU", "HK", "ID", "TH", "CN", "JP", "IN", "PH", "VN", "KR", "TW", "AE", "SA",
        "NZ", "CA", "IE", "NL", "DE", "FR", "BN",
    )

    override fun matches(pages: List<String>): Boolean {
        val text = pages.joinToString("\n")
        return text.contains("Malayan Banking Berhad", ignoreCase = true) &&
            text.lineSequence().any { tableHeader.containsMatchIn(it) }
    }

    /** The table lines of every page, in page order, without page furniture. */
    fun tableLines(pages: List<String>): List<String> = pages.flatMap { page ->
        val lines = page.lines()
        val start = lines.indexOfFirst { tableHeader.containsMatchIn(it) }
        if (start < 0) {
            emptyList()
        } else {
            lines.drop(start + 1).takeWhile { line ->
                val upper = line.trim().uppercase()
                furniture.none { upper.startsWith(it) || upper.contains("PERHATION / NOTE") }
            }
        }
    }

    private class Pending(val date: LocalDate?, val type: String, val amount: String, val sign: Char) {
        val details = mutableListOf<String>()
    }

    override fun parse(pages: List<String>, ctx: PdfParseContext): ParsedStatement {
        val rows = mutableListOf<ParsedRow>()
        var unreadable = 0
        var dataLines = 0
        var current: Pending? = null

        fun finish() {
            val p = current ?: return
            current = null
            val minor = AmountParsing.toMinor(BigDecimal(p.amount.replace(",", "")), ctx.currency.decimals)
            when {
                p.date == null || minor == null -> unreadable++
                minor == 0L -> Unit // zero amount: drop (PRD §12)
                else -> rows += ParsedRow(
                    date = p.date,
                    type = if (p.sign == '-') TxType.EXPENSE else TxType.INCOME,
                    amountMinor = minor,
                    description = title(p.type, p.details),
                    hashText = (listOf(p.type) + p.details).joinToString(" "),
                )
            }
        }

        fun addDetail(raw: String) {
            val text = raw.trim()
            if (text.isEmpty()) return
            if (leadingDate.containsMatchIn(text)) {
                // A dated line that is not a transaction header: counted, never guessed (Requirement 52.6).
                unreadable++
                dataLines++
                return
            }
            current?.details?.add(text)
        }

        for (line in tableLines(pages)) {
            var rest = line
            while (true) {
                val m = rowHeader.find(rest) ?: break
                addDetail(rest.substring(0, m.range.first))
                finish()
                dataLines++
                val (dd, mm, yy) = m.destructured
                val date = try {
                    LocalDate.of(2000 + yy.toInt(), mm.toInt(), dd.toInt())
                } catch (e: DateTimeException) {
                    null
                }
                current = Pending(date, collapse(m.groupValues[4]), m.groupValues[5], m.groupValues[6].single())
                rest = rest.substring(m.range.last + 1)
            }
            addDetail(rest)
        }
        finish()
        return ParsedStatement(StatementKind.PDF, ctx.fileName, rows, unreadable, dataLines)
    }

    private fun isChannel(line: String, type: String): Boolean {
        val u = collapse(line).uppercase()
        val noStar = u.removeSuffix("*").trim()
        return u in channels || autodebit.matches(u) || u == type.uppercase() || noStar == type.uppercase()
    }

    private fun isLocation(raw: String): Boolean {
        if ('*' in raw) return false
        val t = raw.trim()
        val m = Regex("""^(.+?)(,\s*|\s{2,}|\s)([A-Za-z]{2})$""").find(t) ?: return false
        val code = m.groupValues[3].uppercase()
        return m.groupValues[2].contains(',') || m.groupValues[2].length >= 2 || code in countryCodes
    }

    private fun isReference(raw: String): Boolean {
        val s = collapse(raw).removeSuffix("*").trim()
        return (!s.contains(' ') && s.count(Char::isDigit) >= 6) || Regex("""^[X\d\-]+$""").matches(s)
    }

    private fun placeName(raw: String): String =
        collapse(raw).replace(Regex("""(,\s*|\s)[A-Za-z]{2}$"""), "").trim().trimEnd(',')

    /** Merchant or counterparty, plus the transfer reference; otherwise the bank's type (design.md). */
    fun title(type: String, details: List<String>): String {
        val kept = details.filterNot { isChannel(it, type) || isLocation(it) || isReference(it) }
        val first = kept.firstOrNull()
        if (first != null) {
            val name = collapse(first).removeSuffix("*").trim()
            val second = kept.getOrNull(1)
            val counterparty = collapse(first).endsWith("*")
            return if (counterparty && second != null && !collapse(second).endsWith("*") && second.any(Char::isLetter)) {
                "$name · ${collapse(second)}"
            } else {
                name.ifEmpty { type }
            }
        }
        val place = details.firstOrNull { isLocation(it) }?.let(::placeName)?.takeIf { it.isNotEmpty() && it.any(Char::isLetter) }
        return if (place != null) "$type · $place" else type
    }

    data class Totals(val beginning: Long?, val ending: Long?, val totalCredit: Long?, val totalDebit: Long?)

    /** The statement's own figures, for the totals self-check in tests (design.md). */
    fun statementTotals(pages: List<String>, decimals: Int): Totals {
        val text = pages.joinToString("\n")
        fun find(label: String): Long? = Regex("""$label\s*:?\s*(\d{1,3}(?:,\d{3})*\.\d{2})""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1)?.let { AmountParsing.toMinor(BigDecimal(it.replace(",", "")), decimals) }
        return Totals(find("BEGINNING BALANCE"), find("ENDING BALANCE"), find("TOTAL CREDIT"), find("TOTAL DEBIT"))
    }
}

/**
 * Fallback for other banks: lines that start with a date and contain money tokens. With two or
 * more tokens the last is the running balance. Direction comes from explicit markers or from the
 * change in running balance; a line with neither is unreadable, never guessed.
 */
object GenericLineLayout : PdfLayout {
    private val leadingDate = Regex(
        """^\s*(\d{4}-\d{2}-\d{2}|\d{1,2}[/.\-]\d{1,2}(?:[/.\-]\d{2,4})?|\d{1,2}\s+[A-Za-z]{3,9}(?:\s+\d{2,4})?)(?=\s|$)""",
    )
    private val fullDate = Regex("""(?<!\d)(\d{4}-\d{2}-\d{2}|\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4})(?!\d)""")
    private val money = Regex("""\(?[-−+]?\d{1,3}(?:,\d{3})*\.\d{2}\)?(?:\s?(?:DR|CR|Dr|Cr)\b|[-+](?=\s|$))?""")

    override fun matches(pages: List<String>) = true

    override fun parse(pages: List<String>, ctx: PdfParseContext): ParsedStatement {
        val lines = pages.flatMap { it.lines() }.map { it.trim() }.filter { it.isNotEmpty() }
        // Year-less rows take their year from the latest full date anywhere in the file (statement date).
        val fullDates = lines.flatMap { line -> fullDate.findAll(line).map { it.value }.toList() }
        val anchor = DateParsing.latestFullDate(fullDates, ctx.dateOrder) ?: ctx.today
        val rows = mutableListOf<ParsedRow>()
        var unreadable = 0
        var dataLines = 0
        var previousBalance: BigDecimal? = null

        for (line in lines) {
            val dm = leadingDate.find(line) ?: continue
            dataLines++
            val date = DateParsing.parse(dm.groupValues[1], ctx.dateOrder)?.resolve(anchor)
            val rest = line.substring(dm.range.last + 1)
            val tokens = money.findAll(rest).toList()
            if (date == null || tokens.isEmpty()) {
                unreadable++
                continue
            }
            val amountToken = if (tokens.size >= 2) tokens[tokens.size - 2] else tokens[0]
            val balance = if (tokens.size >= 2) AmountParsing.parse(tokens.last().value, '.')?.let { if (it.negative) it.magnitude.negate() else it.magnitude } else null
            val cell = AmountParsing.parse(amountToken.value, '.')
            if (cell == null) {
                unreadable++
                continue
            }
            val explicit = amountToken.value.let { v ->
                v.contains('(') || v.trimStart().startsWith("-") || v.trimStart().startsWith("−") || v.endsWith("-") ||
                    v.endsWith("+") || v.trimStart().startsWith("+") || Regex("""(?i)(DR|CR)$""").containsMatchIn(v)
            }
            val type: TxType? = when {
                explicit -> if (cell.negative) TxType.EXPENSE else TxType.INCOME
                balance != null && previousBalance != null -> {
                    val delta = balance.subtract(previousBalance)
                    when {
                        delta.abs().compareTo(cell.magnitude) != 0 -> null
                        delta.signum() < 0 -> TxType.EXPENSE
                        delta.signum() > 0 -> TxType.INCOME
                        else -> null
                    }
                }
                else -> null
            }
            if (balance != null) previousBalance = balance
            if (type == null) {
                unreadable++
                continue
            }
            if (cell.magnitude.signum() == 0) continue
            val minor = AmountParsing.toMinor(cell.magnitude, ctx.currency.decimals)
            if (minor == null) {
                unreadable++
                continue
            }
            val title = collapse(rest.substring(0, amountToken.range.first)).ifEmpty { CsvStatementParser.NO_DESCRIPTION }
            rows += ParsedRow(date, type, minor, title)
        }
        return ParsedStatement(StatementKind.PDF, ctx.fileName, rows, unreadable, dataLines)
    }
}
