package com.normans.financetracker.statement

import com.normans.financetracker.core.money.AmountRules
import com.normans.financetracker.core.money.CurrencyCatalog
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DateTimeException
import java.time.LocalDate
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

/** Order of day, month, and year in numeric dates. Month-name dates parse under any order. */
enum class DateOrder(val label: String) {
    DMY("DD/MM/YYYY"),
    MDY("MM/DD/YYYY"),
    YMD("YYYY-MM-DD");

    companion object {
        /** The order the phone locale writes short dates in. */
        fun forLocale(locale: Locale): DateOrder {
            val pattern = runCatching {
                DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.SHORT, null, IsoChronology.INSTANCE, locale)
            }.getOrDefault("dd/MM/y")
            val d = pattern.indexOf('d')
            val m = pattern.indexOf('M')
            val y = pattern.indexOf('y')
            return when {
                y in 0 until minOf(d, m) -> YMD
                d in 0 until m -> DMY
                else -> MDY
            }
        }
    }
}

/** A date as written: the year may be missing (common in statements, e.g. `03/11`). */
data class PartialDate(val day: Int, val month: Int, val year: Int?) {
    /** Year-less dates take the anchor's year, or the year before when they fall after the anchor. */
    fun resolve(anchor: LocalDate): LocalDate? = try {
        if (year != null) {
            LocalDate.of(year, month, day)
        } else {
            val afterAnchor = month > anchor.monthValue || (month == anchor.monthValue && day > anchor.dayOfMonth)
            LocalDate.of(if (afterAnchor) anchor.year - 1 else anchor.year, month, day)
        }
    } catch (e: DateTimeException) {
        null
    }
}

object DateParsing {
    private val months: Map<String, Int> = buildMap {
        val names = listOf(
            "january", "february", "march", "april", "may", "june",
            "july", "august", "september", "october", "november", "december",
        )
        names.forEachIndexed { i, n ->
            put(n, i + 1)
            put(n.take(3), i + 1)
        }
        put("sept", 9)
    }
    private val trailingTime = Regex("""(?:[T\s]+\d{1,2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:\s*[AaPp][Mm])?(?:Z|[+-]\d{2}:?\d{2})?)$""")
    private val splitter = Regex("""[/\-.\s,]+""")

    /** Parses one cell in [order], or null. The day must be valid for its month. */
    fun parse(raw: String, order: DateOrder): PartialDate? {
        val text = raw.trim().replace(trailingTime, "").trim()
        if (text.isEmpty() || text.length > 30) return null
        val tokens = text.split(splitter).filter { it.isNotEmpty() }
        if (tokens.size !in 2..3) return null
        val monthIndex = tokens.indexOfFirst { it.lowercase() in months }
        val date = if (monthIndex >= 0) {
            val month = months.getValue(tokens[monthIndex].lowercase())
            val numbers = tokens.filterIndexed { i, _ -> i != monthIndex }.map { it.toIntOrNull() ?: return null }
            when (numbers.size) {
                1 -> PartialDate(numbers[0], month, null)
                2 -> if (tokens[0].length == 4 && monthIndex == 1) {
                    PartialDate(numbers[1], month, numbers[0])
                } else {
                    PartialDate(numbers[0], month, fullYear(numbers[1], tokens.filterIndexed { i, _ -> i != monthIndex }[1]))
                }
                else -> return null
            }
        } else {
            if (tokens.any { t -> t.any { !it.isDigit() } }) return null
            val n = tokens.map { it.toInt() }
            when (tokens.size) {
                2 -> when (order) {
                    DateOrder.DMY -> PartialDate(n[0], n[1], null)
                    DateOrder.MDY -> PartialDate(n[1], n[0], null)
                    DateOrder.YMD -> return null
                }
                else -> when (order) {
                    DateOrder.YMD -> if (tokens[0].length == 4) PartialDate(n[2], n[1], n[0]) else return null
                    DateOrder.DMY -> if (tokens[2].length in listOf(2, 4)) PartialDate(n[0], n[1], fullYear(n[2], tokens[2])) else return null
                    DateOrder.MDY -> if (tokens[2].length in listOf(2, 4)) PartialDate(n[1], n[0], fullYear(n[2], tokens[2])) else return null
                }
            }
        }
        if (date.month !in 1..12 || date.day !in 1..31) return null
        // Validate the day for its month (using a leap year when the year is unknown).
        return try {
            LocalDate.of(date.year ?: 2024, date.month, date.day)
            date
        } catch (e: DateTimeException) {
            null
        }
    }

    private fun fullYear(value: Int, token: String): Int = if (token.length <= 2) 2000 + value else value

    /** The latest full date among [cells] for any order, used as the year anchor. */
    fun latestFullDate(cells: List<String>, order: DateOrder): LocalDate? =
        cells.mapNotNull { parse(it, order) }.filter { it.year != null }.mapNotNull { it.resolve(LocalDate.MIN) }.maxOrNull()

    data class Inference(val order: DateOrder?, val candidates: List<DateOrder>, val parsed: Int)

    /**
     * Picks the order that parses the most cells. When two orders tie and give different dates (every
     * day is 12 or less), the order is ambiguous and the person confirms it (design.md, CSV step 5).
     */
    fun infer(cells: List<String>): Inference {
        val nonEmpty = cells.filter { it.isNotBlank() }
        val results = DateOrder.entries.associateWith { order -> nonEmpty.map { parse(it, order) } }
        val counts = results.mapValues { (_, list) -> list.count { it != null } }
        val max = counts.values.maxOrNull() ?: 0
        if (max == 0) return Inference(null, emptyList(), 0)
        val best = counts.filterValues { it == max }.keys.toList()
        if (best.size == 1) return Inference(best.single(), best, max)
        val first = results.getValue(best[0])
        val allSame = best.drop(1).all { results.getValue(it) == first }
        return Inference(if (allSame) best[0] else null, best, max)
    }
}

/** How an amount showed its direction, if it did (Requirement 61). */
enum class Marker(val moneyOut: Boolean?) {
    NONE(null),
    MINUS(true),
    PARENS(true),
    DR(true),
    PLUS(false),
    CR(false),
}

/** A parsed amount cell: magnitude, sign, any currency marker, and the direction marker it carried. */
data class AmountCell(val magnitude: BigDecimal, val negative: Boolean, val currency: String?, val marker: Marker = Marker.NONE)

object AmountParsing {
    private val symbols = listOf("S$", "RM", "US$", "A$", "C$", "HK$", "NZ$", "€", "£", "¥", "$", "₹", "฿", "₱", "₩", "Rp")
    private val markers = Regex("""(?i)\s*(DR|CR)\.?$""")

    /** Parses [raw] using [decimal] as the decimal separator. Blank → null; garbage → null with [isBlank] false. */
    fun parse(raw: String, decimal: Char): AmountCell? {
        var s = raw.trim().replace('\u2212', '-')
        if (s.isEmpty()) return null
        var negative = false
        var currency: String? = null
        var marker = Marker.NONE

        markers.find(s)?.let { m ->
            negative = m.groupValues[1].equals("DR", ignoreCase = true)
            marker = if (negative) Marker.DR else Marker.CR
            s = s.substring(0, m.range.first).trim()
        }
        if (s.startsWith("(") && s.endsWith(")")) {
            negative = true
            marker = Marker.PARENS
            s = s.substring(1, s.length - 1).trim()
        }
        // Currency code or symbol before or after the number.
        Regex("""^([A-Za-z]{3})\s*(?=[\d(+\-.,])""").find(s)?.let { m ->
            if (CurrencyCatalog.find(m.groupValues[1]) != null) {
                currency = m.groupValues[1].uppercase(); s = s.substring(m.range.last + 1).trim()
            }
        }
        Regex("""(?<=[\d.,])\s*([A-Za-z]{3})$""").find(s)?.let { m ->
            if (CurrencyCatalog.find(m.groupValues[1]) != null) {
                currency = m.groupValues[1].uppercase(); s = s.substring(0, m.range.first).trim()
            }
        }
        for (sym in symbols) {
            if (s.startsWith(sym) || s.startsWith("-$sym") || s.startsWith("+$sym")) {
                currency = currency ?: sym
                s = s.replaceFirst(sym, "").trim()
                break
            }
            if (s.endsWith(sym)) {
                currency = currency ?: sym
                s = s.removeSuffix(sym).trim()
                break
            }
        }
        when {
            s.startsWith("-") -> { negative = true; marker = Marker.MINUS; s = s.substring(1).trim() }
            s.startsWith("+") -> { marker = Marker.PLUS; s = s.substring(1).trim() }
            s.endsWith("-") -> { negative = true; marker = Marker.MINUS; s = s.dropLast(1).trim() }
            s.endsWith("+") -> { marker = Marker.PLUS; s = s.dropLast(1).trim() }
        }
        if (s.isEmpty() || !s.any { it.isDigit() }) return null
        if (!s.all { it.isDigit() || it == '.' || it == ',' || it == ' ' || it == '\u00A0' || it == '\u202F' || it == '\'' }) return null
        s = s.filterNot { it == ' ' || it == '\u00A0' || it == '\u202F' || it == '\'' }
        val grouping = if (decimal == '.') ',' else '.'
        s = s.replace(grouping.toString(), "")
        if (decimal == ',') s = s.replace(',', '.')
        if (s.count { it == '.' } > 1) return null
        val value = s.toBigDecimalOrNull() ?: return null
        return AmountCell(value, negative, currency, marker)
    }

    /** True when [raw] has visible content (used to tell an empty cell from an unreadable one). */
    fun hasContent(raw: String) = raw.isNotBlank()

    /**
     * Decides the decimal separator for a whole column: a separator followed by exactly the currency's
     * decimal places votes "decimal", one followed by three digits votes "grouping". Falls back to the
     * phone locale's separator.
     */
    fun inferDecimalSeparator(cells: List<String>, decimals: Int, localeDecimal: Char): Char {
        var dot = 0
        var comma = 0
        for (raw in cells) {
            val s = raw.filter { it.isDigit() || it == '.' || it == ',' }
            val lastDot = s.lastIndexOf('.')
            val lastComma = s.lastIndexOf(',')
            when {
                lastDot >= 0 && lastComma >= 0 -> if (lastDot > lastComma) dot++ else comma++
                lastDot >= 0 || lastComma >= 0 -> {
                    val sep = if (lastDot >= 0) '.' else ','
                    val count = s.count { it == sep }
                    val after = s.length - s.lastIndexOf(sep) - 1
                    val votesDecimal = count == 1 && after in 1..maxOf(decimals, 2) && !(after == 3 && decimals != 3)
                    val votesGrouping = count > 1 || (after == 3 && decimals != 3)
                    if (votesDecimal) { if (sep == '.') dot++ else comma++ }
                    if (votesGrouping) { if (sep == '.') comma++ else dot++ }
                }
            }
        }
        return when {
            dot > comma -> '.'
            comma > dot -> ','
            else -> if (localeDecimal == ',') ',' else '.'
        }
    }

    /** Exact minor units, or null when digits would be lost or the amount is above the 12-digit limit. */
    fun toMinor(value: BigDecimal, decimals: Int): Long? = try {
        // BigInteger.longValueExact needs API 31; compare against the limit first instead (minSdk 26).
        val unscaled = value.abs().setScale(decimals, RoundingMode.UNNECESSARY).unscaledValue()
        if (unscaled > java.math.BigInteger.valueOf(AmountRules.MAX_MINOR)) null else unscaled.toLong()
    } catch (e: ArithmeticException) {
        null
    }
}
