package com.normans.financetracker.data

import android.database.SQLException
import com.normans.financetracker.core.log.AppLog
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.statement.ColumnMapping
import com.normans.financetracker.statement.ColumnSource
import com.normans.financetracker.statement.StoredLayouts
import java.util.UUID

/** A stored layout that fits this file: its id, and the column choices it gives. */
data class StoredMapping(val id: String, val mapping: ColumnMapping)

/** Each bank's column choices, kept on the phone (Requirement 63). */
class LayoutRepository(private val db: AppDatabase, private val time: TimeSource) {
    suspend fun find(source: ColumnSource): StoredMapping? {
        val layout = db.layouts().find(StoredLayouts.kind(source.kind), source.signature) ?: return null
        return StoredLayouts.toMapping(layout, source)?.let { StoredMapping(layout.id, it) }
    }

    /** Stores or replaces the layout for this heading. A failure here never undoes the saved import. */
    suspend fun save(source: ColumnSource, mapping: ColumnMapping) {
        if (!StoredLayouts.canStore(source.table)) return
        try {
            val existing = db.layouts().find(StoredLayouts.kind(source.kind), source.signature)
            val now = time.now()
            db.layouts().put(StoredLayouts.toEntity(source, mapping, existing?.id ?: UUID.randomUUID().toString(), existing?.createdAt ?: now, now))
        } catch (e: SQLException) {
            AppLog.warn("layout_store_failed", e)
        }
    }

    suspend fun markUsed(id: String) {
        try {
            db.layouts().touch(id, time.now())
        } catch (e: SQLException) {
            AppLog.warn("layout_touch_failed", e)
        }
    }
}
