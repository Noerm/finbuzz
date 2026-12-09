package com.normans.financetracker.statement.pdf

import android.content.Context
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.ByteArrayOutputStream

/** Builds PDF files for tests from invented text. */
object PdfFixtures {
    const val USER_PASSWORD = "test-user-pw"

    private fun latin1(s: String) = s.filter { it.code in 0x20..0xFF }

    fun textPdf(context: Context, pages: List<String>, password: String? = null): ByteArray {
        PdfTextExtractor.init(context)
        PDDocument().use { doc ->
            for (text in pages) {
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    var y = PDRectangle.A4.height - 40f
                    for (line in text.lines()) {
                        val clean = latin1(line)
                        if (clean.isBlank()) {
                            y -= 12f
                            continue
                        }
                        cs.beginText()
                        cs.setFont(PDType1Font.HELVETICA, 9f)
                        cs.newLineAtOffset(if (line.startsWith(" ")) 60f else 40f, y)
                        cs.showText(clean.trim())
                        cs.endText()
                        y -= 12f
                    }
                }
            }
            if (password != null) {
                val policy = StandardProtectionPolicy("owner-$password", password, AccessPermission())
                policy.encryptionKeyLength = 128
                doc.protect(policy)
            }
            val out = ByteArrayOutputStream()
            doc.save(out)
            return out.toByteArray()
        }
    }

    /** A page with only a drawn shape: what a scan looks like to a text extractor. */
    fun imageOnlyPdf(context: Context): ByteArray {
        PdfTextExtractor.init(context)
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            PDPageContentStream(doc, page).use { cs ->
                cs.addRect(50f, 50f, 400f, 600f)
                cs.fill()
            }
            val out = ByteArrayOutputStream()
            doc.save(out)
            return out.toByteArray()
        }
    }
}
