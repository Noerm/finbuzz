package com.normans.financetracker.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.domain.WeekStart
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant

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
            assertEquals(3, room.openHelper.readableDatabase.version)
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
}
