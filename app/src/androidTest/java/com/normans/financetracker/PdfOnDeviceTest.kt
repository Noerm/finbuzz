package com.normans.financetracker

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.core.time.SystemTimeSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.StatementFile
import com.normans.financetracker.statement.pdf.AndroidPdfOpener
import com.normans.financetracker.statement.pdf.PdfParseContext
import com.normans.financetracker.statement.pdf.PdfStatementParser
import com.normans.financetracker.statement.pdf.PdfTextExtractor
import com.normans.financetracker.ui.statement.PdfOpenResult
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/** PDF text extraction and the password path on a real Android runtime (invented data only). */
@RunWith(AndroidJUnit4::class)
class PdfOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val page1 = """
        ENTRY DATE TRANSACTION DESCRIPTION TRANSACTION AMOUNT STATEMENT BALANCE
        BEGINNING BALANCE 1,000.00
        02/03/26 SALE DEBIT 18.40- 981.60
         KEDAI MAKAN SERI *
         IPOH, MY
         SALE DEBIT
        05/03/26 IBK FUND TFR TO A/C 250.00+ 1,231.60
         SITI BINTI OMAR *
         Payback
         MBB CT
        Malayan Banking Berhad (3813-K)
    """.trimIndent()
    private val page2 = """
        ENTRY DATE TRANSACTION DESCRIPTION TRANSACTION AMOUNT STATEMENT BALANCE
        07/03/26 SALE DEBIT 7.20- 1,224.40
         KUANTAN, MY
         SALE DEBIT
        ENDING BALANCE : 1,224.40
        TOTAL CREDIT : 250.00
        TOTAL DEBIT : 25.60
        Malayan Banking Berhad (3813-K)
    """.trimIndent()

    private fun pdf(password: String?): ByteArray {
        PdfTextExtractor.init(context)
        PDDocument().use { doc ->
            for (text in listOf(page1, page2)) {
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    var y = 800f
                    for (line in text.lines()) {
                        cs.beginText()
                        cs.setFont(PDType1Font.HELVETICA, 9f)
                        cs.newLineAtOffset(if (line.startsWith(" ")) 60f else 40f, y)
                        cs.showText(line.trim())
                        cs.endText()
                        y -= 12f
                    }
                }
            }
            if (password != null) {
                doc.protect(StandardProtectionPolicy("owner", password, AccessPermission()).apply { encryptionKeyLength = 128 })
            }
            return ByteArrayOutputStream().also { doc.save(it) }.toByteArray()
        }
    }

    @Test fun protectedStatementOpensWithTheRightPasswordOnly() = runBlocking {
        val opener = AndroidPdfOpener(context)
        val file = StatementFile("statement_mar.pdf", "application/pdf", pdf("pw-1234"))

        assertEquals(PdfOpenResult.PasswordNeeded, opener.open(file, null))
        assertEquals(PdfOpenResult.PasswordNeeded, opener.open(file, "wrong"))
        val opened = opener.open(file, "pw-1234") as PdfOpenResult.Opened
        val ctx = PdfParseContext("statement_mar.pdf", CurrencyCatalog.get("MYR"), SystemTimeSource.today(), DateOrder.DMY)
        val parsed = PdfStatementParser.parse(opened.document.pages, ctx)
        val rows = parsed.rows
        assertEquals(listOf("KEDAI MAKAN SERI", "SITI BINTI OMAR · Payback", "SALE DEBIT · KUANTAN"), rows.map { it.description })
        assertEquals(listOf(TxType.EXPENSE, TxType.INCOME, TxType.EXPENSE), rows.map { it.type })
        assertEquals(listOf(1_840L, 25_000L, 720L), rows.map { it.amountMinor })
        assertTrue(parsed.unreadable == 0)
        assertTrue("positioned words are extracted on the device", opened.document.words.flatten().isNotEmpty())
    }
}
