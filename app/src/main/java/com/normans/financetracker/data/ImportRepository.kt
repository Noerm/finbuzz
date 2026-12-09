package com.normans.financetracker.data

import android.database.sqlite.SQLiteFullException
import androidx.room.withTransaction
import com.normans.financetracker.core.log.AppLog
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.data.db.ImportBatchEntity
import com.normans.financetracker.data.db.StoredEntryRow
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.statement.ProposedRow
import com.normans.financetracker.statement.StatementKind
import java.time.LocalDate
import java.time.YearMonth
import java.util.SortedMap
import java.util.UUID

/** Summary shown on Home after a confirmed import (UI.md §5.4). */
data class ImportResult(
    val kind: StatementKind,
    val saved: Int,
    val skippedDuplicates: Int,
    val unreadable: Int,
    val months: SortedMap<YearMonth, Int>,
) {
    val latestMonth: YearMonth? get() = if (months.isEmpty()) null else months.lastKey()
}

sealed interface CommitResult {
    data class Success(val result: ImportResult) : CommitResult
    data class Failure(val storageFull: Boolean) : CommitResult
}

class ImportRepository(private val db: AppDatabase, private val time: TimeSource) {

    suspend fun storedEntries(range: ClosedRange<LocalDate>): List<StoredEntryRow> =
        db.transactions().entriesBetween(range.start.toEpochDay(), range.endInclusive.toEpochDay())

    /**
     * Writes the batch record and every checked row in one database transaction (PRD §13). Any
     * failure rolls the whole batch back. Statement rows have no time: they are stored at 00:00 local
     * time on the statement date.
     */
    suspend fun commit(
        kind: StatementKind,
        fileName: String,
        rows: List<ProposedRow>,
        unreadable: Int,
        currencyCode: String,
    ): CommitResult {
        val checked = rows.filter { it.checked }
        val skippedDuplicates = rows.count { !it.checked && it.duplicateOf != null }
        val now = time.now()
        val zone = time.zone()
        val batch = ImportBatchEntity(UUID.randomUUID().toString(), fileName, now, checked.size, skippedDuplicates)
        val entities = checked.map { row ->
            val start = row.date.atStartOfDay(zone)
            TransactionEntity(
                id = UUID.randomUUID().toString(),
                type = row.type,
                amountMinor = row.amountMinor,
                currencyCode = currencyCode,
                title = row.title.trim(),
                categoryId = row.categoryId,
                note = null,
                occurredAt = start.toInstant(),
                utcOffsetMinutes = start.offset.totalSeconds / 60,
                localDate = row.date,
                source = TxSource.IMPORT,
                importBatchId = batch.id,
                sourceHash = row.sourceHash,
                sourceApp = null,
                notificationKey = null,
                createdAt = now,
                updatedAt = now,
            )
        }
        // SQLITE_FULL can make SQLite roll the transaction back on its own; Room's rollback then fails
        // with "no transaction is active" and hides the original error, so remember it here.
        var storageFull = false
        return try {
            db.withTransaction {
                try {
                    db.importBatches().insert(batch)
                    db.transactions().insertAll(entities)
                } catch (e: SQLiteFullException) {
                    storageFull = true
                    throw e
                }
            }
            val months = checked.groupingBy { YearMonth.from(it.date) }.eachCount().toSortedMap()
            CommitResult.Success(ImportResult(kind, checked.size, skippedDuplicates, unreadable, months))
        } catch (e: android.database.SQLException) {
            AppLog.warn(if (storageFull) "import_commit_storage_full" else "import_commit_failed", e)
            CommitResult.Failure(storageFull = storageFull || e is SQLiteFullException)
        }
    }
}
