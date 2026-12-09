package com.normans.financetracker.core.money

/** Limits shared by manual entry and imports (PRD §12). */
object AmountRules {
    /** Largest amount with 12 digits in minor units. */
    const val MAX_MINOR = 999_999_999_999L

    /** Typed digits are capped well below the `Long` limit; validation then reports "too large". */
    const val MAX_TYPED_DIGITS = 15
}

enum class AmountError { NOT_POSITIVE, TOO_LARGE }

/**
 * Text rules for the amount field: digits plus at most one decimal separator (`.` or `,`, because
 * grouping is never typed), no separator for 0-decimal currencies, never more fraction digits than
 * the currency allows, and no sign. Conversion to minor units is pure string arithmetic.
 */
object AmountInput {

    /** True when [text] is an acceptable state of the field for a currency with [decimals] places. */
    fun accepts(text: String, decimals: Int): Boolean {
        var separators = 0
        var digits = 0
        var fractionDigits = 0
        for (ch in text) {
            when {
                ch in '0'..'9' -> {
                    digits++
                    if (separators == 1) fractionDigits++
                }
                ch == '.' || ch == ',' -> separators++
                else -> return false
            }
        }
        if (separators > 1) return false
        if (separators == 1 && decimals == 0) return false
        if (fractionDigits > decimals) return false
        return digits <= AmountRules.MAX_TYPED_DIGITS
    }

    /** Minor units for accepted [text], or null when there is no digit at all. */
    fun toMinor(text: String, decimals: Int): Long? {
        if (!accepts(text, decimals)) return null
        val sep = text.indexOfFirst { it == '.' || it == ',' }
        val whole = if (sep >= 0) text.substring(0, sep) else text
        val fraction = if (sep >= 0) text.substring(sep + 1) else ""
        if (whole.isEmpty() && fraction.isEmpty()) return null
        val digits = (whole.ifEmpty { "0" } + fraction.padEnd(decimals, '0')).trimStart('0')
        return if (digits.isEmpty()) 0L else digits.toLong()
    }

    /** Field text for an existing amount, using [separator] (the locale's decimal separator). */
    fun fromMinor(amountMinor: Long, decimals: Int, separator: Char): String {
        if (decimals == 0) return amountMinor.toString()
        val raw = amountMinor.toString().padStart(decimals + 1, '0')
        return raw.dropLast(decimals) + separator + raw.takeLast(decimals)
    }

    /** Validation run when the person taps Save (UI.md §5). */
    fun validate(amountMinor: Long?): AmountError? = when {
        amountMinor == null || amountMinor <= 0 -> AmountError.NOT_POSITIVE
        amountMinor > AmountRules.MAX_MINOR -> AmountError.TOO_LARGE
        else -> null
    }
}
