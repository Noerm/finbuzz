package com.normans.financetracker.statement

import com.normans.financetracker.data.db.StoredEntryRow
import com.normans.financetracker.domain.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** CSV duplicate detection (agents/kiro.md test list; PRD §10). */
class DuplicateDetectionTest {
    private val nov3 = LocalDate.of(2026, 11, 3)

    private fun stored(title: String, amount: Long, date: LocalDate = nov3, hash: String? = null, id: String = title) =
        StoredEntryRow(id, title, date, amount, hash)

    private fun row(title: String, amount: Long, date: LocalDate = nov3, type: TxType = TxType.EXPENSE) =
        ParsedRow(date, type, amount, title)

    private fun isDup(stored: List<StoredEntryRow>, row: ParsedRow) =
        DuplicateDetector(stored).match(row, SourceHash.of(row, 0)) != null

    @Test fun sameDateAmountAndTitleMatch() {
        assertTrue(isDup(listOf(stored("Grocery", 4_210)), row("Grocery", 4_210)))
    }

    @Test fun differentDateAmountOrTitleDoNotMatch() {
        val s = listOf(stored("Grocery", 4_210))
        assertFalse(isDup(s, row("Grocery", 4_210, date = nov3.plusDays(1))))
        assertFalse(isDup(s, row("Grocery", 4_211)))
        assertFalse(isDup(s, row("Pharmacy", 4_210)))
    }

    @Test fun typeDoesNotMatterOnlyTheAbsoluteAmount() {
        assertTrue(isDup(listOf(stored("Refund shop", 1_000)), row("Refund shop", 1_000, type = TxType.INCOME)))
    }

    @Test fun normalizationTrimsCollapsesWhitespaceAndFoldsCase() {
        assertEquals("grab food", TitleNormalizer.normalize("  GRAB \t  Food\u00A0 "))
        assertTrue(isDup(listOf(stored("grab food", 1_250)), row("  GRAB \u00A0 FOOD ", 1_250)))
        assertTrue(TitleNormalizer.titlesMatch("STRASSE", "straße"))
    }

    @Test fun containmentNeedsBothTitlesToHaveAtLeastEightCharacters() {
        // "tng reload" (10) contains "tng relo" (8): both are at least 8, so they match.
        assertTrue(TitleNormalizer.titlesMatch("TNG RELOAD", "tng relo"))
        // "salary nov" contains "salary", but "salary" has 6 characters, so no match (design.md note).
        assertFalse(TitleNormalizer.titlesMatch("SALARY NOV", "Salary"))
        // 7 characters on one side: no match even though it is contained.
        assertFalse(TitleNormalizer.titlesMatch("KEDAI MAKAN", "kedai m"))
        // Exactly 8 on both sides with containment both ways is just equality.
        assertTrue(TitleNormalizer.titlesMatch("GRABFOOD", "grabfood"))
        assertTrue(TitleNormalizer.titlesMatch("GRABFOOD KL", "grabfood"))
    }

    @Test fun manualNotificationAndImportedRowsAreAllCompared() {
        // StoredEntryRow carries no source: every stored transaction in the range is a candidate.
        val s = listOf(stored("Grocery", 4_210, id = "manual"), stored("Kedai A", 1_250, id = "captured"))
        assertTrue(isDup(s, row("Grocery", 4_210)))
        assertTrue(isDup(s, row("Kedai A", 1_250)))
    }

    @Test fun sourceHashCatchesARowWhoseTitleWasEditedInAnEarlierImport() {
        val original = row("GRAB*FOOD 1234", 1_250)
        val hash = SourceHash.of(original, 0)
        val s = listOf(stored("Lunch with team", 1_250, hash = hash))
        val match = DuplicateDetector(s).match(original, hash)
        assertNotNull(match)
        assertEquals("Lunch with team", match!!.title)
    }

    @Test fun identicalRowsInOneFileGetDistinctHashes() {
        val rows = listOf(row("Coffee", 500), row("Coffee", 500), row("Coffee", 600))
        val hashes = SourceHash.all(rows)
        assertEquals(3, hashes.toSet().size)
        assertEquals(hashes, SourceHash.all(rows)) // stable across runs
    }

    @Test fun firstImportChecksBothIdenticalRowsAndSecondImportUnchecksBoth() {
        val parsed = ParsedStatement(StatementKind.CSV, "a.csv", listOf(row("Coffee", 500), row("Coffee", 500)), 0, 2)
        val first = ImportPlanner.plan(parsed, emptyList())
        assertTrue(first.rows.all { it.checked })
        // Pretend the first import saved both rows.
        val saved = first.rows.mapIndexed { i, r -> stored(r.title, r.amountMinor, hash = r.sourceHash, id = "s$i") }
        val second = ImportPlanner.plan(parsed, saved)
        assertTrue(second.rows.none { it.checked })
        assertTrue(second.allDuplicates)
        assertEquals(2, second.duplicateCount)
    }

    @Test fun duplicatesStartUncheckedWithAReferenceForTheWarning() {
        val parsed = ParsedStatement(StatementKind.CSV, "a.csv", listOf(row("Salary Nov 2026", 300_000), row("Bus", 320)), 0, 2)
        val plan = ImportPlanner.plan(parsed, listOf(stored("salary nov 2026", 300_000)))
        val dup = plan.rows[0]
        assertFalse(dup.checked)
        assertEquals(DuplicateRef("salary nov 2026", nov3), dup.duplicateOf)
        assertTrue(plan.rows[1].checked)
        assertNull(plan.rows[1].duplicateOf)
        assertEquals(1, plan.selectedCount)
    }

    @Test fun mixedCurrencyFlagNeedsMoreThanOneMarker() {
        val one = ParsedStatement(StatementKind.CSV, "a.csv", listOf(row("A", 1)), 0, 1, setOf("USD"))
        val two = one.copy(currenciesSeen = setOf("USD", "MYR"))
        assertFalse(ImportPlanner.plan(one, emptyList()).mixedCurrency)
        assertTrue(ImportPlanner.plan(two, emptyList()).mixedCurrency)
    }
}
