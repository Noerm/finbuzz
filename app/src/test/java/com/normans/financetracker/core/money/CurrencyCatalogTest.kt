package com.normans.financetracker.core.money

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CurrencyCatalogTest {

    @Test fun pickerStartsWithThePinnedSixThenAToZ() {
        val order = CurrencyCatalog.pickerOrder().map { it.code }
        assertEquals(listOf("MYR", "USD", "EUR", "GBP", "SGD", "JPY"), order.take(6))
        val rest = order.drop(6)
        assertEquals(rest.sorted(), rest)
        assertEquals(order.size, order.toSet().size)
    }

    @Test fun decimalPlacesFollowIso4217() {
        assertEquals(2, CurrencyCatalog.get("MYR").decimals)
        assertEquals(0, CurrencyCatalog.get("JPY").decimals)
        assertEquals(3, CurrencyCatalog.get("KWD").decimals)
    }

    @Test fun defaultSymbolPositionMatchesThePrdExamples() {
        assertFalse(CurrencyCatalog.get("MYR").symbolAfterByDefault)
        assertTrue(CurrencyCatalog.get("EUR").symbolAfterByDefault)
    }

    @Test fun unknownCodesFallBackToMyr() {
        assertEquals("MYR", CurrencyCatalog.get("XXX").code)
        assertEquals("MYR", CurrencyCatalog.get(null).code)
    }

    @Test fun searchMatchesCodeOrName() {
        assertEquals("JPY", CurrencyCatalog.search("yen").single().code)
        assertTrue(CurrencyCatalog.search("ringgit").any { it.code == "MYR" })
        assertTrue(CurrencyCatalog.search("xyz").isEmpty())
    }

    @Test fun everyEntryIsWellFormed() {
        CurrencyCatalog.all.forEach {
            assertEquals(3, it.code.length)
            assertTrue(it.decimals in 0..3)
            assertTrue(it.symbol.isNotBlank())
        }
    }
}
