package com.normans.financetracker

import android.net.Uri
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.core.time.SystemTimeSource
import com.normans.financetracker.core.time.occurrenceOf
import com.normans.financetracker.data.TransactionDraft
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.StatementReader
import com.normans.financetracker.ui.settings.CurrencyPickerViewModel
import com.normans.financetracker.ui.statement.ImportEvent
import com.normans.financetracker.ui.statement.ImportUiState
import com.normans.financetracker.ui.statement.ImportViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalTime
import java.util.Locale

/**
 * PRD §8.5 acceptance 1 on a real device: in airplane mode, add a transaction, import a CSV already
 * on the phone, change currency, "kill" the app (close the database), reopen it, and find all three
 * changes. Uses the app's real database file; invented data only.
 */
@RunWith(AndroidJUnit4::class)
class OfflineEndToEndTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private var airplaneWasOn = false

    private fun shell(cmd: String) {
        instrumentation.uiAutomation.executeShellCommand(cmd).close()
    }

    private fun airplaneOn() = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1

    @Before fun goOffline() {
        airplaneWasOn = airplaneOn()
        shell("cmd connectivity airplane-mode enable")
        val deadline = System.currentTimeMillis() + 10_000
        while (!airplaneOn() && System.currentTimeMillis() < deadline) Thread.sleep(200)
        context.deleteDatabase(AppDatabase.FILE_NAME)
    }

    @After fun restore() {
        if (!airplaneWasOn) shell("cmd connectivity airplane-mode disable")
    }

    private suspend fun <T> real(block: suspend () -> T): T = withContext(Dispatchers.Default) { withTimeout(15_000) { block() } }

    @Test fun offlineChangesSurviveAKill() = runBlocking {
        assertTrue("airplane mode should be on", airplaneOn())
        val first = AppContainer(context)

        // 1. Add a transaction by hand.
        val today = SystemTimeSource.today()
        val draft = TransactionDraft(TxType.EXPENSE, 4_210, "Offline grocery", null, null, occurrenceOf(today, LocalTime.NOON, SystemTimeSource.zone()))
        val currency = first.settings.settings().first().currency.code
        assertTrue(first.ledger.addManual(draft, currency).second != null)

        // 2. Import a CSV that is already on the phone.
        val csv = File(context.filesDir, "offline_statement.csv")
        csv.writeText(
            """
            Date,Description,Debit,Credit,Balance
            13/11/2026,OFFLINE CAFE,12.50,,987.50
            25/11/2026,OFFLINE SALARY,,"3,000.00","3,987.50"
            """.trimIndent(),
        )
        val importVm = withContext(Dispatchers.Main) {
            ImportViewModel(
                readFile = { StatementReader(context.contentResolver).read(Uri.fromFile(csv)) },
                imports = first.imports,
                settings = first.settings,
                time = first.time,
                locale = Locale.UK,
                pdf = first.pdfOpener,
                layouts = first.layouts,
            )
        }
        real { importVm.state.first { it is ImportUiState.Preview } }
        withContext(Dispatchers.Main) { importVm.save() }
        val saved = real { importVm.events.first() } as ImportEvent.Saved
        assertEquals(2, saved.result.saved)
        csv.delete()

        // 3. Change currency (rows exist, so the switch is confirmed first).
        val picker = withContext(Dispatchers.Main) { CurrencyPickerViewModel(first.settings, first.ledger) }
        withContext(Dispatchers.Main) { picker.pick(CurrencyCatalog.get("JPY")) }
        real { picker.state.first { it.pending != null } }
        withContext(Dispatchers.Main) { picker.confirm() }
        real { first.settings.settings().first { it.currency.code == "JPY" } }

        // 4. Kill: close the database. 5. Reopen from the file.
        first.db.close()
        val second = AppContainer(context)
        val settings = second.settings.settings().first()
        assertEquals("JPY", settings.currency.code)
        assertEquals(3, second.db.transactions().count())
        val imported = second.db.transactions().entriesBetween(0, Long.MAX_VALUE / 2)
        assertTrue(imported.any { it.title == "OFFLINE CAFE" && it.amountMinor == 1_250L })
        assertTrue(imported.any { it.title == "Offline grocery" && it.amountMinor == 4_210L })
        val batch = second.db.importBatches().all().single()
        assertEquals("offline_statement.csv", batch.fileName)
        assertTrue(second.db.transactions().byId(imported.first { it.title == "OFFLINE CAFE" }.id)!!.source == TxSource.IMPORT)
        second.db.close()
    }
}
