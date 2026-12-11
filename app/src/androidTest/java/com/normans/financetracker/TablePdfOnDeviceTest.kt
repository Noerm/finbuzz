package com.normans.financetracker

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.core.time.SystemTimeSource
import com.normans.financetracker.data.ImportRepository
import com.normans.financetracker.data.LayoutRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.data.db.SeedDefaults
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.domain.WeekStart
import com.normans.financetracker.statement.AmountLayout
import com.normans.financetracker.statement.ColumnImport
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.ImportPlanner
import com.normans.financetracker.statement.StatementFile
import com.normans.financetracker.statement.TotalsCheck
import com.normans.financetracker.statement.pdf.AndroidPdfOpener
import com.normans.financetracker.statement.pdf.PdfExtraction
import com.normans.financetracker.statement.pdf.PdfParseContext
import com.normans.financetracker.statement.pdf.PdfReaders
import com.normans.financetracker.statement.pdf.PdfReading
import com.normans.financetracker.statement.pdf.PdfTextExtractor
import com.normans.financetracker.ui.statement.ImportEvent
import com.normans.financetracker.ui.statement.ImportUiState
import com.normans.financetracker.ui.statement.ImportViewModel
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.Locale

/**
 * Slice 6 on a real Android runtime: a made-up bank's PDF statement, drawn with its columns at
 * known positions, goes through the table reader, Match columns, a stored layout, and the totals
 * check (invented data only; an in-memory database, so the app's own data is untouched).
 */
@RunWith(AndroidJUnit4::class)
class TablePdfOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = AppDatabase.build(context, SeedDefaults("MYR", false, WeekStart.MONDAY), name = null)

    @After fun close() = db.close()

    /** One cell: text anchored at [x], from its left edge or (when [right]) its right edge. */
    private data class Cell(val x: Float, val text: String, val right: Boolean = false)

    private fun pdf(pages: List<List<List<Cell>>>): ByteArray {
        PdfTextExtractor.init(context)
        val font = PDType1Font.HELVETICA
        PDDocument().use { doc ->
            for (lines in pages) {
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    lines.forEachIndexed { i, cells ->
                        for (c in cells) {
                            val width = font.getStringWidth(c.text) / 1000f * 8f
                            cs.beginText()
                            cs.setFont(font, 8f)
                            cs.newLineAtOffset(if (c.right) c.x - width else c.x, page.mediaBox.height - 60f - i * 11f)
                            cs.showText(c.text)
                            cs.endText()
                        }
                    }
                }
            }
            return ByteArrayOutputStream().also { doc.save(it) }.toByteArray()
        }
    }

    private fun row(date: String?, description: String, debit: String?, credit: String?, balance: String?) = listOfNotNull(
        date?.let { Cell(40f, it) },
        Cell(100f, description),
        debit?.let { Cell(380f, it, right = true) },
        credit?.let { Cell(460f, it, right = true) },
        balance?.let { Cell(550f, it, right = true) },
    )

    private val heading = row("Tarikh", "Butiran", "Debit", "Kredit", "Baki")

    private val statement = listOf(
        listOf(
            listOf(Cell(40f, "CONTOH BANK BERHAD")),
            listOf(Cell(40f, "Tarikh Penyata: 30/11/2026")),
            heading,
            row(null, "BAKI AWAL", null, null, "1,000.00"),
            row("02/11/2026", "KEDAI CONTOH", "12.50", null, "987.50"),
            row(null, "KUALA LUMPUR", null, null, null),
            row("03/11/2026", "GAJI CONTOH", null, "3,000.00", "3,987.50"),
        ),
        listOf(
            listOf(Cell(40f, "CONTOH BANK BERHAD")),
            heading,
            row("05/11/2026", "BIL ELEKTRIK CONTOH", "120.00", null, "3,867.50"),
            row(null, "BAKI AKHIR", null, null, "3,867.50"),
            listOf(Cell(100f, "Jumlah Debit"), Cell(380f, "132.50", right = true)),
            listOf(Cell(100f, "Jumlah Kredit"), Cell(460f, "3,000.00", right = true)),
        ),
    )

    private suspend fun <T> real(block: suspend () -> T): T = withContext(Dispatchers.Default) { withTimeout(20_000) { block() } }

    private fun vm(bytes: ByteArray, name: String) = runBlocking {
        withContext(Dispatchers.Main) {
            ImportViewModel(
                readFile = { Result.success(StatementFile(name, "application/pdf", bytes)) },
                imports = ImportRepository(db, SystemTimeSource),
                settings = SettingsRepository(db),
                time = SystemTimeSource,
                locale = Locale.UK,
                pdf = AndroidPdfOpener(context),
                layouts = LayoutRepository(db, SystemTimeSource),
            )
        }
    }

    private fun ImportViewModel.await(predicate: (ImportUiState) -> Boolean) = runBlocking { real { state.first(predicate) } }

    @Test fun anotherBanksStatementImportsWithItsTotalsChecked() {
        val vm = vm(pdf(statement), "contoh_nov.pdf")
        val preview = vm.await { it is ImportUiState.Preview || it is ImportUiState.Failed || it is ImportUiState.Mapping } as ImportUiState.Preview
        assertEquals(listOf("KEDAI CONTOH · KUALA LUMPUR", "GAJI CONTOH", "BIL ELEKTRIK CONTOH"), preview.plan.rows.map { it.title })
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME, TxType.EXPENSE), preview.plan.rows.map { it.type })
        assertEquals(listOf(1_250L, 300_000L, 12_000L), preview.plan.rows.map { it.amountMinor })
        assertEquals(TotalsCheck.Matches, preview.totals)
        assertTrue(preview.columns)
        runBlocking { withContext(Dispatchers.Main) { vm.save() } }
        val saved = runBlocking { real { vm.events.first() } } as ImportEvent.Saved
        assertEquals(3, saved.result.saved)
    }

    @Test fun matchColumnsIsRememberedForTheNextStatement() {
        // "Ringkasan" is not a known name, so the description column has to be chosen.
        val unknown = statement.map { page -> page.map { line -> line.map { if (it.text == "Butiran") it.copy(text = "Ringkasan") else it } } }
        val bytes = pdf(unknown)
        val first = vm(bytes, "contoh_nov.pdf")
        val mapping = first.await { it is ImportUiState.Mapping || it is ImportUiState.Preview } as ImportUiState.Mapping
        runBlocking {
            withContext(Dispatchers.Main) {
                first.updateSelection { it.copy(description = 1, layout = AmountLayout.SPLIT, debit = 2, credit = 3) }
                first.applyMapping()
            }
        }
        assertEquals(listOf("Tarikh", "Ringkasan", "Debit", "Kredit", "Baki"), mapping.header)
        first.await { it is ImportUiState.Preview }
        runBlocking { withContext(Dispatchers.Main) { first.save() } }
        runBlocking { real { first.events.first() } }
        assertEquals("pdf", runBlocking { db.layouts().all() }.single().kind)

        val second = vm(bytes, "contoh_dec.pdf")
        assertTrue(second.await { it is ImportUiState.Mapping || it is ImportUiState.Preview } is ImportUiState.Preview)
    }

    @Test fun fiveHundredRowPdfReachesThePreviewWithinFiveSeconds() = runBlocking {
        val lines = mutableListOf<List<Cell>>()
        val pages = mutableListOf<List<List<Cell>>>()
        var balance = 10_000_000L
        for (i in 0 until 500) {
            if (lines.isEmpty()) {
                lines += listOf(Cell(40f, "CONTOH BANK BERHAD  Statement Date: 31/12/2026"))
                lines += row("Date", "Description", "Debit", "Credit", "Balance")
            }
            val amount = 100L + (i * 37L) % 9_000L
            val income = i % 5 == 0
            balance += if (income) amount else -amount
            fun money(v: Long) = String.format(Locale.US, "%,d.%02d", v / 100, v % 100)
            lines += row(
                String.format(Locale.US, "%02d/12/2026", 1 + i % 28),
                "PAYEE CONTOH ${i % 40}",
                if (income) null else money(amount),
                if (income) money(amount) else null,
                money(balance),
            )
            if (lines.size >= 64) {
                pages += lines.toList()
                lines.clear()
            }
        }
        if (lines.isNotEmpty()) pages += lines.toList()
        val bytes = pdf(pages)

        val began = System.nanoTime()
        val doc = (PdfTextExtractor.extract(context, bytes, null) as PdfExtraction.Pages).document
        val extracted = System.nanoTime()
        val myr = CurrencyCatalog.get("MYR")
        val table = PdfReaders.read(doc, PdfParseContext("big.pdf", myr, LocalDate.of(2026, 12, 31), DateOrder.DMY)) as PdfReading.Table
        val mapping = ColumnImport.automatic(table.source, ColumnImport.detect(table.source, DateOrder.DMY))!!
        val parsed = ColumnImport.parse(table.source, mapping, "big.pdf", myr, '.', LocalDate.of(2026, 12, 31))
        val plan = ImportPlanner.plan(parsed, emptyList())
        val ms = (System.nanoTime() - began) / 1_000_000
        Log.i("ImportTiming", "500-row PDF (${pages.size} pages) in $ms ms; extraction ${(extracted - began) / 1_000_000} ms")
        assertEquals(500, plan.rows.size)
        assertEquals(0, parsed.unreadable)
        assertTrue("took $ms ms", ms < 5_000)
    }
}
