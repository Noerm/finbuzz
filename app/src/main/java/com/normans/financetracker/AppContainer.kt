package com.normans.financetracker

import android.content.Context
import com.normans.financetracker.core.time.SystemTimeSource
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.data.CategoryRepository
import com.normans.financetracker.data.ImportRepository
import com.normans.financetracker.data.LedgerRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.data.db.SeedDefaults
import com.normans.financetracker.statement.pdf.AndroidPdfOpener
import com.normans.financetracker.ui.statement.PdfStatementOpener
import java.util.Locale

/** Manual dependency injection: one instance per process, built by [FinanceTrackerApp]. */
class AppContainer(
    context: Context,
    val time: TimeSource = SystemTimeSource,
    databaseName: String? = AppDatabase.FILE_NAME,
) {
    val db: AppDatabase = AppDatabase.build(context.applicationContext, SeedDefaults.forLocale(Locale.getDefault()), databaseName)
    val ledger = LedgerRepository(db, time)
    val settings = SettingsRepository(db)
    val categories = CategoryRepository(db)
    val imports = ImportRepository(db, time)

    /** Reads text-layer PDF statements on the device, asking for a password when needed (slice 5). */
    val pdfOpener: PdfStatementOpener = AndroidPdfOpener(context.applicationContext, settings, time)
}
