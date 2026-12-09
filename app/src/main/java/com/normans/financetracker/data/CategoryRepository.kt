package com.normans.financetracker.data

import android.database.sqlite.SQLiteException
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.data.db.CategoryEntity
import kotlinx.coroutines.flow.Flow

/** Built-in categories: rename and hide only, no new categories in v1 (PRD §15 Q3). */
class CategoryRepository(db: AppDatabase) {
    private val dao = db.categories()

    fun categories(): Flow<List<CategoryEntity>> = dao.all()

    suspend fun rename(id: String, name: String): WriteResult {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return WriteResult.Failed
        return runWrite("category_rename") {
            if (dao.rename(id, trimmed) != 1) throw SQLiteException("row missing")
        }
    }

    suspend fun setHidden(id: String, hidden: Boolean): WriteResult = runWrite("category_hide") {
        if (dao.setHidden(id, hidden) != 1) throw SQLiteException("row missing")
    }
}
