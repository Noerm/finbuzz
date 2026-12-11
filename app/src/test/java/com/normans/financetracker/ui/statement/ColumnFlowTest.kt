package com.normans.financetracker.ui.statement

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.MainDispatcherRule
import com.normans.financetracker.data.ImportRepository
import com.normans.financetracker.data.LayoutRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.data.db.StatementLayoutEntity
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.AmountLayout
import com.normans.financetracker.statement.StatementFile
import com.normans.financetracker.statement.TotalsCheck
import com.normans.financetracker.statement.pdf.AndroidPdfOpener
import com.normans.financetracker.statement.pdf.PositionedPdf
import com.normans.financetracker.statement.pdf.TableFixtures
import com.normans.financetracker.ui.TestTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Locale

/** Tasks 6.5–6.8 in the import flow: Match columns, Change columns, stored layouts, and the totals check. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ColumnFlowTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val main = MainDispatcherRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val t = TestDb()

    @After fun close() = t.close()

    /** A heading the App doesn't know: "Txn Dt" and "Out"/"In" need Match columns. */
    private val unknownHeading = "Txn Dt,Particulars,Out,In\n"
    private val november = unknownHeading + "03/11/2026,GRAB*FOOD,12.50,\n05/11/2026,SALARY NOV,,3000\n"
    private val december = unknownHeading + "02/12/2026,KEDAI CONTOH,8.00,\n04/12/2026,REFUND CONTOH,,15.00\n"
    private val clear = "Date,Description,Debit,Credit\n13/11/2026,GRAB FOOD,12.50,\n15/11/2026,SALARY NOV,,3000.00\n"

    private fun vm(name: String, type: String, bytes: ByteArray) = ImportViewModel(
        readFile = { Result.success(StatementFile(name, type, bytes)) },
        imports = ImportRepository(t.db, t.time),
        settings = SettingsRepository(t.db),
        time = t.time,
        locale = Locale.UK,
        pdf = AndroidPdfOpener(context),
        layouts = LayoutRepository(t.db, t.time),
    )

    private fun csv(text: String, name: String = "bank_nov.csv") = vm(name, "text/csv", text.toByteArray())
    private fun pdf(bytes: ByteArray, name: String = "statement_nov.pdf") = vm(name, "application/pdf", bytes)

    private suspend fun <T> real(block: suspend () -> T): T =
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(20_000) { block() } }

    private fun ImportViewModel.await(predicate: (ImportUiState) -> Boolean): ImportUiState = runBlocking { real { state.first(predicate) } }

    /** The first screen after reading: Match columns or the Preview. */
    private fun ImportViewModel.firstScreen(): ImportUiState = await { it is ImportUiState.Mapping || it is ImportUiState.Preview || it is ImportUiState.Failed }

    private fun ImportViewModel.saveAndWait() {
        save()
        runBlocking { real { events.first() } }
    }

    private fun stored(): List<StatementLayoutEntity> = runBlocking { t.db.layouts().all() }

    private fun mapUnknownHeading(vm: ImportViewModel) {
        vm.updateSelection { it.copy(date = 0, description = 1, layout = AmountLayout.SPLIT, debit = 2, credit = 3) }
        vm.applyMapping()
    }

    @Test fun matchColumnsIsRememberedSoTheNextStatementSkipsIt() {
        val first = csv(november)
        assertTrue(first.firstScreen() is ImportUiState.Mapping)
        mapUnknownHeading(first)
        val preview = first.await { it is ImportUiState.Preview } as ImportUiState.Preview
        assertTrue(preview.columns)
        first.saveAndWait()

        val layout = stored().single()
        assertEquals("csv", layout.kind)
        assertEquals("txn dt|particulars|out|in", layout.signature)
        assertEquals(listOf("txn dt", "particulars", null, "out", "in", null), listOf(
            layout.dateColumn, layout.descriptionColumn, layout.amountColumn, layout.debitColumn, layout.creditColumn, layout.balanceColumn,
        ))
        assertEquals("split", layout.amountLayout)
        assertEquals("DMY", layout.dateOrder)
        // No statement content: no amounts, descriptions, or file name (Requirement 63.4).
        val text = with(layout) {
            listOf(kind, signature, dateColumn, descriptionColumn, amountColumn, debitColumn, creditColumn, balanceColumn, amountLayout, dateOrder)
        }.joinToString("|")
        listOf("GRAB", "SALARY", "12.50", "3000", "bank_nov").forEach { assertFalse("$it was stored", text.contains(it, ignoreCase = true)) }

        val next = csv(december, "bank_dec.csv")
        val s = next.firstScreen() as ImportUiState.Preview
        assertEquals(listOf("KEDAI CONTOH", "REFUND CONTOH"), s.plan.rows.map { it.title })
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME), s.plan.rows.map { it.type })
    }

    @Test fun discardingAnImportStoresNoLayout() {
        val vm = csv(november)
        vm.firstScreen()
        mapUnknownHeading(vm)
        vm.await { it is ImportUiState.Preview }
        vm.cancel()
        assertTrue(stored().isEmpty())
        assertEquals(0, runBlocking { t.db.transactions().count() })
    }

    @Test fun changeColumnsRebuildsTheRowsAndReplacesTheStoredLayout() {
        val vm = csv(clear)
        val preview = vm.firstScreen() as ImportUiState.Preview
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME), preview.plan.rows.map { it.type })
        vm.changeColumns()
        val mapping = vm.await { it is ImportUiState.Mapping } as ImportUiState.Mapping
        assertTrue(mapping.changing)
        assertEquals(AmountLayout.SPLIT, mapping.selection.layout)
        assertEquals(2 to 3, mapping.selection.debit to mapping.selection.credit)

        // Swap debit and credit: the rows are rebuilt with the new choice.
        vm.updateSelection { it.copy(debit = 3, credit = 2) }
        vm.applyMapping()
        val rebuilt = vm.await { it is ImportUiState.Preview } as ImportUiState.Preview
        assertEquals(listOf(TxType.INCOME, TxType.EXPENSE), rebuilt.plan.rows.map { it.type })
        vm.saveAndWait()
        val first = stored().single()
        assertEquals("credit" to "debit", first.debitColumn to first.creditColumn)

        // The next file with this heading uses the stored choice; changing it again replaces it.
        val again = csv(clear.replace("13/11/2026", "20/11/2026"), "other.csv")
        val reused = again.firstScreen() as ImportUiState.Preview
        assertEquals(listOf(TxType.INCOME, TxType.EXPENSE), reused.plan.rows.map { it.type })
        again.changeColumns()
        again.await { it is ImportUiState.Mapping }
        again.updateSelection { it.copy(debit = 2, credit = 3) }
        again.applyMapping()
        again.await { it is ImportUiState.Preview }
        again.saveAndWait()
        val replaced = stored().single()
        assertEquals(first.id, replaced.id)
        assertEquals("debit" to "credit", replaced.debitColumn to replaced.creditColumn)
    }

    @Test fun backFromChangeColumnsReturnsToTheSamePreview() {
        val vm = csv(clear)
        vm.firstScreen()
        vm.toggle(0)
        val edited = vm.await { it is ImportUiState.Preview && it.edited } as ImportUiState.Preview
        vm.changeColumns()
        vm.await { it is ImportUiState.Mapping }
        assertTrue(vm.backFromMapping())
        assertEquals(edited, vm.state.value)
    }

    @Test fun changeColumnsAsksFirstOnlyWhenRowsWereEdited() {
        val vm = csv(clear)
        vm.firstScreen()
        compose.setContent { TestTheme { ImportScreen(vm, emptyList(), {}, {}, {}, {}) } }

        // Nothing edited: straight to Match columns, and Back returns to the Preview.
        compose.onNodeWithTag("preview_change_columns").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Choose which column is which. Sample from your file:").assertIsDisplayed()
        assertTrue(vm.backFromMapping())
        compose.waitForIdle()

        // An unchecked row is an edit: the question comes first, and Cancel keeps the edit.
        compose.onNodeWithTag("check_0").performClick()
        compose.onNodeWithTag("preview_change_columns").performClick()
        compose.onNodeWithText("Change columns?").assertIsDisplayed()
        compose.onNodeWithText("Your edits to these rows will be lost.").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertTrue((vm.state.value as ImportUiState.Preview).edited)

        compose.onNodeWithTag("preview_change_columns").performClick()
        compose.onNode(hasText("Change columns") and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()
        assertTrue(vm.state.value is ImportUiState.Mapping)
    }

    @Test fun continueWaitsForEachLayoutsColumns() {
        val vm = csv(november)
        vm.firstScreen()
        compose.setContent { TestTheme { ImportScreen(vm, emptyList(), {}, {}, {}, {}) } }
        vm.updateSelection { it.copy(date = 0, description = 1, layout = AmountLayout.BALANCE, amount = 2, balance = null) }
        compose.waitForIdle()
        compose.onNodeWithText("Balance column").assertExists()
        compose.onNodeWithTag("map_continue").assertIsNotEnabled()
        vm.updateSelection { it.copy(balance = 3) }
        compose.waitForIdle()
        compose.onNodeWithTag("map_continue").assertIsEnabled()
        compose.onNodeWithTag("map_layout_charges").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(AmountLayout.CHARGES_UNLESS_CREDIT, (vm.state.value as ImportUiState.Mapping).selection.layout)
        compose.onNodeWithTag("map_continue").assertIsEnabled()
        compose.onNodeWithText("Amount and balance columns").assertExists()
        compose.onNodeWithText("Charges unless marked CR").assertExists()
    }

    @Test fun aPdfTableTheAppCantSettleOpensMatchColumnsAndIsRememberedAsPdf() {
        val bytes = PositionedPdf.build(context, TableFixtures.unsettled())
        val first = pdf(bytes)
        val mapping = first.firstScreen() as ImportUiState.Mapping
        assertEquals(listOf("Date", "Details", "Amount"), mapping.header)
        assertEquals(listOf(0, 1, 2), listOf(mapping.selection.date, mapping.selection.description, mapping.selection.amount))
        first.updateSelection { it.copy(layout = AmountLayout.CHARGES_UNLESS_CREDIT) }
        first.applyMapping()
        val preview = first.await { it is ImportUiState.Preview } as ImportUiState.Preview
        assertEquals(listOf(TxType.EXPENSE, TxType.EXPENSE), preview.plan.rows.map { it.type })
        first.saveAndWait()
        assertEquals("pdf", stored().single().kind)

        val again = pdf(bytes, "statement_dec.pdf")
        assertTrue("the stored layout skips Match columns", again.firstScreen() is ImportUiState.Preview)
    }

    @Test fun thePreviewConfirmsTotalsThatMatch() {
        val vm = pdf(PositionedPdf.build(context, TableFixtures.savings()))
        val preview = vm.firstScreen() as ImportUiState.Preview
        assertEquals(TotalsCheck.Matches, preview.totals)
        compose.setContent { TestTheme { ImportScreen(vm, emptyList(), {}, {}, {}, {}) } }
        compose.onNodeWithText("Matches the statement's totals.").assertIsDisplayed()
    }

    @Test fun totalsThatDontAddUpWarnWithTheDifferenceButSavingStillWorks() {
        // The statement prints 45.00 more in debits than the rows hold.
        val vm = pdf(PositionedPdf.build(context, TableFixtures.savings(totalDebit = "515.70")))
        val preview = vm.firstScreen() as ImportUiState.Preview
        assertEquals(TotalsCheck.Mismatch(4_500), preview.totals)
        var saved = 0
        // The screen collects the saved event itself, so the test waits for its callback.
        compose.setContent { TestTheme { ImportScreen(vm, emptyList(), {}, {}, {}, onSaved = { saved = it.saved }) } }
        compose.onNode(hasText("These rows don't add up to the statement's totals. Check for missing or misread rows.", substring = true))
            .assertIsDisplayed()
        compose.onNode(hasText("Difference: RM", substring = true) and hasText("45.00", substring = true)).assertIsDisplayed()
        compose.onNodeWithTag("preview_save").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { saved > 0 }
        assertEquals(TableFixtures.savingsExpected.size, saved)
        assertEquals(TableFixtures.savingsExpected.size, runBlocking { t.db.transactions().count() })
    }

    @Test fun csvFilesShowNoTotalsLine() {
        val preview = csv(clear).firstScreen() as ImportUiState.Preview
        assertNull(preview.totals)
    }

    @Test fun aFirstRowHoldingAnAmountIsNotStoredAsAHeading() {
        // The first row is data, so its "names" are statement content and must not be stored (Requirement 63.4).
        val vm = csv("Opening balance,1000.00,\n03/11/2026,GRAB FOOD,-12.50\n04/11/2026,SALARY NOV,3000.00\n")
        assertTrue(vm.firstScreen() is ImportUiState.Mapping)
        vm.updateSelection { it.copy(date = 0, description = 1, layout = AmountLayout.SIGNED, amount = 2) }
        vm.applyMapping()
        vm.await { it is ImportUiState.Preview }
        vm.saveAndWait()
        assertTrue(stored().isEmpty())
    }
}
