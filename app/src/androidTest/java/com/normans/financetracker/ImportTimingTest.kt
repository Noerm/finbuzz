package com.normans.financetracker

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.data.db.StoredEntryRow
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.ImportPlanner
import com.normans.financetracker.statement.csv.CsvHeaders
import com.normans.financetracker.statement.csv.CsvStatementParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** PRD §13 on the device: a 500-row CSV reaches the preview well under 5 seconds. */
@RunWith(AndroidJUnit4::class)
class ImportTimingTest {
    @Test fun fiveHundredRowCsvParsesAndPlansQuickly() {
        val start = LocalDate.of(2026, 1, 1)
        val csv = buildString {
            appendLine("Date,Description,Debit,Credit,Balance")
            repeat(500) { i ->
                val d = start.plusDays((i % 300).toLong())
                appendLine("%02d/%02d/%d,SHOP NUMBER %d,%d.25,,1".format(d.dayOfMonth, d.monthValue, d.year, i, i % 90 + 1))
            }
        }
        val stored = (0 until 5_000).map { StoredEntryRow("s$it", "Stored row $it", start.plusDays((it % 300).toLong()), 100L + it, null) }
        val began = System.nanoTime()
        val table = CsvStatementParser.readTable(csv.toByteArray()).getOrThrow()
        val detected = CsvHeaders.detect(table, DateOrder.DMY)
        val mapping = detected.copy(dateOrder = detected.dateOrder ?: DateOrder.DMY).toMapping()!!
        val parsed = CsvStatementParser.parse(table, mapping, "big.csv", CurrencyCatalog.get("MYR"), '.', LocalDate.of(2026, 12, 9))
        val plan = ImportPlanner.plan(parsed, stored)
        val millis = (System.nanoTime() - began) / 1_000_000
        Log.i("ImportTiming", "500 rows parsed and planned in $millis ms")
        assertEquals(500, plan.rows.size)
        assertTrue("took $millis ms", millis < 5_000)
    }
}
