package com.normans.financetracker.data.db

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.normans.financetracker.core.log.AppLog

/**
 * Schema v1 holds every table slices 1, 2, 4, and 5 need. Slice 3 adds its review table through an
 * auto-migration from 1 to 2, slice 6 its stored statement layouts from 2 to 3, and Phase 2 slice 7
 * its accounts and transaction account columns from 3 to 4. There is no
 * destructive migration fallback anywhere (PRD §12).
 */
@Database(
    entities = [
        TransactionEntity::class,
        CategoryEntity::class,
        SettingsEntity::class,
        ImportBatchEntity::class,
        ReviewItemEntity::class,
        StatementLayoutEntity::class,
        AccountEntity::class,
        AccountMatcherEntity::class,
    ],
    version = 4,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
    ],
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun transactions(): TransactionDao
    abstract fun categories(): CategoryDao
    abstract fun settings(): SettingsDao
    abstract fun importBatches(): ImportBatchDao
    abstract fun reviewItems(): ReviewDao
    abstract fun layouts(): StatementLayoutDao
    abstract fun accounts(): AccountDao

    companion object {
        const val FILE_NAME = "finance.db"

        /** [name] null builds an in-memory database (tests). */
        fun build(context: Context, defaults: SeedDefaults, name: String? = FILE_NAME): AppDatabase {
            val builder = if (name == null) {
                Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            } else {
                Room.databaseBuilder(context, AppDatabase::class.java, name)
            }
            return builder
                .openHelperFactory(NonDestructiveOpenHelperFactory(onCorruption = { AppLog.event("db_corruption_reported") }))
                .addCallback(SeedCallback(defaults))
                .build()
        }
    }
}

enum class DbHealth { HEALTHY, CORRUPT }

/** Opens the database (creating and seeding it on first launch) and runs `PRAGMA quick_check`. */
object DatabaseHealth {
    fun check(db: AppDatabase): DbHealth = try {
        db.openHelper.writableDatabase.query("PRAGMA quick_check").use { cursor ->
            if (cursor.moveToFirst() && cursor.getString(0) == "ok") DbHealth.HEALTHY else DbHealth.CORRUPT
        }
    } catch (e: SQLiteException) {
        AppLog.warn("db_open_failed", e)
        DbHealth.CORRUPT
    } catch (e: IllegalStateException) {
        // Room reports a schema-integrity mismatch this way.
        AppLog.warn("db_integrity_failed", e)
        DbHealth.CORRUPT
    }
}
