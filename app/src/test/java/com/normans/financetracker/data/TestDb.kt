package com.normans.financetracker.data

import androidx.test.core.app.ApplicationProvider
import com.normans.financetracker.core.time.FixedTimeSource
import com.normans.financetracker.core.time.occurrenceOf
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.data.db.SeedDefaults
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.domain.WeekStart
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** In-memory database and a fixed clock on Wed 9 Dec 2026, 11:43 in Kuala Lumpur. */
class TestDb(defaults: SeedDefaults = SeedDefaults("MYR", false, WeekStart.MONDAY)) {
    val time = FixedTimeSource.at(LocalDateTime.of(2026, 12, 9, 11, 43))
    val db: AppDatabase = AppDatabase.build(ApplicationProvider.getApplicationContext(), defaults, name = null)
    val ledger = LedgerRepository(db, time)

    fun draft(
        type: TxType,
        amountMinor: Long,
        date: LocalDate,
        title: String = "Row",
        time: LocalTime = LocalTime.NOON,
        categoryId: String? = null,
        note: String? = null,
    ) = TransactionDraft(type, amountMinor, title, categoryId, note, occurrenceOf(date, time, this.time.zone()))

    suspend fun add(
        type: TxType,
        amountMinor: Long,
        date: LocalDate,
        title: String = "Row",
        time: LocalTime = LocalTime.NOON,
        note: String? = null,
    ) = ledger.addManual(draft(type, amountMinor, date, title, time, note = note), "MYR").second!!

    fun close() = db.close()
}
