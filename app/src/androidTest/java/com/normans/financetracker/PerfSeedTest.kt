package com.normans.financetracker

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.normans.financetracker.core.time.SystemTimeSource
import com.normans.financetracker.core.time.occurrenceOf
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.data.db.SeedDefaults
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalTime
import java.util.Locale
import java.util.UUID

/**
 * Fills the installed app's real database with 5,000 invented transactions over 24 months for the
 * manual cold-start check (design.md, manual check 2). Opt-in only: run with
 * `-Pandroid.testInstrumentationRunnerArguments.seed5000=true`, then cold-start the app.
 */
@RunWith(AndroidJUnit4::class)
class PerfSeedTest {
    @Test fun seedFiveThousandRows() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("seed5000 not requested", args.getString("seed5000") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = AppDatabase.build(context, SeedDefaults.forLocale(Locale.getDefault()))
        val zone = SystemTimeSource.zone()
        val today = SystemTimeSource.today()
        val now = SystemTimeSource.now()
        val rows = (0 until 5_000).map { i ->
            val date = today.minusDays((i % 730).toLong())
            val occurrence = occurrenceOf(date, LocalTime.of(8 + i % 12, i % 60), zone)
            TransactionEntity(
                id = UUID.randomUUID().toString(),
                type = if (i % 10 == 0) TxType.INCOME else TxType.EXPENSE,
                amountMinor = 100L + (i * 37L) % 50_000,
                currencyCode = "MYR",
                title = "Seed row $i",
                categoryId = null,
                note = null,
                occurredAt = occurrence.instant,
                utcOffsetMinutes = occurrence.utcOffsetMinutes,
                localDate = occurrence.localDate,
                source = TxSource.MANUAL,
                importBatchId = null,
                sourceHash = null,
                sourceApp = null,
                notificationKey = null,
                createdAt = now,
                updatedAt = now,
            )
        }
        rows.chunked(500).forEach { db.transactions().insertAll(it) }
        db.close()
    }
}
