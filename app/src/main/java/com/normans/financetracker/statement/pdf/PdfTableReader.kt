package com.normans.financetracker.statement.pdf

import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.DateParsing
import com.normans.financetracker.statement.StatementHeaders
import com.normans.financetracker.statement.StatementHeaders.Field
import com.normans.financetracker.statement.StatementTable
import kotlin.math.max
import kotlin.math.min

/** A PDF table rebuilt from word positions (Requirement 60). */
data class PdfTableRead(
    val table: StatementTable,
    /** Dated lines with no amount: counted, never guessed (Requirement 52.6). */
    val unreadable: Int,
    /** Figures on the table's own total line, under its debit and credit columns. */
    val totalDebit: String? = null,
    val totalCredit: String? = null,
) {
    val signature: String get() = StatementHeaders.signature(table.header)
}

/**
 * Rebuilds any statement's transaction table from where its words sit (design.md, "Table reader").
 * It finds the heading, splits each line into dates, amounts, and text, puts each piece in its
 * heading's column, starts a row at each date, joins continuation lines to the row above, and stops
 * at a totals or closing-balance line. A repeated heading on a later page continues the table.
 */
object PdfTableReader {
    private val money = Regex(
        """^[(\-−+]?(?:RM|MYR|USD|SGD|EUR|GBP|\$|€|£)?(?:\d{1,3}(?:[,.]\d{3})+|\d+)[.,]\d{2}\)?(?:CR|DR|Cr|Dr|cr|dr|-|\+|−)?$""",
    )
    private val marker = Regex("""^(?:CR|DR|Cr|Dr|cr|dr|-|\+|−)$""")
    private val currencies = setOf("RM", "MYR", "USD", "SGD", "EUR", "GBP", "AUD", "HKD", "IDR", "THB", "JPY", "CNY", "INR", "BND")
    private val months = setOf(
        "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec", "january", "february",
        "march", "april", "june", "july", "august", "september", "october", "november", "december",
    )

    // Labels are matched at the start of a line's text, after normalizing (StatementHeaders.normalize).
    private val openingLabels = listOf(
        "balance b f", "b f balance", "balance brought forward", "brought forward", "beginning balance", "opening balance",
        "previous balance", "previous statement balance", "your previous statement balance", "balance from previous statement",
        "baki awal", "baki pembukaan", "baki terdahulu", "baki penyata terdahulu", "baki dibawa ke hadapan", "baki bawa ke hadapan",
    )
    private val endLabels = listOf(
        "total", "jumlah", "sub total", "subtotal", "grand total", "ending balance", "closing balance", "new balance",
        "baki akhir", "baki penutup",
    )
    private val pageEndLabels = listOf(
        "balance c f", "balance carried forward", "carried forward", "continued", "bersambung", "to be continued",
    )
    // A subtotal inside the table, such as one card's "CHARGES THIS MONTH: 1,987.60" before the next card's rows.
    // It closes the row above without ending the table.
    private val subtotalLabels = listOf("charges this month", "caj bulan ini", "total charges", "jumlah caj")
    private val totalLabels = listOf("total", "jumlah", "sub total", "subtotal")

    fun isMoney(text: String): Boolean = money.matches(text.trim())

    /** A date written as one word: "01/11", "01-11-2026", "2026-11-01", "01-Nov-26". */
    private fun isDateWord(s: String): Boolean {
        if (s.length < 3 || isMoney(s) || s.none(Char::isDigit)) return false
        // "01.11" is an amount on most statements; a dotted date needs its year ("01.11.2026").
        if ('/' !in s && '-' !in s && s.count { it == '.' } < 2 && s.none(Char::isLetter)) return false
        return DateOrder.entries.any { DateParsing.parse(s, it) != null }
    }

    private fun isMonth(s: String?) = s != null && s.trimEnd('.', ',').lowercase() in months

    /** How many words starting at [i] form a date: "01/11" is one, "01 NOV" two, "01 Nov 2026" three. */
    private fun dateLength(w: List<PdfWord>, i: Int): Int {
        val first = w[i].text
        if (isDateWord(first)) return 1
        if (first.length <= 2 && first.all(Char::isDigit) && isMonth(w.getOrNull(i + 1)?.text)) {
            val third = w.getOrNull(i + 2)?.text
            // "01 NOV 02 NOV": the 02 starts the next date, not a year.
            val year = third != null && third.all(Char::isDigit) &&
                (third.length == 4 || (third.length == 2 && !isMonth(w.getOrNull(i + 3)?.text)))
            return if (year) 3 else 2
        }
        return 0
    }

    // --- Pieces: one line split into dates, amounts, and text ---

    private enum class Kind { DATE, MONEY, TEXT }

    private class Piece(val kind: Kind, val words: List<PdfWord>, val anchor: PdfWord = words.first()) {
        val x0: Float get() = words.first().x0
        val x1: Float get() = words.last().x1
        val centre: Float get() = (x0 + x1) / 2
        val text: String get() = words.joinToString(" ") { it.text }
        fun asText() = Piece(Kind.TEXT, words)
    }

    private fun pieces(line: PdfLine): List<Piece> {
        val split = PdfLines.phrases(line).flatMap { split(it.words) }
        val result = mutableListOf<Piece>()
        for (piece in split) {
            val previous = result.lastOrNull()
            if (piece.kind == Kind.TEXT && marker.matches(piece.text)) {
                val letters = piece.text.any(Char::isLetter)
                // A CR or DR set apart from its amount still belongs to it; a lone dash is an empty cell.
                if (previous?.kind == Kind.MONEY && (letters || piece.x0 - previous.x1 <= 3 * max(line.height, 2f))) {
                    result[result.lastIndex] = Piece(Kind.MONEY, previous.words + piece.words, previous.anchor)
                    continue
                }
                if (!letters) continue
            }
            result += piece
        }
        return result
    }

    /** Leading dates, trailing amounts (with their currency and marker), and the text between. */
    private fun split(w: List<PdfWord>): List<Piece> {
        val out = mutableListOf<Piece>()
        var i = 0
        while (i < w.size) {
            val n = dateLength(w, i)
            if (n == 0) break
            out += Piece(Kind.DATE, w.subList(i, i + n))
            i += n
        }
        val tail = ArrayDeque<Piece>()
        var j = w.size
        while (j > i) {
            var k = j - 1
            if (marker.matches(w[k].text) && k - 1 >= i && isMoney(w[k - 1].text)) k--
            if (!isMoney(w[k].text)) break
            val anchor = w[k]
            if (k - 1 >= i && w[k - 1].text.uppercase() in currencies) k--
            tail.addFirst(Piece(Kind.MONEY, w.subList(k, j), anchor))
            j = k
        }
        if (j > i) out += Piece(Kind.TEXT, w.subList(i, j))
        out += tail
        return out
    }

    // --- Heading ---

    private class Column(val name: String, val x0: Float, val x1: Float) {
        val headerField: Field? = StatementHeaders.fieldOf(name)?.first
        val centre: Float get() = (x0 + x1) / 2
        val numeric: Boolean get() = StatementHeaders.isAmountField(headerField)
        val isDate: Boolean get() = headerField == Field.DATE || headerField == Field.DATE_LOW
        val isText: Boolean get() = !numeric && !isDate
    }

    private class Heading(val columns: List<Column>, val firstLine: Int, val lastLine: Int, val bottomY: Float) {
        /** Headings with the same fields in the same order belong to one table, whatever their spelling. */
        val shape: List<String> = columns.map { it.headerField?.name ?: StatementHeaders.key(it.name) }
    }

    private class Draft(var name: String, var x0: Float, var x1: Float)

    private fun candidate(line: PdfLine) = line.words.none { isMoney(it.text) || isDateWord(it.text) }

    private fun stacked(above: PdfLine, below: PdfLine) = below.y - above.y <= 3f * max(max(above.height, below.height), 2f)

    private fun overlap(a0: Float, a1: Float, b0: Float, b1: Float) = min(a1, b1) - max(a0, b0)

    private fun known(cell: String) = StatementHeaders.fieldOf(cell) != null

    /**
     * Joins a heading cell with the one written under it: "Transaction" over "Date" is one name,
     * "Posting Date /" over "Tarikh Pos" two names in two languages, and "Amount" over "(RM)" one name.
     */
    private fun stack(upper: String, lower: String): String {
        val top = upper.trimEnd().removeSuffix("/").trimEnd()
        val last = top.substringAfterLast(" / ")
        val joined = "$last $lower"
        val lowerLatin = StatementHeaders.normalize(lower).isNotEmpty()
        return when {
            known(joined) && (!known(last) || !known(lower)) -> top.dropLast(last.length) + joined
            !lowerLatin || (!known(last) && !known(lower)) -> "$top $lower"
            else -> "$top / $lower"
        }
    }

    private fun merge(lines: List<PdfLine>): List<Draft> {
        val columns = PdfLines.phrases(lines.first()).map { Draft(it.text, it.x0, it.x1) }.toMutableList()
        for (line in lines.drop(1)) {
            for (p in PdfLines.phrases(line)) {
                val target = columns.filter { overlap(it.x0, it.x1, p.x0, p.x1) > 0 }.maxByOrNull { overlap(it.x0, it.x1, p.x0, p.x1) }
                if (target != null) {
                    target.name = stack(target.name, p.text)
                    target.x0 = min(target.x0, p.x0)
                    target.x1 = max(target.x1, p.x1)
                } else {
                    columns += Draft(p.text, p.x0, p.x1)
                }
            }
        }
        return columns.sortedBy { it.x0 }
    }

    /**
     * A line under a heading that only adds to its names: a translation, a second word, or "(RM)".
     * Either every piece is a known name or joins the name above into one, or the line is a
     * translation: pieces sitting under at least two different heading names and at least half of
     * them, whatever the words are ("Tarikh Bil Diterima" under "Posting Date"). A description line
     * has a single piece, and a data line has a date or an amount, so neither is absorbed.
     */
    private fun absorbable(line: PdfLine, columns: List<Draft>): Boolean {
        if (!candidate(line)) return false
        val phrases = PdfLines.phrases(line)
        val targets = phrases.map { p ->
            columns.indices.filter { overlap(columns[it].x0, columns[it].x1, p.x0, p.x1) > 0 }
                .maxByOrNull { overlap(columns[it].x0, columns[it].x1, p.x0, p.x1) }
        }
        if (targets.any { it == null }) return false
        val names = phrases.indices.all { i ->
            val p = phrases[i]
            val above = columns[targets[i]!!]
            known(p.text) || StatementHeaders.normalize(p.text).isEmpty() ||
                known(above.name.trimEnd().removeSuffix("/").substringAfterLast(" / ") + " " + p.text)
        }
        val distinct = targets.toSet().size
        return names || (distinct >= 2 && distinct == targets.size && distinct * 2 >= columns.size)
    }

    private fun headingAt(lines: List<PdfLine>, i: Int): Heading? {
        if (!candidate(lines[i])) return null
        for (span in 1..3) {
            if (i + span > lines.size) break
            if (span > 1 && !(stacked(lines[i + span - 2], lines[i + span - 1]) && candidate(lines[i + span - 1]))) break
            var drafts = merge(lines.subList(i, i + span))
            if (!StatementHeaders.isPdfHeading(drafts.map { it.name })) continue
            var last = i + span - 1
            while (last + 1 < lines.size && last - i < 4 && stacked(lines[last], lines[last + 1]) && absorbable(lines[last + 1], drafts)) {
                last++
                drafts = merge(lines.subList(i, last + 1))
            }
            return Heading(drafts.map { Column(it.name, it.x0, it.x1) }, i, last, lines[last].y)
        }
        return null
    }

    private fun headings(lines: List<PdfLine>): List<Heading> {
        val result = mutableListOf<Heading>()
        var i = 0
        while (i < lines.size) {
            val h = headingAt(lines, i)
            if (h != null) {
                result += h
                i = h.lastLine + 1
            } else {
                i++
            }
        }
        return result
    }

    // --- Columns for each piece ---

    /** The rightmost column that starts at or left of [x], or null. */
    private fun startingBefore(cols: List<Column>, candidates: List<Int>, x: Float, tolerance: Float): Int? =
        candidates.filter { cols[it].x0 <= x + tolerance }.maxByOrNull { cols[it].x0 }

    private fun distance(c: Column, p: Piece): Float = when {
        p.x1 < c.x0 -> c.x0 - p.x1
        p.x0 > c.x1 -> p.x0 - c.x1
        else -> 0f
    }

    private fun nearest(cols: List<Column>, candidates: List<Int>, p: Piece): Int? = candidates.minByOrNull { distance(cols[it], p) }

    /**
     * Amounts go to the rightmost amount column whose heading centre lies left of the amount's right
     * edge, which holds for headings aligned left, right, or centred over right-aligned figures.
     * Dates and text go to the rightmost column that starts at or before them. Returns the column for
     * each piece (null drops it) and the piece as placed: a date or amount outside its columns is text.
     */
    private fun assign(pieces: List<Piece>, cols: List<Column>, height: Float): List<Pair<Piece, Int?>> {
        val numeric = cols.indices.filter { cols[it].numeric }
        val nonNumeric = cols.indices.filter { !cols[it].numeric }
        val text = cols.indices.filter { cols[it].isText }.ifEmpty { nonNumeric }
        val tolerance = max(2f, 0.6f * height)
        fun placeText(p: Piece): Pair<Piece, Int?> {
            val t = if (p.kind == Kind.TEXT) p else p.asText()
            return t to (startingBefore(cols, text, t.x0, tolerance) ?: nearest(cols, text, t))
        }
        return pieces.map { p ->
            when (p.kind) {
                Kind.MONEY -> {
                    val column = numeric.filter { cols[it].centre < p.anchor.x1 + 1f }.maxByOrNull { cols[it].x0 }
                        ?: numeric.firstOrNull { overlap(cols[it].x0, cols[it].x1, p.x0, p.x1) > 0 }
                        ?: nearest(cols, numeric, p)?.takeIf { distance(cols[it], p) <= max(30f, 6 * height) }
                    if (column != null) p to column else placeText(p)
                }
                Kind.DATE -> {
                    val column = startingBefore(cols, nonNumeric, p.x0, tolerance) ?: nearest(cols, nonNumeric, p)
                    if (column != null && cols[column].isDate) p to column else placeText(p)
                }
                Kind.TEXT -> placeText(p)
            }
        }
    }

    // --- Reading ---

    private class Row(columns: Int) {
        val cells = Array(columns) { StringBuilder() }
        var lastY = 0f
    }

    /** Null when no page has a heading; the caller then falls back to the line reader (Requirement 60.8). */
    fun read(pages: List<List<PdfWord>>): PdfTableRead? {
        val lines = pages.map { PdfLines.group(it) }
        val found = lines.map { headings(it) }
        val shapes = found.flatten().map { it.shape }.distinct()
        // A summary box can look like a heading too: the heading that yields the most rows wins.
        return shapes.map { Builder(it).build(lines, found) }.maxByOrNull { it.table.rows.size }
    }

    private class Builder(private val shape: List<String>) {
        private var header: List<Column>? = null
        private val rows = mutableListOf<Row>()
        private var unreadable = 0
        private var opening: String? = null
        private var ended = false
        private var dateRight = Float.NEGATIVE_INFINITY
        private var totalDebit: String? = null
        private var totalCredit: String? = null

        fun build(pages: List<List<PdfLine>>, found: List<List<Heading>>): PdfTableRead {
            for ((p, lines) in pages.withIndex()) {
                val all = found[p]
                val mine = all.filter { it.shape == shape }
                val previous = header
                if (mine.isEmpty()) {
                    // A page without the heading continues the table, unless the table already ended.
                    if (previous != null && !ended) segment(lines, 0, all.firstOrNull()?.firstLine ?: lines.size, previous, null)
                    continue
                }
                for (h in mine) {
                    if (header == null) header = h.columns
                    ended = false
                    val end = all.firstOrNull { it.firstLine > h.lastLine }?.firstLine ?: lines.size
                    // Text right under a repeated heading continues the previous page's last row.
                    segment(lines, h.lastLine + 1, end, h.columns, if (rows.isNotEmpty()) h.bottomY else null)
                }
            }
            val cols = header.orEmpty()
            return PdfTableRead(
                table = StatementTable(cols.map { it.name }, rows.map { r -> r.cells.map { it.toString().trim() } }, opening),
                unreadable = unreadable,
                totalDebit = totalDebit,
                totalCredit = totalCredit,
            )
        }

        private fun segment(lines: List<PdfLine>, from: Int, to: Int, cols: List<Column>, continuationFrom: Float?) {
            var current: Row? = null
            if (continuationFrom != null) {
                current = rows.last().also { it.lastY = continuationFrom }
            }
            val descriptionIndex = cols.indexOfFirst { it.headerField == Field.DESCRIPTION }.takeIf { it >= 0 }
                ?: cols.indexOfFirst { it.isText }
            for (i in from until to) {
                val line = lines[i]
                val placed = assign(pieces(line), cols, line.height)
                if (placed.isEmpty()) continue
                val cells = Array(cols.size) { mutableListOf<Piece>() }
                placed.forEach { (piece, c) -> if (c != null) cells[c] += piece }
                fun cell(c: Int) = cells[c].joinToString(" ") { it.text }
                val label = StatementHeaders.normalize(placed.filter { it.first.kind == Kind.TEXT }.joinToString(" ") { it.first.text })
                val dated = rowStart(placed, cols)
                val amounts = cols.indices.filter { c -> cols[c].numeric && cols[c].headerField != Field.BALANCE && cells[c].any { it.kind == Kind.MONEY } }
                val balance = cols.indices.firstOrNull { c -> cols[c].headerField == Field.BALANCE && cells[c].any { it.kind == Kind.MONEY } }
                val hasMoney = placed.any { it.first.kind == Kind.MONEY }
                when {
                    starts(label, openingLabels) -> {
                        // "Balance B/F 1,000.00" or "YOUR PREVIOUS STATEMENT BALANCE 500.00": not a transaction.
                        // Statements that list the newest row first print it under the rows.
                        if (opening == null) opening = (balance ?: amounts.firstOrNull())?.let(::cell)
                        current = null
                    }
                    dated && amounts.isNotEmpty() -> {
                        val row = Row(cols.size)
                        cols.indices.forEach { row.cells[it].append(cell(it)) }
                        row.lastY = line.y
                        rows += row
                        current = row
                        placed.filter { it.first.kind == Kind.DATE && it.second != null }.forEach { dateRight = max(dateRight, it.first.x1) }
                    }
                    !dated && hasMoney && starts(label, endLabels) -> {
                        if (starts(label, totalLabels)) {
                            cols.indices.forEach { c ->
                                val m = cells[c].filter { it.kind == Kind.MONEY }.joinToString(" ") { it.text }
                                if (m.isNotEmpty() && cols[c].headerField == Field.DEBIT && totalDebit == null) totalDebit = m
                                if (m.isNotEmpty() && cols[c].headerField == Field.CREDIT && totalCredit == null) totalCredit = m
                            }
                        }
                        ended = true
                        return
                    }
                    rows.isNotEmpty() && starts(label, pageEndLabels) -> return // "Balance C/F": the table goes on
                    !dated && starts(label, subtotalLabels) -> current = null
                    dated -> {
                        unreadable++ // A dated line without an amount: counted, never guessed.
                        current = null
                    }
                    rows.isEmpty() && balance != null && amounts.isEmpty() && opening == null -> opening = cell(balance)
                    current != null && descriptionIndex >= 0 && continues(line, placed, current) -> {
                        placed.forEach { (piece, c) ->
                            if (c == null || piece.kind != Kind.TEXT) return@forEach
                            val target = current.cells[c]
                            if (target.isNotEmpty()) target.append(if (c == descriptionIndex) " · " else " ")
                            target.append(piece.text)
                        }
                        current.lastY = line.y
                    }
                    else -> current = null
                }
            }
        }

        /** A row starts at a date in a date column, with nothing before it but columns to its left. */
        private fun rowStart(placed: List<Pair<Piece, Int?>>, cols: List<Column>): Boolean {
            val at = placed.indexOfFirst { (p, c) -> p.kind == Kind.DATE && c != null && cols[c].isDate }
            if (at < 0) return false
            val column = placed[at].second!!
            return placed.take(at).all { (_, c) -> c == null || c < column }
        }

        /** Text close under the row's last line, right of the date column, with no amount. */
        private fun continues(line: PdfLine, placed: List<Pair<Piece, Int?>>, row: Row): Boolean {
            if (placed.any { it.first.kind == Kind.MONEY }) return false
            if (line.x0 <= dateRight) return false
            // A row's lines sit about two glyph heights apart; a footer sits much further down.
            return line.y - row.lastY <= 3.5f * max(line.height, 2f)
        }
    }

    private fun starts(label: String, labels: List<String>) = labels.any { label == it || label.startsWith("$it ") }
}
