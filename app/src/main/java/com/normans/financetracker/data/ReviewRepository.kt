package com.normans.financetracker.data

import android.database.SQLException
import android.database.sqlite.SQLiteFullException
import androidx.room.withTransaction
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.data.db.ReviewItemEntity
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.notification.SecurityCodes
import kotlinx.coroutines.flow.Flow
import java.time.Duration
import java.util.UUID

/** Needs review (PRD §8.2, UI.md §7). Raw notification text lives here and nowhere else. */
class ReviewRepository(private val db: AppDatabase, private val time: TimeSource) {
    private val dao = db.reviewItems()

    fun items(): Flow<List<ReviewItemEntity>> = dao.all()

    fun count(): Flow<Int> = dao.count()

    suspend fun byId(id: String): ReviewItemEntity? = dao.byId(id)

    /** Removes the item and its raw text for good (Dismiss, after the Undo snackbar ends). */
    suspend fun delete(id: String): WriteResult = runWrite("review_delete") { dao.delete(id) }

    /**
     * Deletes items older than 30 days, and any text holding a security code that an earlier version
     * kept, without writing anything to the ledger.
     */
    suspend fun purgeExpired(): WriteResult = runWrite("review_purge") {
        dao.purgeBefore(time.now().minus(RETENTION))
        dao.allOnce().filter { SecurityCodes.mentionedIn(it.rawText) }.forEach { dao.delete(it.id) }
    }

    /**
     * Save…: writes the corrected `notification` transaction and deletes the item, with its raw text, in
     * one database transaction. A failure leaves the item in place (UI.md §7).
     */
    suspend fun saveAsTransaction(
        itemId: String,
        draft: TransactionDraft,
        currencyCode: String,
    ): Pair<WriteResult, TransactionEntity?> {
        val now = time.now()
        var storageFull = false
        return try {
            var saved: TransactionEntity? = null
            db.withTransaction {
                try {
                    val item = dao.byId(itemId) ?: throw SQLException("review item missing")
                    // An unknown or archived account fails the whole save; the item stays in place.
                    if (draft.accountId != null && !db.accounts().canTake(draft.accountId, current = null)) {
                        throw SQLException("account not available")
                    }
                    val entity = TransactionEntity(
                        id = UUID.randomUUID().toString(),
                        type = draft.type,
                        amountMinor = draft.amountMinor,
                        currencyCode = currencyCode,
                        title = draft.title,
                        categoryId = draft.categoryId,
                        note = draft.note,
                        occurredAt = draft.occurrence.instant,
                        utcOffsetMinutes = draft.occurrence.utcOffsetMinutes,
                        localDate = draft.occurrence.localDate,
                        source = TxSource.NOTIFICATION,
                        importBatchId = null,
                        sourceHash = null,
                        sourceApp = item.sourceApp,
                        notificationKey = item.notificationKey,
                        createdAt = now,
                        updatedAt = now,
                        accountId = draft.accountId,
                    )
                    db.transactions().insert(entity)
                    dao.delete(itemId)
                    saved = entity
                } catch (e: SQLiteFullException) {
                    storageFull = true
                    throw e
                }
            }
            WriteResult.Success to saved
        } catch (e: SQLException) {
            (if (storageFull || e is SQLiteFullException) WriteResult.StorageFull else WriteResult.Failed) to null
        }
    }

    companion object {
        val RETENTION: Duration = Duration.ofDays(30)
    }
}
