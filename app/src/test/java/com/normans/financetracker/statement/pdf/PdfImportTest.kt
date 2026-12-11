package com.normans.financetracker.statement.pdf

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.MainDispatcherRule
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.data.ImportRepository
import com.normans.financetracker.data.LayoutRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.ColumnImport
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.StatementError
import com.normans.financetracker.statement.StatementFile
import com.normans.financetracker.statement.StatementKind
import com.normans.financetracker.statement.StatementKinds
import com.normans.financetracker.statement.StatementTotals
import com.normans.financetracker.statement.TotalsCheck
import com.normans.financetracker.ui.TestTheme
import com.normans.financetracker.ui.statement.ImportEvent
import com.normans.financetracker.ui.statement.ImportResultSheet
import com.normans.financetracker.ui.statement.ImportScreen
import com.normans.financetracker.ui.statement.ImportUiState
import com.normans.financetracker.ui.statement.ImportViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.time.LocalDate
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class PdfImportTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val main = MainDispatcherRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val t = TestDb()
    private val settings = SettingsRepository(t.db)
    private val opener = AndroidPdfOpener(context)

    @After fun close() = t.close()

    private suspend fun <T> real(block: suspend () -> T): T =
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(20_000) { block() } }

    private fun vm(bytes: ByteArray, name: String = "statement_mar.pdf") = ImportViewModel(
        readFile = { Result.success(StatementFile(name, "application/pdf", bytes)) },
        imports = ImportRepository(t.db, t.time),
        settings = settings,
        time = t.time,
        locale = Locale.UK,
        pdf = opener,
        layouts = LayoutRepository(t.db, t.time),
    )

    private fun ImportViewModel.await(predicate: (ImportUiState) -> Boolean) = runBlocking { real { state.first(predicate) } }

    @Test fun textPdfYieldsItsLinesAndEveryRow() = runBlocking {
        val bytes = PdfFixtures.textPdf(context, MaybankFixture.pageTexts())
        val x = PdfTextExtractor.extract(context, bytes, null) as PdfExtraction.Pages
        assertEquals(MaybankFixture.pages.size, x.pages.size)
        val ctx = PdfParseContext("s.pdf", CurrencyCatalog.get("MYR"), LocalDate.of(2026, 12, 9), DateOrder.DMY)
        val s = PdfStatementParser.parse(x.pages, ctx)
        assertEquals(MaybankFixture.rows.map { it.expectedTitle }, s.rows.map { it.description })
    }

    /** The Maybank readers' self-check is the Preview's totals check (Requirement 64). */
    @Test fun maybankStatementsAddUpToTheirPrintedTotals() = runBlocking {
        val ctx = PdfParseContext("s.pdf", CurrencyCatalog.get("MYR"), LocalDate.of(2026, 12, 11), DateOrder.DMY)
        for ((texts, card) in listOf(MaybankFixture.pageTexts() to false, MaybankCardFixture.pageTexts() to true)) {
            val doc = (PdfTextExtractor.extract(context, PdfFixtures.textPdf(context, texts), null) as PdfExtraction.Pages).document
            val s = (PdfReaders.read(doc, ctx) as PdfReading.Rows).statement
            val printed = StatementTotals.find(doc, 2, card)
            assertEquals(s.rows.filter { it.type == TxType.EXPENSE }.sumOf { it.amountMinor }, printed.debit)
            assertEquals(s.rows.filter { it.type == TxType.INCOME }.sumOf { it.amountMinor }, printed.credit)
            assertEquals(TotalsCheck.Matches, StatementTotals.check(printed, s.rows))
        }
        val savings = StatementTotals.find(
            (PdfTextExtractor.extract(context, PdfFixtures.textPdf(context, MaybankFixture.pageTexts()), null) as PdfExtraction.Pages).document,
            2,
            card = false,
        )
        assertEquals(500_000L, savings.opening)
        assertEquals(MaybankFixture.ending.movePointRight(2).toLong(), savings.closing)
    }

    @Test fun scannedPdfHasNoTextLayerAndCreatesNothing() {
        val vm = vm(PdfFixtures.imageOnlyPdf(context), "scan.pdf")
        assertEquals(ImportUiState.Failed(StatementError.NoTextLayer), vm.await { it is ImportUiState.Failed })
        assertEquals(0, runBlocking { t.db.transactions().count() })
        compose.setContent { TestTheme { ImportScreen(vm, emptyList(), {}, {}, {}, {}) } }
        compose.onNodeWithText(
            "This file has no readable text. It looks like a scan or photo. Export a CSV from your bank, or enter transactions by hand.",
        ).assertIsDisplayed()
        compose.onNodeWithText("Choose another file").assertIsDisplayed()
        compose.onNodeWithText("Enter by hand").assertIsDisplayed()
    }

    @Test fun brokenPdfCannotBeOpened() {
        val vm = vm("%PDF-1.7\nthis is not really a pdf".toByteArray())
        assertEquals(ImportUiState.Failed(StatementError.CannotOpen), vm.await { it is ImportUiState.Failed })
    }

    @Test fun protectedPdfAsksForThePasswordRetriesAndThenImports() {
        ShadowLog.clear()
        val bytes = PdfFixtures.textPdf(context, MaybankFixture.pageTexts(), PdfFixtures.USER_PASSWORD)
        val vm = vm(bytes)
        val first = vm.await { it is ImportUiState.NeedsPassword } as ImportUiState.NeedsPassword
        assertFalse(first.wrong)

        vm.submitPassword("not-it")
        val wrong = vm.await { it is ImportUiState.NeedsPassword && it.wrong } as ImportUiState.NeedsPassword
        assertTrue(wrong.wrong)

        vm.submitPassword(PdfFixtures.USER_PASSWORD)
        val preview = vm.await { it is ImportUiState.Preview } as ImportUiState.Preview
        assertEquals(MaybankFixture.rows.size, preview.plan.rows.size)
        assertEquals(StatementKind.PDF, preview.plan.kind)

        vm.save()
        val saved = runBlocking { real { vm.events.first() } } as ImportEvent.Saved
        assertEquals(MaybankFixture.rows.size, saved.result.saved)
        assertEquals(MaybankFixture.rows.size, runBlocking { t.db.transactions().count() })
        assertTrue("password must not be logged", ShadowLog.getLogs().none { it.msg?.contains(PdfFixtures.USER_PASSWORD) == true })
    }

    @Test fun maybankCardStatementPdfImportsEveryChargeAndCredit() {
        val vm = vm(PdfFixtures.textPdf(context, MaybankCardFixture.pageTexts()), "card_nov.pdf")
        val preview = vm.await { it is ImportUiState.Preview } as ImportUiState.Preview
        assertEquals(MaybankCardFixture.rows.map { it.expectedTitle }, preview.plan.rows.map { it.title })
        assertEquals(1, preview.plan.unreadable) // the profit rate notice
        assertTrue(preview.plan.rows.all { it.checked })
    }

    @Test fun reimportingTheSamePdfAddsZeroRows() {
        val bytes = PdfFixtures.textPdf(context, MaybankFixture.pageTexts())
        val first = vm(bytes)
        first.await { it is ImportUiState.Preview }
        first.save()
        runBlocking { real { first.events.first() } }
        val second = vm(bytes)
        val preview = second.await { it is ImportUiState.Preview } as ImportUiState.Preview
        assertTrue(preview.plan.allDuplicates)
        assertEquals(0, preview.plan.selectedCount)
    }

    @Test fun passwordScreenShowsTheWrongPasswordMessage() {
        val vm = vm(PdfFixtures.textPdf(context, MaybankFixture.pageTexts(), PdfFixtures.USER_PASSWORD))
        vm.await { it is ImportUiState.NeedsPassword }
        vm.submitPassword("nope")
        vm.await { it is ImportUiState.NeedsPassword && it.wrong }
        compose.setContent { TestTheme { ImportScreen(vm, emptyList(), {}, {}, {}, {}) } }
        compose.onNodeWithText("statement_mar.pdf is protected with a password.").assertIsDisplayed()
        compose.onNodeWithText("That password didn't open the file.").assertIsDisplayed()
        compose.onNodeWithText("The password is used only to open this file. It isn't saved.").assertIsDisplayed()
    }

    @Test fun typedPasswordDoesNotSurviveSavedStateRestoration() {
        val vm = vm(PdfFixtures.textPdf(context, MaybankFixture.pageTexts(), PdfFixtures.USER_PASSWORD))
        vm.await { it is ImportUiState.NeedsPassword }
        val restoration = StateRestorationTester(compose)
        restoration.setContent { TestTheme { ImportScreen(vm, emptyList(), {}, {}, {}, {}) } }
        compose.onNodeWithTag("pdf_password").performTextInput("secret-typed")
        compose.onNodeWithTag("pdf_open").assertIsEnabled()
        restoration.emulateSavedInstanceStateRestore()
        // After a saved-state round trip the field is empty again, so Open is disabled.
        compose.onNodeWithTag("pdf_open").assertIsNotEnabled()
        assertTrue(compose.onAllNodes(hasText("secret-typed", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test fun resultSheetShowsUnreadableLinesForPdfs() {
        val result = com.normans.financetracker.data.ImportResult(
            StatementKind.PDF, 10, 0, 2, sortedMapOf(java.time.YearMonth.of(2026, 3) to 10),
        )
        compose.setContent { TestTheme { ImportResultSheet(result, onMonth = {}, onDone = {}) } }
        compose.onNodeWithText("10 saved · 0 skipped as duplicates · 2 lines unreadable").assertIsDisplayed()
    }

    /**
     * Optional check against your real statement, read from outside the repository (design.md):
     * set FT_SAMPLE_PDF (and FT_SAMPLE_PDF_PASSWORD if it is protected). Skipped otherwise; nothing
     * from the file is written anywhere.
     */
    @Test fun realStatementTotalsSelfCheck() = runBlocking {
        val path = System.getenv("FT_SAMPLE_PDF")
        assumeTrue("FT_SAMPLE_PDF not set", !path.isNullOrBlank())
        val bytes = File(path!!).readBytes()
        val x = PdfTextExtractor.extract(context, bytes, System.getenv("FT_SAMPLE_PDF_PASSWORD"))
        assertTrue("could not open the sample: $x", x is PdfExtraction.Pages)
        val doc = (x as PdfExtraction.Pages).document
        val ctx = PdfParseContext("sample.pdf", CurrencyCatalog.get("MYR"), LocalDate.now(), DateOrder.DMY)
        // The same readers, in the same order, as the import (Requirement 65); any bank's statement.
        val s = when (val r = PdfReaders.read(doc, ctx)) {
            is PdfReading.Rows -> r.statement
            is PdfReading.Table -> {
                println("table reader: ${r.read.table.header} with ${r.read.table.rows.size} rows")
                val mapping = ColumnImport.automatic(r.source, ColumnImport.detect(r.source, DateOrder.DMY))
                    ?: throw AssertionError("Match columns would ask for ${r.read.table.header}")
                ColumnImport.parse(r.source, mapping, "sample.pdf", CurrencyCatalog.get("MYR"), '.', LocalDate.now())
            }
        }
        val card = StatementKinds.isCardStatement(doc.text)
        val printed = StatementTotals.find(doc, 2, card)
        println("real statement: ${s.rows.size} rows, ${s.unreadable} unreadable, printed totals $printed")
        assertTrue("no rows read", s.rows.isNotEmpty())
        assertEquals(TotalsCheck.Matches, StatementTotals.check(printed, s.rows))
    }
}
