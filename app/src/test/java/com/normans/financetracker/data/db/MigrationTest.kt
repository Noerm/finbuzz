package com.normans.financetracker.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.MatcherKind
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.domain.WeekStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Task 6.6: a version 2 database, built from the exported 2.json, opens as version 3 through the
 * auto-migration, keeps every row, and gains the empty statement_layouts table. Room checks the
 * migrated tables against the version 3 entities as it opens, and fails the open if they differ.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "migration-test.db"

    @After fun delete() {
        context.deleteDatabase(name)
    }

    private fun schema(version: Int): JSONObject =
        JSONObject(File("schemas/com.normans.financetracker.data.db.AppDatabase/$version.json").readText()).getJSONObject("database")

    /** Creates the tables, indices, and Room's identity row exactly as version [version] declares them. */
    private fun create(version: Int): SQLiteDatabase {
        val file = context.getDatabasePath(name).apply { parentFile!!.mkdirs() }
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        val s = schema(version)
        val entities = s.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            val table = e.getString("tableName")
            db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = e.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
        }
        val setup = s.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
        db.version = version
        return db
    }

    @Test fun version2DataSurvivesTheMoveToVersion3() = runBlocking {
        val now = Instant.parse("2026-12-11T04:00:00Z").toEpochMilli()
        create(2).use { db ->
            db.execSQL("INSERT INTO categories VALUES ('c1', 'food', 'Food', 'expense', 0, 0)")
            db.execSQL("INSERT INTO settings VALUES (1, NULL, 'system', 'MYR', 0, 'monday', 1, 'com.example.bank')")
            db.execSQL("INSERT INTO import_batches VALUES ('b1', 'nov.csv', $now, 1, 0)")
            db.execSQL(
                "INSERT INTO transactions VALUES ('t1', 'expense', 1250, 'MYR', 'Coffee', 'c1', NULL, $now, 480, 20798, " +
                    "'import', 'b1', 'hash-1', NULL, NULL, $now, $now)",
            )
            db.execSQL(
                "INSERT INTO review_items VALUES ('r1', 'key|1', 'com.example.bank', $now, 480, 'no_amount', 'Invented text', " +
                    "'', NULL, NULL, $now)",
            )
        }

        val room = AppDatabase.build(context, SeedDefaults("MYR", false, WeekStart.MONDAY), name)
        try {
            assertEquals(DbHealth.HEALTHY, DatabaseHealth.check(room))
            assertEquals(4, room.openHelper.readableDatabase.version)
            assertEquals(1, room.transactions().count())
            assertEquals(listOf("Food"), room.categories().allOnce().map { it.name })
            assertEquals(listOf("nov.csv"), room.importBatches().all().map { it.fileName })
            val settings = room.openHelper.readableDatabase.query("SELECT capture_app_ids FROM settings").use { c ->
                c.moveToFirst()
                c.getString(0)
            }
            assertEquals("com.example.bank", settings)
            assertEquals(1, room.openHelper.readableDatabase.query("SELECT COUNT(*) FROM review_items").use { c -> c.moveToFirst(); c.getInt(0) })
            assertTrue(room.layouts().all().isEmpty())
            val index = room.openHelper.readableDatabase.query(
                "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'statement_layouts'",
            ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            assertTrue(index.toString(), "index_statement_layouts_kind_signature" in index)
        } finally {
            room.close()
        }
    }

    @Test fun theExportedVersion3SchemaHasTheLayoutsTable() {
        val entities = schema(3).getJSONArray("entities")
        val tables = (0 until entities.length()).map { entities.getJSONObject(it).getString("tableName") }
        assertTrue(tables.toString(), "statement_layouts" in tables)
        assertEquals(schema(2).getJSONArray("entities").length() + 1, tables.size)
    }

    private fun scalar(db: androidx.sqlite.db.SupportSQLiteDatabase, sql: String): Long =
        db.query(sql).use { c -> c.moveToFirst(); c.getLong(0) }

    /** Task 7.2, Requirement 96.1 and 96.2: a version 3 database keeps every row and every Phase 1 figure. */
    @Test fun version3DataSurvivesTheMoveToVersion4() = runBlocking {
        val now = Instant.parse("2026-12-11T04:00:00Z").toEpochMilli()
        create(3).use { db ->
            db.execSQL("INSERT INTO categories VALUES ('c1', 'food', 'Food', 'expense', 0, 0)")
            db.execSQL("INSERT INTO categories VALUES ('c2', 'salary', 'Salary', 'income', 1, 0)")
            db.execSQL("INSERT INTO settings VALUES (1, NULL, 'system', 'MYR', 0, 'monday', 1, 'com.example.bank')")
            db.execSQL("INSERT INTO import_batches VALUES ('b1', 'nov.csv', $now, 1, 0)")
            db.execSQL(
                "INSERT INTO transactions VALUES ('t1', 'expense', 1250, 'MYR', 'Coffee', 'c1', NULL, $now, 480, 20798, " +
                    "'import', 'b1', 'hash-1', NULL, NULL, $now, $now)",
            )
            db.execSQL(
                "INSERT INTO transactions VALUES ('t2', 'income', 500000, 'MYR', 'Pay', 'c2', 'note', $now, 480, 20798, " +
                    "'manual', NULL, NULL, NULL, NULL, $now, $now)",
            )
            db.execSQL(
                "INSERT INTO review_items VALUES ('r1', 'key|1', 'com.example.bank', $now, 480, 'no_amount', 'Invented text', " +
                    "'', NULL, NULL, $now)",
            )
            db.execSQL(
                "INSERT INTO statement_layouts VALUES ('l1', 'csv', 'date|details|amount', 'date', 'details', 'amount', " +
                    "NULL, NULL, NULL, 'signed', 'dmy', $now, $now)",
            )
        }

        val room = AppDatabase.build(context, SeedDefaults("MYR", false, WeekStart.MONDAY), name)
        try {
            assertEquals(DbHealth.HEALTHY, DatabaseHealth.check(room))
            val sql = room.openHelper.writableDatabase
            assertEquals(4L, scalar(sql, "PRAGMA user_version"))

            // Every Phase 1 row is still there, with its values.
            assertEquals(2, room.transactions().count())
            assertEquals(listOf("Food", "Salary"), room.categories().allOnce().map { it.name })
            assertEquals(listOf("nov.csv"), room.importBatches().all().map { it.fileName })
            assertEquals(1, room.layouts().all().size)
            assertEquals(1L, scalar(sql, "SELECT COUNT(*) FROM review_items"))
            assertEquals("com.example.bank", room.settings().current()!!.captureAppIds)
            val coffee = room.transactions().byId("t1")!!
            assertEquals(1250L, coffee.amountMinor)
            assertEquals("hash-1", coffee.sourceHash)

            // Requirement 96.2: with no account added, the Phase 1 balance is unchanged (500000 - 1250).
            assertEquals(498750L, room.transactions().balance().first())

            // Requirement 96.2: the month totals are unchanged too. Both rows are on 2026-12-11 (epoch day 20798).
            val month = YearMonth.of(2026, 12)
            val totals = room.transactions().monthTotals(month.atDay(1).toEpochDay(), month.atEndOfMonth().toEpochDay()).first()
            assertEquals(MonthTotals(rowCount = 2, incomeMinor = 500000L, expenseMinor = 1250L), totals)
            // A month with no rows stays empty.
            val november = YearMonth.of(2026, 11)
            assertEquals(
                MonthTotals.EMPTY,
                room.transactions().monthTotals(november.atDay(1).toEpochDay(), november.atEndOfMonth().toEpochDay()).first(),
            )

            // The new columns are empty or false on old rows.
            assertNull(coffee.accountId)
            assertNull(coffee.transferAccountId)
            assertFalse(coffee.isAdjustment)
            assertFalse(coffee.historyOnly)
            assertFalse(coffee.transferHistoryOnly)
            assertEquals(0L, scalar(sql, "SELECT COUNT(*) FROM transactions WHERE account_id IS NOT NULL OR transfer_account_id IS NOT NULL"))
            assertEquals(0L, scalar(sql, "SELECT COUNT(*) FROM transactions WHERE is_adjustment <> 0 OR history_only <> 0 OR transfer_history_only <> 0"))

            // The two new tables exist and start empty.
            assertTrue(room.accounts().all().isEmpty())
            assertEquals(0, room.accounts().matcherCount())
            val indices = sql.query(
                "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'transactions'",
            ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            assertTrue(indices.toString(), "index_transactions_account_id" in indices)
            assertTrue(indices.toString(), "index_transactions_transfer_account_id" in indices)
        } finally {
            room.close()
        }
    }

    /** Accounts, matchers, and the new transaction columns round-trip after the upgrade. */
    @Test fun version4StoresAccountsMatchersAndTransactionLinks() = runBlocking {
        val now = Instant.parse("2026-12-11T04:00:00Z")
        create(3).close()
        val room = AppDatabase.build(context, SeedDefaults("MYR", false, WeekStart.MONDAY), name)
        try {
            assertEquals(DbHealth.HEALTHY, DatabaseHealth.check(room))
            val dao = room.accounts()
            val card = AccountEntity(
                id = "a1", name = "Test Card", type = AccountType.CREDIT_CARD, provider = "Example Bank", last4 = "1234",
                anchorMinor = 25000, balanceAsOf = now, asOfDate = LocalDate.of(2026, 12, 11),
                creditLimitMinor = 500000, statementDate = LocalDate.of(2026, 12, 5), dueDay = 25, reminderDays = 3,
                createdAt = now, updatedAt = now,
            )
            dao.insert(card)
            dao.insert(AccountEntity(
                id = "a2", name = "Test Savings", type = AccountType.SAVINGS, provider = "Example Bank",
                anchorMinor = -100, balanceAsOf = now, asOfDate = LocalDate.of(2026, 12, 11), createdAt = now, updatedAt = now,
            ))
            dao.insertMatcher(AccountMatcherEntity("a1", MatcherKind.APP, "com.example.bank"))
            dao.insertMatcher(AccountMatcherEntity("a1", MatcherKind.KEYWORD, "visa"))

            assertEquals(card, dao.byId("a1"))
            assertEquals(AccountFamily.REVOLVING, dao.byId("a1")!!.type.family)
            assertEquals(false, dao.byId("a2")!!.archived)
            assertEquals(-100L, dao.byId("a2")!!.anchorMinor)
            assertEquals(listOf(MatcherKind.APP, MatcherKind.KEYWORD), dao.matchersOf("a1").map { it.kind })

            // Unique on all three columns.
            assertTrue(runCatching { dao.insertMatcher(AccountMatcherEntity("a1", MatcherKind.APP, "com.example.bank")) }.isFailure)
            // The same value on another kind, or another account, is allowed.
            dao.insertMatcher(AccountMatcherEntity("a2", MatcherKind.APP, "com.example.bank"))
            assertEquals(3, dao.matcherCount())

            room.transactions().insert(
                TransactionEntity(
                    id = "t1", type = TxType.EXPENSE, amountMinor = 900, currencyCode = "MYR", title = "Transfer out",
                    categoryId = null, note = null, occurredAt = now, utcOffsetMinutes = 480,
                    localDate = LocalDate.of(2026, 12, 11), source = TxSource.MANUAL, importBatchId = null, sourceHash = null,
                    sourceApp = null, notificationKey = null, createdAt = now, updatedAt = now,
                    accountId = "a1", transferAccountId = "a2", isAdjustment = true, historyOnly = true, transferHistoryOnly = true,
                ),
            )
            val stored = room.transactions().byId("t1")!!
            assertEquals("a1", stored.accountId)
            assertEquals("a2", stored.transferAccountId)
            assertTrue(stored.isAdjustment && stored.historyOnly && stored.transferHistoryOnly)

            // Deleting an account removes its aliases and leaves other accounts' aliases alone.
            room.openHelper.writableDatabase.execSQL("DELETE FROM accounts WHERE id = 'a1'")
            assertEquals(1, dao.matcherCount())
        } finally {
            room.close()
        }
    }

    @Test fun theExportedVersion4SchemaHasTheAccountTablesAndColumns() {
        val entities = schema(4).getJSONArray("entities")
        val byName = (0 until entities.length()).associate { entities.getJSONObject(it).getString("tableName") to entities.getJSONObject(it) }
        assertEquals(schema(3).getJSONArray("entities").length() + 2, byName.size)
        assertTrue(byName.keys.toString(), "accounts" in byName && "account_matchers" in byName)

        fun columns(table: String): Set<String> {
            val fields = byName.getValue(table).getJSONArray("fields")
            return (0 until fields.length()).map { fields.getJSONObject(it).getString("columnName") }.toSet()
        }
        assertEquals(
            setOf(
                "id", "name", "type", "provider", "last4", "anchor_minor", "balance_as_of", "as_of_date", "credit_limit_minor",
                "principal_minor", "statement_date", "due_day", "reminder_days", "archived", "created_at", "updated_at",
            ),
            columns("accounts"),
        )
        assertEquals(setOf("account_id", "kind", "value"), columns("account_matchers"))
        val added = columns("transactions") - schema(3).getJSONArray("entities").let { arr ->
            val t = (0 until arr.length()).map { arr.getJSONObject(it) }.first { it.getString("tableName") == "transactions" }
            val f = t.getJSONArray("fields")
            (0 until f.length()).map { f.getJSONObject(it).getString("columnName") }.toSet()
        }
        assertEquals(setOf("account_id", "transfer_account_id", "is_adjustment", "history_only", "transfer_history_only"), added)
    }
}
