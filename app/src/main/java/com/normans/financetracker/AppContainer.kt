package com.normans.financetracker

import android.content.Context
import com.normans.financetracker.core.time.SystemTimeSource
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.CategoryRepository
import com.normans.financetracker.data.ImportRepository
import com.normans.financetracker.data.LayoutRepository
import com.normans.financetracker.data.LedgerRepository
import com.normans.financetracker.data.ReviewRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.data.db.SeedDefaults
import com.normans.financetracker.notification.CaptureProcessor
import com.normans.financetracker.notification.NotificationAccess
import com.normans.financetracker.notification.SystemNotificationAccess
import com.normans.financetracker.statement.pdf.AndroidPdfOpener
import com.normans.financetracker.ui.capture.InstalledApps
import com.normans.financetracker.ui.capture.LauncherApps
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

    /** Accounts, computed balances, aliases, and assignment (slice 7). */
    val accounts = AccountRepository(db, time)
    val settings = SettingsRepository(db)
    val categories = CategoryRepository(db)
    val imports = ImportRepository(db, time)

    /** Each bank's column choices from Match columns (slice 6). */
    val layouts = LayoutRepository(db, time)
    val reviews = ReviewRepository(db, time)

    /** Parses notifications delivered to [com.normans.financetracker.notification.PaymentNotificationListener] (slice 3). */
    val capture = CaptureProcessor(db, settings, time)

    /** Launchable apps for Settings › Payment apps; tests replace this. */
    var installedApps: InstalledApps = LauncherApps(context.applicationContext)

    /** Whether system notification access is on; tests replace this. */
    var notificationAccess: NotificationAccess = SystemNotificationAccess(context.applicationContext)

    /** Reads text-layer PDF statements on the device, asking for a password when needed (slice 5). */
    val pdfOpener: PdfStatementOpener = AndroidPdfOpener(context.applicationContext)
}
