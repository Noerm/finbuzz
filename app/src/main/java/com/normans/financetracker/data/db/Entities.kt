package com.normans.financetracker.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.normans.financetracker.domain.ReviewReason
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.domain.WeekStart
import java.time.Instant
import java.time.LocalDate

/** One ledger row (PRD §9). `amountMinor` is always positive; the sign comes from [type]. */
@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = ImportBatchEntity::class,
            parentColumns = ["id"],
            childColumns = ["import_batch_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index("local_date"),
        Index("source_hash"),
        Index("notification_key"),
        Index("category_id"),
        Index("import_batch_id"),
    ],
)
data class TransactionEntity(
    @PrimaryKey val id: String,
    val type: TxType,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "currency_code") val currencyCode: String,
    val title: String,
    @ColumnInfo(name = "category_id") val categoryId: String?,
    val note: String?,
    @ColumnInfo(name = "occurred_at") val occurredAt: Instant,
    @ColumnInfo(name = "utc_offset_min") val utcOffsetMinutes: Int,
    @ColumnInfo(name = "local_date") val localDate: LocalDate,
    val source: TxSource,
    @ColumnInfo(name = "import_batch_id") val importBatchId: String?,
    @ColumnInfo(name = "source_hash") val sourceHash: String?,
    @ColumnInfo(name = "source_app") val sourceApp: String?,
    @ColumnInfo(name = "notification_key") val notificationKey: String?,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant,
)

/** Built-in category. [seedKey] is stable across renames and picks the icon. */
@Entity(tableName = "categories", indices = [Index(value = ["seed_key"], unique = true)])
data class CategoryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "seed_key") val seedKey: String,
    val name: String,
    val kind: TxType,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    val hidden: Boolean,
)

/** The single settings row (PRD §9). Capture fields are used by slice 3 only. */
@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = SINGLE_ROW_ID,
    @ColumnInfo(name = "display_name") val displayName: String?,
    val theme: ThemeSetting,
    @ColumnInfo(name = "currency_code") val currencyCode: String,
    @ColumnInfo(name = "symbol_after") val symbolAfter: Boolean,
    @ColumnInfo(name = "week_start") val weekStart: WeekStart,
    @ColumnInfo(name = "capture_enabled", defaultValue = "0") val captureEnabled: Boolean = false,
    @ColumnInfo(name = "capture_app_ids", defaultValue = "") val captureAppIds: String = "",
) {
    companion object {
        const val SINGLE_ROW_ID = 1
    }
}

/** Metadata for one confirmed import. The statement file itself is never stored. */
@Entity(tableName = "import_batches")
data class ImportBatchEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "imported_at") val importedAt: Instant,
    @ColumnInfo(name = "rows_saved") val rowsSaved: Int,
    @ColumnInfo(name = "rows_skipped") val rowsSkipped: Int,
)

/**
 * A notification that did not have one clear amount and direction (PRD §8.2). [rawText] is the only
 * place notification text is stored; it goes away with the row on save, dismiss, or the 30-day purge.
 * [notificationKey] is the identity (key plus created time), so a second delivery replaces the item.
 */
@Entity(tableName = "review_items", indices = [Index("created_at"), Index("notification_key")])
data class ReviewItemEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "notification_key") val notificationKey: String,
    @ColumnInfo(name = "source_app") val sourceApp: String,
    @ColumnInfo(name = "posted_at") val postedAt: Instant,
    @ColumnInfo(name = "utc_offset_min") val utcOffsetMinutes: Int,
    val reason: ReviewReason,
    @ColumnInfo(name = "raw_text") val rawText: String,
    /** Every amount found, in minor units, comma-separated, for the Save… amount chips. */
    @ColumnInfo(name = "amounts_minor") val amountsMinor: String,
    @ColumnInfo(name = "guessed_type") val guessedType: TxType?,
    @ColumnInfo(name = "suggested_title") val suggestedTitle: String?,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
) {
    val amounts: List<Long> get() = amountsMinor.split(',').mapNotNull { it.toLongOrNull() }
}

/**
 * How one bank lays out its statements, stored when the person matches the columns (Requirement 63).
 * Columns are kept by heading name, so the row holds no statement content: no amounts, descriptions,
 * names, account numbers, or file names. [signature] is every heading name, normalized, in order.
 */
@Entity(tableName = "statement_layouts", indices = [Index(value = ["kind", "signature"], unique = true)])
data class StatementLayoutEntity(
    @PrimaryKey val id: String,
    /** "csv" or "pdf". */
    val kind: String,
    val signature: String,
    @ColumnInfo(name = "date_column") val dateColumn: String,
    @ColumnInfo(name = "description_column") val descriptionColumn: String,
    @ColumnInfo(name = "amount_column") val amountColumn: String?,
    @ColumnInfo(name = "debit_column") val debitColumn: String?,
    @ColumnInfo(name = "credit_column") val creditColumn: String?,
    @ColumnInfo(name = "balance_column") val balanceColumn: String?,
    @ColumnInfo(name = "amount_layout") val amountLayout: String,
    @ColumnInfo(name = "date_order") val dateOrder: String,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
    @ColumnInfo(name = "last_used_at") val lastUsedAt: Instant,
)

data class MonthTotals(
    @ColumnInfo(name = "row_count") val rowCount: Int,
    @ColumnInfo(name = "income_minor") val incomeMinor: Long,
    @ColumnInfo(name = "expense_minor") val expenseMinor: Long,
) {
    companion object {
        val EMPTY = MonthTotals(0, 0, 0)
    }
}

/** A month-list row with its category joined in. */
data class TransactionListRow(
    @Embedded val tx: TransactionEntity,
    @ColumnInfo(name = "category_name") val categoryName: String?,
    @ColumnInfo(name = "category_key") val categoryKey: String?,
)

/** The detail screen's row: category plus the import batch it came from, if any. */
data class TransactionDetailRow(
    @Embedded val tx: TransactionEntity,
    @ColumnInfo(name = "category_name") val categoryName: String?,
    @ColumnInfo(name = "category_key") val categoryKey: String?,
    @ColumnInfo(name = "batch_file_name") val batchFileName: String?,
    @ColumnInfo(name = "batch_imported_at") val batchImportedAt: Instant?,
)

/** What the duplicate check needs from a stored transaction (PRD §10). */
data class StoredEntryRow(
    val id: String,
    val title: String,
    @ColumnInfo(name = "local_date") val localDate: LocalDate,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "source_hash") val sourceHash: String?,
)

data class LatestAmountRow(
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
)
