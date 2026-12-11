package com.normans.financetracker.notification

import android.database.SQLException
import android.database.sqlite.SQLiteFullException
import androidx.room.withTransaction
import com.normans.financetracker.core.log.AppLog
import com.normans.financetracker.core.time.Occurrence
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.data.db.ReviewItemEntity
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.statement.TitleNormalizer
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * One delivered notification, already read from the system object. [createdAtMillis] is the
 * notification's own timestamp (`Notification.when`); with [key] it identifies a payment, so a reused
 * notification ID still gives one row per payment (review decision 2026-12-11).
 */
data class IncomingNotification(
    val packageName: String,
    val appLabel: String,
    val key: String,
    val createdAtMillis: Long,
    val postedAt: Instant,
    val title: String?,
    val text: String?,
) {
    val identity: String get() = "$key#$createdAtMillis"
}

sealed interface CaptureResult {
    data object Ignored : CaptureResult
    data object Inserted : CaptureResult
    data object Updated : CaptureResult
    data object Reviewed : CaptureResult
    data class Failed(val storageFull: Boolean) : CaptureResult
}

/**
 * Turns a delivered notification into a ledger row or a Needs review item (PRD §8.2 and §10). Plain
 * Kotlin over the database, so tests run it without a service. Never logs amounts, titles, or text.
 */
class CaptureProcessor(
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val time: TimeSource,
    private val parser: NotificationParser = NotificationParser(),
) {
    suspend fun process(n: IncomingNotification): CaptureResult {
        val current = settings.current() ?: return CaptureResult.Ignored
        if (!current.captureEnabled || n.packageName !in current.captureAppIds) return CaptureResult.Ignored

        val outcome = parser.parse(n.packageName, n.title, n.text)
        val postTime = n.postedAt
        val zone = time.zone().let { postTime.atZone(it) }
        val occurrence = Occurrence(postTime, zone.offset.totalSeconds / 60, zone.toLocalDate())

        // SQLITE_FULL can make SQLite roll the transaction back on its own and hide the original
        // error, so remember it here (same pattern as ImportRepository.commit).
        var storageFull = false
        return try {
            db.withTransaction {
                try {
                    when (outcome) {
                        is ParseOutcome.Clear -> upsert(n, outcome, occurrence, current.currency.code)
                        is ParseOutcome.NeedsReview -> {
                            queueForReview(n, outcome, occurrence)
                            CaptureResult.Reviewed
                        }
                    }
                } catch (e: SQLiteFullException) {
                    storageFull = true
                    throw e
                }
            }
        } catch (e: SQLException) {
            AppLog.warn(if (storageFull) "capture_storage_full" else "capture_failed", e)
            CaptureResult.Failed(storageFull = storageFull || e is SQLiteFullException)
        }
    }

    private suspend fun upsert(
        n: IncomingNotification,
        outcome: ParseOutcome.Clear,
        occurrence: Occurrence,
        currencyCode: String,
    ): CaptureResult {
        val dao = db.transactions()
        val title = outcome.title ?: n.appLabel
        val existing = dao.byNotificationKey(n.identity)
            ?: dao.capturedNear(
                app = n.appLabel,
                amountMinor = outcome.amountMinor,
                from = occurrence.instant.minus(TWO_MINUTES),
                to = occurrence.instant.plus(TWO_MINUTES),
            ).firstOrNull { TitleNormalizer.normalize(it.title) == TitleNormalizer.normalize(title) }

        val now = time.now()
        if (existing != null) {
            // The payment app edited its notification: keep the row, move it to the latest post time.
            dao.update(
                existing.copy(
                    type = outcome.type,
                    amountMinor = outcome.amountMinor,
                    title = title,
                    occurredAt = occurrence.instant,
                    utcOffsetMinutes = occurrence.utcOffsetMinutes,
                    localDate = occurrence.localDate,
                    updatedAt = now,
                ),
            )
            return CaptureResult.Updated
        }
        dao.insert(
            TransactionEntity(
                id = UUID.randomUUID().toString(),
                type = outcome.type,
                amountMinor = outcome.amountMinor,
                currencyCode = currencyCode,
                title = title,
                categoryId = null,
                note = null,
                occurredAt = occurrence.instant,
                utcOffsetMinutes = occurrence.utcOffsetMinutes,
                localDate = occurrence.localDate,
                source = TxSource.NOTIFICATION,
                importBatchId = null,
                sourceHash = null,
                sourceApp = n.appLabel,
                notificationKey = n.identity,
                createdAt = now,
                updatedAt = now,
            ),
        )
        return CaptureResult.Inserted
    }

    /** A second delivery of the same notification replaces its item instead of adding another. */
    private suspend fun queueForReview(n: IncomingNotification, outcome: ParseOutcome.NeedsReview, occurrence: Occurrence) {
        val dao = db.reviewItems()
        dao.deleteByKey(n.identity)
        dao.insert(
            ReviewItemEntity(
                id = UUID.randomUUID().toString(),
                notificationKey = n.identity,
                sourceApp = n.appLabel,
                postedAt = occurrence.instant,
                utcOffsetMinutes = occurrence.utcOffsetMinutes,
                reason = outcome.reason,
                rawText = listOfNotNull(n.title, n.text).joinToString("\n"),
                amountsMinor = outcome.amountsMinor.joinToString(","),
                guessedType = outcome.guessedType,
                suggestedTitle = outcome.title,
                createdAt = time.now(),
            ),
        )
    }

    private companion object {
        val TWO_MINUTES: Duration = Duration.ofMinutes(2)
    }
}
