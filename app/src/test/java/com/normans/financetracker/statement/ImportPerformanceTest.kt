package com.normans.financetracker.statement

import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.data.db.StoredEntryRow
import com.normans.financetracker.statement.csv.CsvHeaders
import com.normans.financetracker.statement.csv.CsvStatementParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** PRD §13: a 500-row CSV preview in under 5 s. This checks the parse and plan work on the JVM. */
class ImportPerformanceTest {
    @Test fun fiveHundredRowsAgainstFiveThousandStoredEntriesIsFast() {
        val start = LocalDate.of(2026, 1, 1)
        val csv = buildString {
            appendLine("Date,Description,Debit,Credit,Balance")
            repeat(500) { i ->
                val date = start.plusDays((i % 300).toLong())
                val day = "%02d/%02d/%d".format(date.dayOfMonth, date.monthValue, date.year)
                if (i % 7 == 0) appendLine("$day,SALARY $i,,\"3,000.00\",1") else appendLine("$day,SHOP NUMBER $i,${i % 90 + 1}.25,,1")
            }
        }
        val stored = (0 until 5_000).map { i ->
            StoredEntryRow("s$i", "Stored row $i", start.plusDays((i % 300).toLong()), 100L + i, null)
        }
        val began = System.nanoTime()
        val table = CsvStatementParser.readTable(csv.toByteArray()).getOrThrow()
        val mapping = CsvHeaders.detect(table, DateOrder.DMY).toMapping()!!
        val parsed = CsvStatementParser.parse(table, mapping, "big.csv", CurrencyCatalog.get("MYR"), '.', LocalDate.of(2026, 12, 9))
        val plan = ImportPlanner.plan(parsed, stored)
        val millis = (System.nanoTime() - began) / 1_000_000
        assertEquals(500, plan.rows.size)
        assertTrue("parse and plan took $millis ms", millis < 1_000)
    }
}
