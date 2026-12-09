package com.normans.financetracker.core.money

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** Minor-unit formatting (agents/kiro.md test list; PRD §8.4 and UI.md §1 examples). */
class MoneyFormatterTest {
    private val en = MoneyFormatter(Locale.forLanguageTag("en-MY"))
    private val de = MoneyFormatter(Locale.GERMANY)
    private val myr = CurrencyCatalog.get("MYR")
    private val eur = CurrencyCatalog.get("EUR")
    private val jpy = CurrencyCatalog.get("JPY")
    private val nbsp = MoneyFormatter.NBSP
    private val minus = MoneyFormatter.MINUS

    @Test fun myrUsesSymbolBeforeAndTwoDecimals() {
        assertEquals("RM${nbsp}1,240.50", en.format(124_050, myr, symbolAfter = false))
    }

    @Test fun eurInGermanLocaleUsesLocaleGroupingAndSymbolAfter() {
        assertEquals("1.240,50$nbsp€", de.format(124_050, eur, symbolAfter = true))
    }

    @Test fun jpyHasNoDecimalPart() {
        assertEquals("¥${nbsp}1,240", en.format(1_240, jpy, symbolAfter = false))
    }

    @Test fun incomeGetsPlusAndExpenseGetsUnicodeMinus() {
        assertEquals("+RM${nbsp}800.00", en.format(80_000, myr, false, SignStyle.INCOME))
        assertEquals("${minus}RM${nbsp}42.10", en.format(4_210, myr, false, SignStyle.EXPENSE))
        assertEquals("${minus}¥${nbsp}320", en.format(320, jpy, false, SignStyle.EXPENSE))
        assertEquals("+800,00$nbsp€", de.format(80_000, eur, true, SignStyle.INCOME))
    }

    @Test fun balanceShowsMinusOnlyWhenNegative() {
        assertEquals("${minus}RM${nbsp}120.00", en.format(-12_000, myr, false, SignStyle.BALANCE))
        assertEquals("RM${nbsp}1,240.50", en.format(124_050, myr, false, SignStyle.BALANCE))
        assertEquals("RM${nbsp}0.00", en.format(0, myr, false, SignStyle.BALANCE))
    }

    @Test fun zeroTotalsKeepTheirSign() {
        assertEquals("+RM${nbsp}0.00", en.format(0, myr, false, SignStyle.INCOME))
        assertEquals("${minus}RM${nbsp}0.00", en.format(0, myr, false, SignStyle.EXPENSE))
    }

    @Test fun threeDecimalCurrencyKeepsAllPlaces() {
        val bhd = CurrencyCatalog.get("BHD")
        assertEquals("BD${nbsp}1,240.500", en.format(1_240_500, bhd, false))
    }

    @Test fun smallAmountsPadTheFraction() {
        assertEquals("RM${nbsp}0.05", en.format(5, myr, false))
        assertEquals("RM${nbsp}0.50", en.format(50, myr, false))
    }

    @Test fun storedMinorUnitsAreReadAsWholeYenAfterACurrencySwitch() {
        // UI.md §9 option (a): RM 1,240.50 is 124050 minor units, which reads as ¥ 124,050.
        assertEquals("¥${nbsp}124,050", en.format(124_050, jpy, false))
    }

    @Test fun largestAllowedAmountFormatsExactly() {
        assertEquals("RM${nbsp}9,999,999,999.99", en.format(AmountRules.MAX_MINOR, myr, false))
    }

    @Test fun digitsAreAsciiEvenForLocalesWithNativeDigits() {
        val arabic = MoneyFormatter(Locale.forLanguageTag("ar-EG"))
        val formatted = arabic.formatNumber(124_050, 2)
        assert(formatted.all { it !in '\u0660'..'\u0669' }) { formatted }
    }
}
