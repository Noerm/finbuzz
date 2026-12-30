package com.normans.financetracker.data

import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import com.normans.financetracker.core.log.AppLog
import com.normans.financetracker.core.time.Occurrence
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.core.time.epochDays
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.data.db.MonthTotals
import com.normans.financetracker.data.db.TransactionDetailRow
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.data.db.TransactionListRow
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import kotlinx.coroutines.flow.Flow
import java.time.YearMonth
import java.util.UUID

/** Outcome of a database write. A failed write never leaves a partial change behind. */
sealed interface WriteResult {
    data object Success : WriteResult
    data object StorageFull : WriteResult
    data object Failed : WriteResult
}

/** Runs [block] and maps SQLite failures to [WriteResult] (PRD §12, low storage). */
suspend fun runWrite(event: String, block: suspend () -> Unit): WriteResult = try {
    block()
    WriteResult.Success
} catch (e: SQLiteFullException) {
    AppLog.warn("${event}_storage_full", e)
    WriteResult.StorageFull
} catch (e: SQLiteException) {
    AppLog.warn("${event}_failed", e)
    WriteResult.Failed
}

/**
 * What the transaction form produces. [accountId] is the optional Account field (Requirement 72.1):
 * the source account, or for income the receiving one. Null means Unassigned.
 */
data class TransactionDraft(
    val type: TxType,
    val amountMinor: Long,
    val title: String,
    val categoryId: String?,
    val note: String?,
    val occurrence: Occurrence,
    val accountId: String? = null,
)

class LedgerRepository(private val db: AppDatabase, private val time: TimeSource) {
    private val dao = db.transactions()

    fun balance(): Flow<Long> = dao.balance()

    fun monthTotals(month: YearMonth): Flow<MonthTotals> =
        month.epochDays().let { dao.monthTotals(it.first, it.last) }

    fun monthList(month: YearMonth, filter: TxType?): Flow<List<TransactionListRow>> =
        month.epochDays().let { dao.monthList(it.first, it.last, filter) }

    fun detail(id: String): Flow<TransactionDetailRow?> = dao.detail(id)

    fun hasAny(): Flow<Boolean> = dao.hasAny()

    suspend fun byId(id: String): TransactionEntity? = dao.byId(id)

    suspend fun latestAmount(): Long? = dao.latestAmount()?.amountMinor

    /**
     * Writes one typed transaction (PRD §8.2 Save). Returns the stored row on success. A
     * `draft.accountId` that is not an active account writes nothing and returns [WriteResult.Failed].
     */
    suspend fun addManual(draft: TransactionDraft, currencyCode: String): Pair<WriteResult, TransactionEntity?> {
        if (draft.accountId != null && !db.accounts().canTake(draft.accountId, current = null)) {
            return WriteResult.Failed to null
        }
        val now = time.now()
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
            source = TxSource.MANUAL,
            importBatchId = null,
            sourceHash = null,
            sourceApp = null,
            notificationKey = null,
            createdAt = now,
            updatedAt = now,
            accountId = draft.accountId,
        )
        val result = runWrite("tx_insert") { dao.insert(entity) }
        return result to entity.takeIf { result == WriteResult.Success }
    }

    /**
     * Applies the edit form. Source and import or capture links never change (UI.md §4).
     *
     * The row's account is left alone unless [includeAccount] is true, so a caller that does not know
     * about accounts cannot clear one by passing a draft with the default `accountId = null`. With
     * [includeAccount] true, `draft.accountId` is written, and null clears it. A changed account must be
     * active, must not be the row's destination, and starts with the history-only mark off; any of those
     * refusals writes nothing and returns [WriteResult.Failed]. Keeping an archived account unchanged is allowed.
     * A Balance Adjustment entry is read-only: it is refused the same way (Requirement 71.5).
     */
    suspend fun update(id: String, draft: TransactionDraft, includeAccount: Boolean = false): WriteResult {
        val existing = dao.byId(id) ?: return WriteResult.Failed
        if (existing.isAdjustment) return WriteResult.Failed
        val newAccount = if (includeAccount) draft.accountId else existing.accountId
        val accountChanged = newAccount != existing.accountId
        if (accountChanged && newAccount != null) {
            if (newAccount == existing.transferAccountId) return WriteResult.Failed
            if (!db.accounts().canTake(newAccount, existing.accountId)) return WriteResult.Failed
        }
        val updated = existing.copy(
            type = draft.type,
            amountMinor = draft.amountMinor,
            title = draft.title,
            categoryId = draft.categoryId,
            note = draft.note,
            occurredAt = draft.occurrence.instant,
            utcOffsetMinutes = draft.occurrence.utcOffsetMinutes,
            localDate = draft.occurrence.localDate,
            updatedAt = time.now(),
            accountId = newAccount,
            historyOnly = if (accountChanged) false else existing.historyOnly,
        )
        return runWrite("tx_update") {
            if (dao.update(updated) != 1) throw SQLiteException("row missing")
        }
    }

    suspend fun delete(id: String): WriteResult = runWrite("tx_delete") {
        if (dao.delete(id) != 1) throw SQLiteException("row missing")
    }
}
