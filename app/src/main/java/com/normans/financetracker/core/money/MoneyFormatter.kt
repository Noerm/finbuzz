package com.normans.financetracker.core.money

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.util.Locale

/** Which sign an amount carries on screen (UI.md §1, MoneyText). */
enum class SignStyle {
    /** No sign at all, for neutral amounts such as previews. */
    NONE,

    /** Always `+`. */
    INCOME,

    /** Always `−` (U+2212). */
    EXPENSE,

    /** `−` only when the value is negative (the Balance). */
    BALANCE,
}

/**
 * Formats integer minor units exactly, with no floating point (PRD §6). The currency decides the
 * symbol and decimal places; the phone [locale] decides digit grouping and the decimal separator.
 */
class MoneyFormatter(private val locale: Locale) {

    fun format(
        amountMinor: Long,
        currency: CurrencyInfo,
        symbolAfter: Boolean,
        sign: SignStyle = SignStyle.NONE,
    ): String {
        val negative = when (sign) {
            SignStyle.EXPENSE -> true
            SignStyle.BALANCE -> amountMinor < 0
            else -> false
        }
        val digits = formatNumber(amountMinor, currency.decimals)
        val body = if (symbolAfter) "$digits$NBSP${currency.symbol}" else "${currency.symbol}$NBSP$digits"
        val prefix = when {
            negative -> MINUS
            sign == SignStyle.INCOME -> "+"
            else -> ""
        }
        return prefix + body
    }

    /** Just the number, grouped for the locale, with exactly [decimals] fraction digits. */
    fun formatNumber(amountMinor: Long, decimals: Int): String {
        val magnitude = BigDecimal.valueOf(amountMinor).abs().movePointLeft(decimals)
        return numberFormat(decimals).format(magnitude)
    }

    /** The decimal separator the person sees for this locale. */
    val decimalSeparator: Char get() = DecimalFormatSymbols.getInstance(locale).decimalSeparator

    private fun numberFormat(decimals: Int): DecimalFormat {
        val format = (NumberFormat.getNumberInstance(locale) as? DecimalFormat) ?: DecimalFormat("#,##0.###")
        val symbols = DecimalFormatSymbols.getInstance(locale).apply { zeroDigit = '0' }
        return format.apply {
            decimalFormatSymbols = symbols
            isGroupingUsed = true
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
            roundingMode = RoundingMode.UNNECESSARY
        }
    }

    companion object {
        const val MINUS = "\u2212"
        const val NBSP = "\u00A0"
    }
}
