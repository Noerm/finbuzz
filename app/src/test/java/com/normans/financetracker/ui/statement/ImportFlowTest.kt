package com.normans.financetracker.ui.statement

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.MainDispatcherRule
import com.normans.financetracker.data.ImportRepository
import com.normans.financetracker.data.ImportResult
import com.normans.financetracker.data.LayoutRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.AmountLayout
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.StatementError
import com.normans.financetracker.statement.StatementFile
import com.normans.financetracker.ui.TestTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.time.LocalDate
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class ImportFlowTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val main = MainDispatcherRule()
    private val t = TestDb()

    @After fun close() = t.close()

    private val clearCsv = """
        Date,Description,Debit,Credit,Balance
        13/11/2026,GRAB FOOD,12.50,,987.50
        15/11/2026,SALARY NOV,,"3,000.00","3,987.50"
        16/11/2026,TNG RELOAD,50.00,,"3,937.50"
        Total,,62.50,"3,000.00",
    """.trimIndent()

    private fun vm(text: String? = null, bytes: ByteArray? = null, name: String = "maybank_nov.csv", fail: Boolean = false) = ImportViewModel(
        readFile = {
            if (fail) Result.failure(IOException("gone")) else Result.success(StatementFile(name, "text/csv", bytes ?: text!!.toByteArray()))
        },
        imports = ImportRepository(t.db, t.time),
        settings = SettingsRepository(t.db),
        time = t.time,
        locale = Locale.UK,
        pdf = null,
        layouts = LayoutRepository(t.db, t.time),
    )

    private suspend fun <T> real(block: suspend () -> T): T =
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(5_000) { block() } }

    private fun ImportViewModel.awaitState(predicate: (ImportUiState) -> Boolean): ImportUiState =
        runBlocking { real { state.first(predicate) } }

    @Test fun clearCsvGoesStraightToThePreviewWithUnreadableCounted() {
        val vm = vm(clearCsv)
        val s = vm.awaitState { it is ImportUiState.Preview } as ImportUiState.Preview
        assertEquals(3, s.plan.rows.size)
        assertEquals(1, s.plan.unreadable)
        assertTrue(s.plan.rows.all { it.checked })
        assertEquals(0, runBlocking { t.db.transactions().count() }) // nothing written before confirm
    }

    @Test fun savingWritesOnlyCheckedRowsAndReportsTheResult() {
        val vm = vm(clearCsv)
        val s = vm.awaitState { it is ImportUiState.Preview } as ImportUiState.Preview
        vm.toggle(s.plan.rows.first { it.originalTitle == "TNG RELOAD" }.index)
        vm.save()
        val event = runBlocking { real { vm.events.first() } } as ImportEvent.Saved
        assertEquals(2, event.result.saved)
        assertEquals(2, runBlocking { t.db.transactions().count() })
    }

    @Test fun ambiguousFileOpensMatchColumnsPrefilledWithDetections() {
        val vm = vm("Txn Dt,Particulars,Out,In\n03/11/2026,GRAB*FOOD,12.50,\n05/11/2026,SALARY NOV,,3000\n")
        val s = vm.awaitState { it is ImportUiState.Mapping } as ImportUiState.Mapping
        assertEquals(1, s.selection.description)
        assertEquals(null, s.selection.date)
        assertEquals(DateOrder.DMY, s.selection.dateOrder) // UK locale suggestion
        assertTrue(!s.selection.complete)

        // A wrong date column reads nothing: inline error, still on Match columns.
        vm.updateSelection { it.copy(date = 1, debit = 2, credit = 3, layout = AmountLayout.SPLIT) }
        vm.applyMapping()
        val err = vm.awaitState { it is ImportUiState.Mapping && it.noRows } as ImportUiState.Mapping
        assertTrue(err.noRows)

        vm.updateSelection { it.copy(date = 0) }
        vm.applyMapping()
        val preview = vm.awaitState { it is ImportUiState.Preview } as ImportUiState.Preview
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME), preview.plan.rows.map { it.type })
    }

    @Test fun fileErrorsMapToTheirMessages() {
        assertEquals(ImportUiState.Failed(StatementError.CannotOpen), vm(fail = true).awaitState { it is ImportUiState.Failed })
        assertEquals(
            ImportUiState.Failed(StatementError.Unsupported),
            vm("OFXHEADER:100\nDATA:OFXSGML\n<OFX></OFX>", name = "bank.ofx").awaitState { it is ImportUiState.Failed },
        )
        assertEquals(ImportUiState.Failed(StatementError.NoTransactions), vm("Date,Description,Amount\n").awaitState { it is ImportUiState.Failed })
        assertEquals(
            ImportUiState.Failed(StatementError.NothingReadable(2)),
            vm("Date,Description,Amount\n99/99/2026,A,-1.00\nxx,B,-2.00\n").awaitState { it is ImportUiState.Failed },
        )
        // Without the slice 5 opener, a PDF is reported as unsupported.
        assertEquals(
            ImportUiState.Failed(StatementError.Unsupported),
            vm(bytes = "%PDF-1.7\n...".toByteArray(), name = "s.pdf").awaitState { it is ImportUiState.Failed },
        )
    }

    @Test fun previewScreenShowsCountsBannersAndDisablesSaveWithNoSelection() {
        // One manual row repeats the statement's first row.
        runBlocking { t.add(TxType.EXPENSE, 1_250, LocalDate.of(2026, 11, 13), "grab food") }
        val vm = vm(clearCsv)
        vm.awaitState { it is ImportUiState.Preview }
        compose.setContent {
            TestTheme { ImportScreen(vm, emptyList(), onExit = {}, onChooseAnother = {}, onEnterByHand = {}, onSaved = {}) }
        }
        compose.onNodeWithText("Review 3 rows").assertIsDisplayed()
        compose.onNodeWithTag("preview_counts").assertIsDisplayed()
        compose.onNode(hasText("2 selected · 1 possible duplicate · 1 line unreadable")).assertIsDisplayed()
        compose.onNodeWithText("Possible duplicate of \"grab food\" on 13 Nov").assertIsDisplayed()
        compose.onNodeWithText("Save 2 transactions").assertIsEnabled()
        compose.onNodeWithText("Select none").performClick()
        compose.onNodeWithText("Select rows to save").assertIsNotEnabled()
        compose.onNodeWithText("Select all").performClick()
        compose.onNodeWithText("Save 3 transactions").assertIsEnabled()
    }

    @Test fun reimportShowsTheAllDuplicatesBannerAndNothingIsSelected() {
        val first = vm(clearCsv)
        first.awaitState { it is ImportUiState.Preview }
        first.save()
        runBlocking { real { first.events.first() } }

        val second = vm(clearCsv)
        val s = second.awaitState { it is ImportUiState.Preview } as ImportUiState.Preview
        assertTrue(s.plan.allDuplicates)
        compose.setContent {
            TestTheme { ImportScreen(second, emptyList(), onExit = {}, onChooseAnother = {}, onEnterByHand = {}, onSaved = {}) }
        }
        compose.onNodeWithText("Everything in this file is already in your ledger.").assertIsDisplayed()
        compose.onNodeWithText("Select rows to save").assertIsNotEnabled()
    }

    @Test fun mixedCurrencyBannerNamesTheActiveSymbol() {
        val vm = vm("Date,Description,Amount,Currency\n13/11/2026,Coffee,-4.50,MYR\n14/11/2026,Hotel,-100.00,USD\n")
        vm.awaitState { it is ImportUiState.Preview }
        compose.setContent {
            TestTheme { ImportScreen(vm, emptyList(), onExit = {}, onChooseAnother = {}, onEnterByHand = {}, onSaved = {}) }
        }
        compose.onNodeWithText("This file has more than one currency. Amounts were not converted; all rows use RM.").assertIsDisplayed()
    }

    @Test fun discardAsksFirstAndWritesNothing() {
        val vm = vm(clearCsv)
        vm.awaitState { it is ImportUiState.Preview }
        var exited = false
        compose.setContent {
            TestTheme { ImportScreen(vm, emptyList(), onExit = { exited = true }, onChooseAnother = {}, onEnterByHand = {}, onSaved = {}) }
        }
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("Discard import?").assertIsDisplayed()
        compose.onNodeWithText("Nothing will be saved.").assertIsDisplayed()
        compose.onNodeWithText("Discard").performClick()
        assertTrue(exited)
        assertEquals(0, runBlocking { t.db.transactions().count() })
    }

    @Test fun matchColumnsKeepsContinueDisabledUntilRequiredFieldsAreSet() {
        val vm = vm("Txn Dt,Particulars,Out,In\n03/11/2026,GRAB*FOOD,12.50,\n")
        vm.awaitState { it is ImportUiState.Mapping }
        compose.setContent {
            TestTheme { ImportScreen(vm, emptyList(), onExit = {}, onChooseAnother = {}, onEnterByHand = {}, onSaved = {}) }
        }
        compose.onNodeWithText("Match columns").assertIsDisplayed()
        compose.onNodeWithTag("map_continue").assertIsNotEnabled()
        vm.updateSelection { it.copy(date = 0, debit = 2, credit = 3, layout = AmountLayout.SPLIT) }
        compose.waitForIdle()
        compose.onNodeWithTag("map_continue").assertIsEnabled()
    }

    @Test fun fileErrorScreenOffersBothWaysOut() {
        val vm = vm("Date,Description,Amount\n")
        vm.awaitState { it is ImportUiState.Failed }
        var chose = false
        var byHand = false
        compose.setContent {
            TestTheme { ImportScreen(vm, emptyList(), onExit = {}, onChooseAnother = { chose = true }, onEnterByHand = { byHand = true }, onSaved = {}) }
        }
        compose.onNodeWithText("No transactions found in this file.").assertIsDisplayed()
        compose.onNodeWithText("Choose another file").performClick()
        compose.onNodeWithText("Enter by hand").performClick()
        assertTrue(chose && byHand)
    }

    @Test fun resultSheetShowsCountsAndMonthChips() {
        val result = ImportResult(
            com.normans.financetracker.statement.StatementKind.CSV, 38, 4, 3,
            sortedMapOf(java.time.YearMonth.of(2026, 11) to 30, java.time.YearMonth.of(2026, 12) to 8),
        )
        var picked: java.time.YearMonth? = null
        compose.setContent { TestTheme { ImportResultSheet(result, onMonth = { picked = it }, onDone = {}) } }
        compose.onNodeWithText("Import complete").assertIsDisplayed()
        // CSV: the unreadable part only appears for PDFs (UI.md §5.4).
        compose.onNodeWithText("38 saved · 4 skipped as duplicates").assertIsDisplayed()
        compose.onNodeWithText("Nov 2026 · 30").performClick()
        assertEquals(java.time.YearMonth.of(2026, 11), picked)
    }
}
