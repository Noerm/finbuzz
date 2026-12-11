package com.normans.financetracker.statement

import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.pdf.PdfDocumentText
import com.normans.financetracker.statement.pdf.PdfLine
import com.normans.financetracker.statement.pdf.PdfLines
import com.normans.financetracker.statement.pdf.PdfTableRead
import com.normans.financetracker.statement.pdf.PdfTableReader
import com.normans.financetracker.statement.pdf.PdfWord
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The year anchor for dates written without a year (Requirement 60.7). */
object StatementDates {
    private val labels = listOf(
        "statement date", "tarikh penyata", "statement as at", "statement as of", "date of statement", "penyata pada",
    )
    private const val MONTH = "(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?"
    private val dates = Regex(
        "(?i)(?<![\\d/.\\-])(\\d{4}-\\d{1,2}-\\d{1,2}|\\d{1,2}[/.\\-]\\d{1,2}[/.\\-]\\d{2,4}|\\d{1,2}[\\s\\-]+$MONTH[\\s\\-,]+\\d{2,4}|" +
            "$MONTH\\s+\\d{1,2},?\\s+\\d{4})(?![\\d/.\\-])",
    )

    private fun full(s: String, order: DateOrder): LocalDate? =
        DateParsing.parse(s, order)?.takeIf { it.year != null }?.resolve(LocalDate.MIN)

    /** The first full date after a "Statement Date" or "Tarikh Penyata" label, within a few lines. */
    fun statementDate(text: String, order: DateOrder): LocalDate? {
        val lower = text.lowercase()
        for (label in labels) {
            var at = lower.indexOf(label)
            while (at >= 0) {
                val start = at + label.length
                val window = text.substring(start, min(text.length, start + 160))
                dates.findAll(window).firstNotNullOfOrNull { full(it.value, order) }?.let { return it }
                at = lower.indexOf(label, at + 1)
            }
        }
        return null
    }

    fun latestFullDate(text: String, order: DateOrder): LocalDate? =
        dates.findAll(text).mapNotNull { full(it.value, order) }.maxOrNull()

    // Numeric dates only. "10.30" is an amount or a time, so dotted dates need all three parts.
    private val numeric = Regex("""(?<![\d/.\-])(\d{1,2}[/\-]\d{1,2}(?:[/\-]\d{2,4})?|\d{1,2}\.\d{1,2}\.\d{2,4})(?![\d/.\-])""")

    /**
     * The order of day and month across every numeric date the statement prints, such as its
     * statement date; null when they don't settle it. A bank writes its dates one way throughout.
     */
    fun order(text: String): DateOrder? = DateParsing.infer(numeric.findAll(text).map { it.value }.toList()).order

    /** The statement date when the file shows one, otherwise the latest full date in the file. */
    fun anchor(text: String, order: DateOrder): LocalDate? = statementDate(text, order) ?: latestFullDate(text, order)
}

/** The totals a statement prints, in minor units; null where the statement shows none. */
data class PrintedTotals(val debit: Long? = null, val credit: Long? = null, val opening: Long? = null, val closing: Long? = null)

/** The Preview's totals line (Requirement 64). */
sealed interface TotalsCheck {
    data object Matches : TotalsCheck

    /** [differenceMinor] is the largest gap among the comparisons that failed. */
    data class Mismatch(val differenceMinor: Long) : TotalsCheck
}

/**
 * Finds labelled totals in English and Malay by where they sit on the page (design.md, "Totals
 * check"): the figure to the right of the label on its line, or the figure under it within a few
 * lines, as in a summary box.
 */
object StatementTotals {
    private enum class Kind { DEBIT, CREDIT, OPENING, CLOSING }

    private val labels: Map<Kind, List<String>> = mapOf(
        Kind.DEBIT to listOf(
            "total debit", "total debits", "total withdrawal", "total withdrawals", "total money out", "total paid out",
            "jumlah debit", "jumlah pengeluaran",
        ),
        Kind.CREDIT to listOf(
            "total credit", "total credits", "total deposit", "total deposits", "total money in", "total paid in",
            "jumlah kredit", "jumlah deposit", "jumlah simpanan",
        ),
        Kind.OPENING to listOf(
            "opening balance", "beginning balance", "previous balance", "previous statement balance",
            "your previous statement balance", "balance b f", "balance brought forward", "baki awal", "baki pembukaan",
            "baki terdahulu", "baki penyata terdahulu",
        ),
        Kind.CLOSING to listOf("closing balance", "ending balance", "new balance", "baki akhir", "baki penutup"),
    )
    private val marker = Regex("""^(?:CR|DR|Cr|Dr|cr|dr)$""")
    private val currencies = setOf("RM", "MYR", "USD", "SGD", "EUR", "GBP")

    private fun kindOf(label: String): Kind? {
        val text = StatementHeaders.normalize(label)
        if (text.isEmpty()) return null
        return labels.entries.firstOrNull { (_, list) -> list.any { text == it || text.startsWith("$it ") } }?.key
    }

    private fun isTrailing(w: PdfWord) = PdfTableReader.isMoney(w.text) || marker.matches(w.text) || w.text.uppercase() in currencies

    private class Label(val kind: Kind, val x0: Float, val x1: Float, val line: Int, val after: List<PdfWord>)

    fun find(document: PdfDocumentText, decimals: Int, card: Boolean): PrintedTotals {
        val found = HashMap<Kind, Long>()
        for (words in document.words) {
            val lines = PdfLines.group(words)
            for ((li, line) in lines.withIndex()) {
                for (label in labelsOn(line, li)) {
                    if (label.kind in found) continue
                    val value = sameLine(label) ?: below(label, lines) ?: continue
                    val minor = minor(value, decimals, card, balance = label.kind == Kind.OPENING || label.kind == Kind.CLOSING) ?: continue
                    found[label.kind] = minor
                }
            }
        }
        return PrintedTotals(found[Kind.DEBIT], found[Kind.CREDIT], found[Kind.OPENING], found[Kind.CLOSING])
    }

    /** Labels at the start of a phrase; the amounts that close the phrase stay with the line. */
    private fun labelsOn(line: PdfLine, index: Int): List<Label> {
        val phrases = PdfLines.phrases(line)
        val result = mutableListOf<Label>()
        for ((pi, p) in phrases.withIndex()) {
            val words = p.words.dropLastWhile(::isTrailing)
            if (words.isEmpty()) continue
            val kind = kindOf(words.joinToString(" ") { it.text }) ?: continue
            val rest = p.words.drop(words.size) + phrases.drop(pi + 1).takeWhile { q ->
                kindOf(q.words.dropLastWhile(::isTrailing).joinToString(" ") { it.text }) == null
            }.flatMap { it.words }
            result += Label(kind, words.first().x0, words.last().x1, index, rest)
        }
        return result
    }

    /** The first amount after the label on its line, with a CR or DR that follows it. */
    private fun sameLine(label: Label): String? {
        val i = label.after.indexOfFirst { PdfTableReader.isMoney(it.text) }
        if (i < 0) return null
        val next = label.after.getOrNull(i + 1)?.text
        return if (next != null && marker.matches(next)) label.after[i].text + next else label.after[i].text
    }

    /** An amount under the label, within three lines, overlapping the label's width. */
    private fun below(label: Label, lines: List<PdfLine>): String? {
        val top = lines[label.line]
        val width = label.x1 - label.x0
        val left = label.x0 - 0.2f * width
        val right = label.x1 + 0.2f * width
        for (line in lines.subList(label.line + 1, min(lines.size, label.line + 4))) {
            if (line.y - top.y > 6f * max(top.height, 2f)) break
            val hit = line.words.filter { PdfTableReader.isMoney(it.text) && min(it.x1, right) - max(it.x0, left) > 0 }
                .maxByOrNull { min(it.x1, right) - max(it.x0, left) }
            if (hit != null) return hit.text
        }
        return null
    }

    /** Balances can be negative: in credit on a card (CR), overdrawn on an account (DR, minus). */
    private fun minor(text: String, decimals: Int, card: Boolean, balance: Boolean): Long? {
        val decimal = AmountParsing.inferDecimalSeparator(listOf(text), decimals, '.')
        val cell = AmountParsing.parse(text, decimal) ?: return null
        val value = AmountParsing.toMinor(cell.magnitude, decimals) ?: return null
        val negative = when {
            !balance -> false
            card -> cell.marker == Marker.CR || cell.marker == Marker.MINUS || cell.marker == Marker.PARENS
            else -> cell.negative
        }
        return if (negative) -value else value
    }

    /** Fills totals the labels didn't give from the table's own total line, under its debit and credit columns. */
    fun withTable(printed: PrintedTotals, read: PdfTableRead?, decimals: Int): PrintedTotals {
        if (read == null) return printed
        return printed.copy(
            debit = printed.debit ?: read.totalDebit?.let { minor(it, decimals, card = false, balance = false) },
            credit = printed.credit ?: read.totalCredit?.let { minor(it, decimals, card = false, balance = false) },
        )
    }

    /** Requirement 64: sums of all parsed rows, checked or not, against what the statement prints. */
    fun check(printed: PrintedTotals, rows: List<ParsedRow>): TotalsCheck? {
        val debit = rows.filter { it.type == TxType.EXPENSE }.sumOf { it.amountMinor }
        val credit = rows.filter { it.type == TxType.INCOME }.sumOf { it.amountMinor }
        val gaps = buildList {
            printed.debit?.let { add(abs(it - debit)) }
            printed.credit?.let { add(abs(it - credit)) }
            if (printed.opening != null && printed.closing != null) {
                // Either sign: a card statement's balance is money owed, so charges raise it.
                val change = printed.closing - printed.opening
                val net = credit - debit
                add(min(abs(change - net), abs(change + net)))
            }
        }
        if (gaps.isEmpty()) return null
        val worst = gaps.max()
        return if (worst == 0L) TotalsCheck.Matches else TotalsCheck.Mismatch(worst)
    }
}
