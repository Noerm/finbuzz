package com.normans.financetracker.statement

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Task 6.6: column choices to and from a stored layout, by heading name. */
class StoredLayoutsTest {
    private val now = Instant.parse("2026-12-11T04:00:00Z")
    private fun source(header: List<String>, kind: StatementKind = StatementKind.PDF, card: Boolean = false) =
        ColumnSource(kind, StatementTable(header, listOf(header.map { "" })), card)

    @Test fun repeatedHeadingNamesAreNumberedSoEachKeepsItsColumn() {
        val header = listOf("Date", "Date", "Description", "Amount (RM)")
        assertEquals(listOf("date", "date#2", "description", "amount"), header.indices.map { StoredLayouts.columnName(header, it) })
        assertEquals(1, StoredLayouts.indexOf(header, "date#2"))
    }

    @Test fun everyLayoutRoundTrips() {
        val header = listOf("Posting Date", "Transaction Date", "Description", "Debit", "Credit", "Amount", "Balance")
        val src = source(header, card = true)
        listOf(
            AmountColumns.Split(3, 4),
            AmountColumns.Signed(5),
            AmountColumns.Balance(5, 6, owed = true),
            AmountColumns.ChargesUnlessCredit(5),
        ).forEach { amounts ->
            val mapping = ColumnMapping(1, 2, amounts, DateOrder.DMY)
            val entity = StoredLayouts.toEntity(src, mapping, "id", now, now)
            assertEquals("posting date|transaction date|description|debit|credit|amount|balance", entity.signature)
            assertEquals(mapping, StoredLayouts.toMapping(entity, src))
        }
    }

    @Test fun aLayoutWhoseColumnIsMissingIsNotApplied() {
        val src = source(listOf("Date", "Description", "Amount"))
        val entity = StoredLayouts.toEntity(src, ColumnMapping(0, 1, AmountColumns.Signed(2), DateOrder.DMY), "id", now, now)
        assertNull(StoredLayouts.toMapping(entity.copy(amountColumn = "debit"), src))
        assertNull(StoredLayouts.toMapping(entity.copy(amountLayout = "unknown"), src))
    }

    @Test fun onlyRealHeadingsAreStored() {
        assertTrue(StoredLayouts.canStore(StatementTable(listOf("Tarikh", "Keterangan", "Amaun", ""), emptyList())))
        assertFalse(StoredLayouts.canStore(StatementTable(listOf("Opening balance", "1000.00", ""), emptyList())))
        assertFalse(StoredLayouts.canStore(StatementTable(listOf("03/11/2026", "GRAB FOOD", "12.50"), emptyList())))
    }
}
