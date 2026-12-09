package com.normans.financetracker.core.money

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmountInputTest {

    @Test fun jpyRejectsAnyDecimalSeparator() {
        assertTrue(AmountInput.accepts("1240", 0))
        assertFalse(AmountInput.accepts("1240.", 0))
        assertFalse(AmountInput.accepts("12,5", 0))
    }

    @Test fun myrStopsAtTwoFractionDigits() {
        assertTrue(AmountInput.accepts("12.5", 2))
        assertTrue(AmountInput.accepts("12.50", 2))
        assertFalse(AmountInput.accepts("12.505", 2))
    }

    @Test fun commaWorksAsDecimalSeparator() {
        assertEquals(1250L, AmountInput.toMinor("12,5", 2))
    }

    @Test fun onlyOneSeparatorAndNoSignOrLetters() {
        assertFalse(AmountInput.accepts("1.2.3", 2))
        assertFalse(AmountInput.accepts("-5", 2))
        assertFalse(AmountInput.accepts("+5", 2))
        assertFalse(AmountInput.accepts("5a", 2))
        assertFalse(AmountInput.accepts("1 000", 2))
    }

    @Test fun convertsToMinorUnitsWithoutFloatingPoint() {
        assertEquals(1250L, AmountInput.toMinor("12.5", 2))
        assertEquals(1250L, AmountInput.toMinor("12.50", 2))
        assertEquals(1200L, AmountInput.toMinor("12", 2))
        assertEquals(50L, AmountInput.toMinor(".5", 2))
        assertEquals(1240L, AmountInput.toMinor("1240", 0))
        assertEquals(1_240_500L, AmountInput.toMinor("1240.5", 3))
        // 0.1 + 0.2 style errors cannot happen: every digit is kept.
        assertEquals(30L, AmountInput.toMinor("0.30", 2))
    }

    @Test fun emptyInputHasNoValue() {
        assertNull(AmountInput.toMinor("", 2))
        assertNull(AmountInput.toMinor(".", 2))
    }

    @Test fun validationMessagesMatchTheEdgeCases() {
        assertEquals(AmountError.NOT_POSITIVE, AmountInput.validate(null))
        assertEquals(AmountError.NOT_POSITIVE, AmountInput.validate(AmountInput.toMinor("0", 2)))
        assertEquals(AmountError.NOT_POSITIVE, AmountInput.validate(AmountInput.toMinor("0.00", 2)))
        assertNull(AmountInput.validate(AmountInput.toMinor("0.01", 2)))
        assertNull(AmountInput.validate(AmountRules.MAX_MINOR))
        // 13 digits of minor units is more than 12 digits (PRD §12).
        assertEquals(AmountError.TOO_LARGE, AmountInput.validate(AmountInput.toMinor("10000000000.00", 2)))
        assertEquals(AmountError.TOO_LARGE, AmountInput.validate(AmountInput.toMinor("1000000000000", 0)))
    }

    @Test fun typedDigitsAreCappedBeforeTheLongCanOverflow() {
        assertTrue(AmountInput.accepts("9".repeat(15), 0))
        assertFalse(AmountInput.accepts("9".repeat(16), 0))
    }

    @Test fun roundTripsStoredAmountsForTheEditForm() {
        assertEquals("12.50", AmountInput.fromMinor(1250, 2, '.'))
        assertEquals("0,05", AmountInput.fromMinor(5, 2, ','))
        assertEquals("1240", AmountInput.fromMinor(1240, 0, '.'))
        assertEquals(1250L, AmountInput.toMinor(AmountInput.fromMinor(1250, 2, ','), 2))
    }
}
