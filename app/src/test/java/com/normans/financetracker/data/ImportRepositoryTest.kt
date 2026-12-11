package com.normans.financetracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.ImportPlan
import com.normans.financetracker.statement.ImportPlanner
import com.normans.financetracker.statement.ParsedStatement
import com.normans.financetracker.statement.StatementHeaders
import com.normans.financetracker.statement.TableParser
import com.normans.financetracker.statement.csv.CsvStatementParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.YearMonth

/** PRD §8.3 acceptance 1–3 and the §13 transactional rule, against a real Room database. */
@RunWith(AndroidJUnit4::class)
class ImportRepositoryTest {
    private val t = TestDb()
    private val imports = ImportRepository(t.db, t.time)

    private val csv = """
        Date,Description,Debit,Credit,Balance
        03/11/2026,GRAB FOOD,12.50,,987.50
        05/11/2026,SALARY NOV,,"3,000.00","3,987.50"
        07/11/2026,TNG RELOAD,50.00,,"3,937.50"
        02/12/2026,BOOK SHOP,20.00,,"3,917.50"
    """.trimIndent()

    @After fun close() = t.close()

    private fun parsed(text: String = csv): ParsedStatement {
        val table = CsvStatementParser.readTable(text.toByteArray()).getOrThrow()
        val detected = StatementHeaders.detect(table, DateOrder.DMY)
        val mapping = detected.copy(dateOrder = detected.dateOrder ?: DateOrder.DMY).toMapping()!!
        return TableParser.parse(table, mapping, "maybank_nov.csv", CurrencyCatalog.get("MYR"), '.', t.time.today())
    }

    private suspend fun plan(p: ParsedStatement = parsed()): ImportPlan =
        ImportPlanner.plan(p, ImportPlanner.dateRange(p)?.let { imports.storedEntries(it) }.orEmpty())

    private suspend fun commit(plan: ImportPlan) =
        imports.commit(plan.kind, plan.fileName, plan.rows, plan.unreadable, "MYR")

    @Test fun debitCreditCsvIsSavedWithTheRightTypes() = runTest {
        val result = commit(plan()) as CommitResult.Success
        assertEquals(4, result.result.saved)
        val nov = t.ledger.monthList(YearMonth.of(2026, 11), null).first().associate { it.tx.title to it.tx.type }
        assertEquals(TxType.EXPENSE, nov["GRAB FOOD"])
        assertEquals(TxType.INCOME, nov["SALARY NOV"])
        assertEquals(TxType.EXPENSE, nov["TNG RELOAD"])
        val all = t.ledger.monthList(YearMonth.of(2026, 11), null).first().map { it.tx }
        assertTrue(all.all { it.source == TxSource.IMPORT && it.sourceHash != null && it.importBatchId != null })
        assertEquals(300_000L - 1_250 - 5_000 - 2_000, t.ledger.balance().first())
    }

    @Test fun uncheckedRowsAreAbsentFromTheDatabase() = runTest {
        val p = plan()
        val rows = p.rows.map { if (it.originalTitle == "TNG RELOAD") it.copy(checked = false) else it }
        commit(p.copy(rows = rows))
        val titles = t.ledger.monthList(YearMonth.of(2026, 11), null).first().map { it.tx.title }
        assertTrue("TNG RELOAD" !in titles)
        assertEquals(3, t.db.transactions().count())
    }

    @Test fun theSameFileImportedTwiceAddsZeroRows() = runTest {
        commit(plan())
        assertEquals(4, t.db.transactions().count())
        val second = plan()
        assertTrue(second.allDuplicates)
        assertEquals(0, second.selectedCount)
        commit(second)
        assertEquals(4, t.db.transactions().count())
    }

    @Test fun anEditedTitleIsStillADuplicateOnReimport() = runTest {
        val first = plan()
        commit(first.copy(rows = first.rows.map { it.copy(title = "Renamed ${it.index}") }))
        val second = plan()
        assertTrue(second.allDuplicates)
    }

    @Test fun editedTypeTitleAndCategoryAreSaved() = runTest {
        val food = t.db.categories().allOnce().first { it.seedKey == "expense.food" }
        val p = plan()
        val rows = p.rows.map { if (it.index == 0) it.copy(title = "Lunch", categoryId = food.id) else it }
        commit(p.copy(rows = rows))
        val lunch = t.ledger.monthList(YearMonth.of(2026, 11), null).first().single { it.tx.title == "Lunch" }
        assertEquals("Food", lunch.categoryName)
    }

    @Test fun batchRecordAndResultCountMonthsAndSkippedDuplicates() = runTest {
        // A manual row that the statement repeats.
        t.add(TxType.EXPENSE, 1_250, LocalDate.of(2026, 11, 3), "grab food")
        val p = plan()
        assertEquals(1, p.duplicateCount)
        val result = (commit(p) as CommitResult.Success).result
        assertEquals(3, result.saved)
        assertEquals(1, result.skippedDuplicates)
        assertEquals(mapOf(YearMonth.of(2026, 11) to 2, YearMonth.of(2026, 12) to 1), result.months.toMap())
        assertEquals(YearMonth.of(2026, 12), result.latestMonth)
        val batch = t.db.importBatches().all().single()
        assertEquals("maybank_nov.csv", batch.fileName)
        assertEquals(3, batch.rowsSaved)
        assertEquals(1, batch.rowsSkipped)
    }

    @Test fun importedRowsSitAtMidnightOnTheirStatementDate() = runTest {
        commit(plan())
        val row = t.ledger.monthList(YearMonth.of(2026, 11), null).first().first { it.tx.title == "GRAB FOOD" }.tx
        assertEquals(LocalDate.of(2026, 11, 3), row.localDate)
        assertEquals(LocalDate.of(2026, 11, 3).atStartOfDay(t.time.zone()).toInstant(), row.occurredAt)
    }

    @Test fun aBatchThatFailsMidwayLeavesNoRowsAndCanBeRetried() = runTest {
        val sqlite = t.db.openHelper.writableDatabase
        val pages = sqlite.query("PRAGMA page_count").use { it.moveToFirst(); it.getLong(0) }
        sqlite.query("PRAGMA max_page_count = $pages").use { it.moveToFirst() }

        // 400 rows with long titles cannot fit in the remaining pages.
        val big = buildString {
            appendLine("Date,Description,Amount")
            repeat(400) { appendLine("03/11/2026,Row $it ${"x".repeat(300)},-1.00") }
        }
        val p = plan(parsed(big))
        val failed = commit(p)
        assertEquals(CommitResult.Failure(storageFull = true), failed)
        assertEquals(0, t.db.transactions().count())
        assertTrue(t.db.importBatches().all().isEmpty())

        sqlite.query("PRAGMA max_page_count = 1073741823").use { it.moveToFirst() }
        val retried = commit(p)
        assertTrue(retried is CommitResult.Success)
        assertEquals(400, t.db.transactions().count())
    }
}
