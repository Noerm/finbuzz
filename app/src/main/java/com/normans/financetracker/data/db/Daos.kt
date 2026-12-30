package com.normans.financetracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.domain.WeekStart
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate

@Dao
interface TransactionDao {
    /**
     * All-time balance: income minus expenses across every month (PRD §8.1). Balance Adjustment
     * entries are left out (Requirement 71.4).
     */
    @Query(
        "SELECT COALESCE(SUM(CASE WHEN type = 'income' THEN amount_minor ELSE -amount_minor END), 0) " +
            "FROM transactions WHERE is_adjustment = 0",
    )
    fun balance(): Flow<Long>

    /**
     * Totals for local dates in [firstDay, lastDay] (epoch days, inclusive). Income and expenses leave
     * out Balance Adjustment entries; `row_count` counts every row of the month, so the list and the
     * "empty month" test agree (Requirement 71.4).
     */
    @Query(
        "SELECT COUNT(*) AS row_count, " +
            "COALESCE(SUM(CASE WHEN type = 'income' AND is_adjustment = 0 THEN amount_minor END), 0) AS income_minor, " +
            "COALESCE(SUM(CASE WHEN type = 'expense' AND is_adjustment = 0 THEN amount_minor END), 0) AS expense_minor " +
            "FROM transactions WHERE local_date BETWEEN :firstDay AND :lastDay",
    )
    fun monthTotals(firstDay: Long, lastDay: Long): Flow<MonthTotals>

    /**
     * The month's rows, newest first. A type filter shows income or expenses only, so it leaves out
     * Balance Adjustment entries, which are neither (Requirement 71.4).
     */
    @Query(
        "SELECT t.*, c.name AS category_name, c.seed_key AS category_key " +
            "FROM transactions t LEFT JOIN categories c ON c.id = t.category_id " +
            "WHERE t.local_date BETWEEN :firstDay AND :lastDay " +
            "AND (:type IS NULL OR (t.type = :type AND t.is_adjustment = 0)) " +
            "ORDER BY t.occurred_at DESC, t.created_at DESC",
    )
    fun monthList(firstDay: Long, lastDay: Long, type: TxType?): Flow<List<TransactionListRow>>

    @Query(
        "SELECT t.*, c.name AS category_name, c.seed_key AS category_key, " +
            "b.file_name AS batch_file_name, b.imported_at AS batch_imported_at " +
            "FROM transactions t LEFT JOIN categories c ON c.id = t.category_id " +
            "LEFT JOIN import_batches b ON b.id = t.import_batch_id WHERE t.id = :id",
    )
    fun detail(id: String): Flow<TransactionDetailRow?>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun byId(id: String): TransactionEntity?

    /** Every row that names the account as source or destination, newest first (account detail). */
    @Query(
        "SELECT t.*, c.name AS category_name, c.seed_key AS category_key " +
            "FROM transactions t LEFT JOIN categories c ON c.id = t.category_id " +
            "WHERE t.account_id = :accountId OR t.transfer_account_id = :accountId " +
            "ORDER BY t.occurred_at DESC, t.created_at DESC",
    )
    fun rowsOfAccount(accountId: String): Flow<List<TransactionListRow>>

    @Query("SELECT EXISTS(SELECT 1 FROM transactions)")
    fun hasAny(): Flow<Boolean>

    @Query("SELECT COUNT(*) FROM transactions")
    suspend fun count(): Int

    /** The newest ordinary row's amount, for examples. A Balance Adjustment entry is never used. */
    @Query(
        "SELECT amount_minor FROM transactions WHERE is_adjustment = 0 " +
            "ORDER BY occurred_at DESC, created_at DESC LIMIT 1",
    )
    suspend fun latestAmount(): LatestAmountRow?

    /** Stored rows a statement import compares against. A Balance Adjustment entry is never a duplicate. */
    @Query(
        "SELECT id, title, local_date, amount_minor, source_hash FROM transactions " +
            "WHERE is_adjustment = 0 AND local_date BETWEEN :firstDay AND :lastDay",
    )
    suspend fun entriesBetween(firstDay: Long, lastDay: Long): List<StoredEntryRow>

    /** The row a notification identity (key plus created time) already wrote, if any. */
    @Query("SELECT * FROM transactions WHERE notification_key = :key AND is_adjustment = 0 LIMIT 1")
    suspend fun byNotificationKey(key: String): TransactionEntity?

    /** Captured rows of one app and amount posted inside the window, for the two-minute rule (PRD §10). */
    @Query(
        "SELECT * FROM transactions WHERE source = 'notification' AND source_app = :app AND is_adjustment = 0 " +
            "AND amount_minor = :amountMinor AND occurred_at BETWEEN :from AND :to",
    )
    suspend fun capturedNear(app: String, amountMinor: Long, from: Instant, to: Instant): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(tx: TransactionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(rows: List<TransactionEntity>)

    @Update
    suspend fun update(tx: TransactionEntity): Int

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun delete(id: String): Int
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sort_order")
    fun all(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sort_order")
    suspend fun allOnce(): List<CategoryEntity>

    @Query("UPDATE categories SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String): Int

    @Query("UPDATE categories SET hidden = :hidden WHERE id = :id")
    suspend fun setHidden(id: String, hidden: Boolean): Int
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings WHERE id = 1")
    fun settings(): Flow<SettingsEntity?>

    @Query("SELECT * FROM settings WHERE id = 1")
    suspend fun current(): SettingsEntity?

    @Query("UPDATE settings SET display_name = :name WHERE id = 1")
    suspend fun setDisplayName(name: String?): Int

    @Query("UPDATE settings SET theme = :theme WHERE id = 1")
    suspend fun setTheme(theme: ThemeSetting): Int

    @Query("UPDATE settings SET week_start = :weekStart WHERE id = 1")
    suspend fun setWeekStart(weekStart: WeekStart): Int

    @Query("UPDATE settings SET currency_code = :code, symbol_after = :symbolAfter WHERE id = 1")
    suspend fun setCurrency(code: String, symbolAfter: Boolean): Int

    @Query("UPDATE settings SET symbol_after = :symbolAfter WHERE id = 1")
    suspend fun setSymbolAfter(symbolAfter: Boolean): Int

    @Query("UPDATE settings SET capture_enabled = :enabled WHERE id = 1")
    suspend fun setCaptureEnabled(enabled: Boolean): Int

    @Query("UPDATE settings SET capture_app_ids = :ids WHERE id = 1")
    suspend fun setCaptureAppIds(ids: String): Int
}

@Dao
interface ReviewDao {
    /** Newest notification first (UI.md §7). */
    @Query("SELECT * FROM review_items ORDER BY posted_at DESC")
    fun all(): Flow<List<ReviewItemEntity>>

    @Query("SELECT * FROM review_items")
    suspend fun allOnce(): List<ReviewItemEntity>

    @Query("SELECT COUNT(*) FROM review_items")
    fun count(): Flow<Int>

    @Query("SELECT * FROM review_items WHERE id = :id")
    suspend fun byId(id: String): ReviewItemEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: ReviewItemEntity)

    @Query("DELETE FROM review_items WHERE notification_key = :key")
    suspend fun deleteByKey(key: String): Int

    @Query("DELETE FROM review_items WHERE id = :id")
    suspend fun delete(id: String): Int

    /** The 30-day purge: removes the row and its raw text without any ledger write. */
    @Query("DELETE FROM review_items WHERE created_at < :cutoff")
    suspend fun purgeBefore(cutoff: Instant): Int
}

@Dao
interface StatementLayoutDao {
    @Query("SELECT * FROM statement_layouts WHERE kind = :kind AND signature = :signature")
    suspend fun find(kind: String, signature: String): StatementLayoutEntity?

    /** One layout per kind and heading: a later choice replaces it (Requirement 63.3). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(layout: StatementLayoutEntity)

    @Query("UPDATE statement_layouts SET last_used_at = :at WHERE id = :id")
    suspend fun touch(id: String, at: Instant)

    @Query("SELECT * FROM statement_layouts")
    suspend fun all(): List<StatementLayoutEntity>
}

@Dao
interface ImportBatchDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(batch: ImportBatchEntity)

    @Query("SELECT * FROM import_batches ORDER BY imported_at DESC")
    suspend fun all(): List<ImportBatchEntity>
}

/** Storage only. Rules (balances, archive, delete) come with the repository in task 7.4a onward. */
@Dao
interface AccountDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(account: AccountEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMatcher(matcher: AccountMatcherEntity)

    @Query("SELECT * FROM accounts ORDER BY created_at, id")
    suspend fun all(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun byId(id: String): AccountEntity?

    @Query("SELECT * FROM account_matchers WHERE account_id = :accountId ORDER BY kind, value")
    suspend fun matchersOf(accountId: String): List<AccountMatcherEntity>

    @Query("SELECT * FROM accounts ORDER BY created_at, id")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE id = :id")
    fun observe(id: String): Flow<AccountEntity?>

    @Update
    suspend fun update(account: AccountEntity): Int

    @Query("DELETE FROM account_matchers WHERE account_id = :accountId")
    suspend fun deleteMatchers(accountId: String): Int

    /** Rows that name the account as source or destination, adjustments included. */
    @Query("SELECT COUNT(*) FROM transactions WHERE account_id = :accountId OR transfer_account_id = :accountId")
    suspend fun transactionCount(accountId: String): Int

    /** Providers already used by an account, for the suggestion list. */
    @Query("SELECT DISTINCT provider FROM accounts ORDER BY provider")
    suspend fun providers(): List<String>

    @Query("SELECT COUNT(*) FROM account_matchers")
    suspend fun matcherCount(): Int

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun delete(id: String): Int

    @Query("UPDATE accounts SET archived = :archived, updated_at = :now WHERE id = :id")
    suspend fun setArchived(id: String, archived: Boolean, now: Instant): Int

    /** Ordinary rows (not Balance Adjustment entries) that name the account as source or destination. */
    @Query(
        "SELECT COUNT(*) FROM transactions WHERE is_adjustment = 0 " +
            "AND (account_id = :accountId OR transfer_account_id = :accountId)",
    )
    suspend fun ordinaryRowCount(accountId: String): Int

    /** The account's Balance Adjustment entries. */
    @Query("SELECT COUNT(*) FROM transactions WHERE is_adjustment = 1 AND account_id = :accountId")
    suspend fun adjustmentCount(accountId: String): Int

    @Query("DELETE FROM transactions WHERE is_adjustment = 1 AND account_id = :accountId")
    suspend fun deleteAdjustments(accountId: String): Int

    /** Clears the `account_id` side and its history-only mark. Dates, amounts and types are not touched. */
    @Query(
        "UPDATE transactions SET account_id = NULL, history_only = 0, updated_at = :now " +
            "WHERE account_id = :accountId",
    )
    suspend fun clearSource(accountId: String, now: Instant): Int

    /** Clears the `transfer_account_id` side and its history-only mark. */
    @Query(
        "UPDATE transactions SET transfer_account_id = NULL, transfer_history_only = 0, updated_at = :now " +
            "WHERE transfer_account_id = :accountId",
    )
    suspend fun clearDestination(accountId: String, now: Instant): Int

    /**
     * Money in and out of every account since its anchor, archived ones included (callers filter).
     * Same rule as `BalanceMath.flow`: history-only sides are skipped, Balance Adjustment entries are
     * skipped, and a row counts when it is after `balance_as_of` (strictly), or, for a statement
     * import, dated on or after `as_of_date`.
     * `'transfer'` is a literal because `TxType.TRANSFER` arrives in task 8.1. An account with no
     * rows gets a row of zeros.
     */
    @Query(ACCOUNT_FLOWS_SQL + "GROUP BY a.id")
    fun flows(): Flow<List<AccountFlowRow>>

    /** [flows] for one account, read once. Null for an unknown id. */
    @Query(ACCOUNT_FLOWS_SQL + "WHERE a.id = :accountId GROUP BY a.id")
    suspend fun flowOf(accountId: String): AccountFlowRow?

    /**
     * How many rows [markHistoryOnly] and [markTransferHistoryOnly] would change for [accountId]: rows on
     * this account's side that would still count against an anchor at [asOf] and [asOfDate]. Balance
     * Adjustment entries never count.
     */
    @Query(
        "SELECT COUNT(*) FROM transactions WHERE is_adjustment = 0 " +
            "AND ((account_id = :accountId AND history_only = 0) " +
            "OR (transfer_account_id = :accountId AND transfer_history_only = 0)) " +
            "AND ((source <> 'import' AND occurred_at > :asOf) OR (source = 'import' AND local_date >= :asOfDate))",
    )
    suspend fun countCountingAgainst(accountId: String, asOf: Instant, asOfDate: LocalDate): Int

    /** Marks the `account_id` side of rows that would count against the new anchor as history only. */
    @Query(
        "UPDATE transactions SET history_only = 1, updated_at = :now " +
            "WHERE account_id = :accountId AND history_only = 0 AND is_adjustment = 0 " +
            "AND ((source <> 'import' AND occurred_at > :asOf) OR (source = 'import' AND local_date >= :asOfDate))",
    )
    suspend fun markHistoryOnly(accountId: String, asOf: Instant, asOfDate: LocalDate, now: Instant): Int

    /** Marks the `transfer_account_id` side of rows that would count against the new anchor as history only. */
    @Query(
        "UPDATE transactions SET transfer_history_only = 1, updated_at = :now " +
            "WHERE transfer_account_id = :accountId AND transfer_history_only = 0 AND is_adjustment = 0 " +
            "AND ((source <> 'import' AND occurred_at > :asOf) OR (source = 'import' AND local_date >= :asOfDate))",
    )
    suspend fun markTransferHistoryOnly(accountId: String, asOf: Instant, asOfDate: LocalDate, now: Instant): Int
}

/** The aggregate of Requirement 70 up to its GROUP BY, shared by `AccountDao.flows` and `flowOf`. */
internal const val ACCOUNT_FLOWS_SQL =
    "SELECT a.id AS account_id, " +
        "COALESCE(SUM(CASE WHEN (t.account_id = a.id AND t.type = 'income' AND t.history_only = 0) " +
        "OR (t.transfer_account_id = a.id AND t.transfer_history_only = 0) " +
        "THEN t.amount_minor END), 0) AS in_minor, " +
        "COALESCE(SUM(CASE WHEN t.account_id = a.id AND t.type IN ('expense', 'transfer') " +
        "AND t.history_only = 0 THEN t.amount_minor END), 0) AS out_minor " +
        "FROM accounts a LEFT JOIN transactions t " +
        "ON (t.account_id = a.id OR t.transfer_account_id = a.id) AND t.is_adjustment = 0 " +
        "AND ((t.source <> 'import' AND t.occurred_at > a.balance_as_of) " +
        "OR (t.source = 'import' AND t.local_date >= a.as_of_date)) "
