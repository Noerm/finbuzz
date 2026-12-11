package com.normans.financetracker.statement.pdf

import android.content.Context
import com.normans.financetracker.core.log.AppLog
import com.normans.financetracker.statement.StatementError
import com.normans.financetracker.statement.StatementFile
import com.normans.financetracker.ui.statement.PdfOpenResult
import com.normans.financetracker.ui.statement.PdfStatementOpener
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.Normalizer
import kotlin.coroutines.coroutineContext

sealed interface PdfExtraction {
    /** Each page's plain text, and the same pages as positioned words (task 6.1). */
    data class Pages(val pages: List<String>, val words: List<List<PdfWord>> = emptyList()) : PdfExtraction {
        val document: PdfDocumentText get() = PdfDocumentText(pages, words)
    }
    data object PasswordNeeded : PdfExtraction
    data object NoTextLayer : PdfExtraction
    data object CannotOpen : PdfExtraction
}

/**
 * Writes the same text as [PDFTextStripper] and also records where each word sits (design.md,
 * "Word positions"). PDFBox calls [writeString] once per run between the gaps it detects; a run
 * can hold spaces that the PDF itself drew, so each run is split at its spaces here.
 */
private class PositionStripper : PDFTextStripper() {
    val words = mutableListOf<PdfWord>()

    init {
        sortByPosition = true
    }

    override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
        if (!textPositions.isNullOrEmpty()) {
            var start = -1
            for (i in textPositions.indices) {
                val blank = textPositions[i].unicode.isNullOrBlank()
                if (!blank && start < 0) start = i
                if (start >= 0 && (blank || i == textPositions.lastIndex)) {
                    add(textPositions.subList(start, if (blank) i else i + 1))
                    start = -1
                }
            }
        }
        super.writeString(text, textPositions)
    }

    private fun add(positions: List<TextPosition>) {
        val first = positions.first()
        val last = positions.last()
        // NFKC turns ligatures such as "ﬁ" back into letters, as PDFTextStripper does for its text.
        val text = Normalizer.normalize(positions.joinToString("") { it.unicode }, Normalizer.Form.NFKC)
        words += PdfWord(
            text = text,
            x0 = first.xDirAdj,
            x1 = last.xDirAdj + last.widthDirAdj,
            y = first.yDirAdj,
            height = positions.maxOf { it.heightDir },
            page = currentPageNo,
        )
    }
}

/** Text extraction on the device with PDFBox. The document stays in memory; nothing is written. */
object PdfTextExtractor {
    /** Fewer non-whitespace characters than this across all pages means a scan or photo. */
    const val MIN_TEXT_CHARS = 20

    @Volatile private var initialised = false

    fun init(context: Context) {
        if (!initialised) {
            synchronized(this) {
                if (!initialised) {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    initialised = true
                }
            }
        }
    }

    /** A null [password] tries none; an owner-password-only PDF opens without one. */
    suspend fun extract(context: Context, bytes: ByteArray, password: String?): PdfExtraction {
        init(context)
        val document = try {
            PDDocument.load(bytes, password.orEmpty())
        } catch (e: InvalidPasswordException) {
            return PdfExtraction.PasswordNeeded
        } catch (e: IOException) {
            AppLog.warn("pdf_open_failed", e)
            return PdfExtraction.CannotOpen
        }
        return document.use { doc ->
            try {
                val stripper = PositionStripper()
                val words = mutableListOf<List<PdfWord>>()
                val pages = (1..doc.numberOfPages).map { page ->
                    coroutineContext.ensureActive() // Cancel on "Reading…" stops between pages.
                    stripper.startPage = page
                    stripper.endPage = page
                    stripper.words.clear()
                    stripper.getText(doc).also { words += stripper.words.toList() }
                }
                val textChars = pages.sumOf { p -> p.count { !it.isWhitespace() } }
                if (textChars < MIN_TEXT_CHARS) PdfExtraction.NoTextLayer else PdfExtraction.Pages(pages, words)
            } catch (e: IOException) {
                AppLog.warn("pdf_text_failed", e)
                PdfExtraction.CannotOpen
            }
        }
    }
}

/** Opens PDF statements for the import flow, which then picks the reader (Requirement 65). */
class AndroidPdfOpener(private val context: Context) : PdfStatementOpener {
    override suspend fun open(file: StatementFile, password: String?): PdfOpenResult = withContext(Dispatchers.Default) {
        when (val x = PdfTextExtractor.extract(context, file.bytes, password)) {
            is PdfExtraction.Pages -> PdfOpenResult.Opened(x.document)
            PdfExtraction.PasswordNeeded -> PdfOpenResult.PasswordNeeded
            PdfExtraction.NoTextLayer -> PdfOpenResult.Failed(StatementError.NoTextLayer)
            PdfExtraction.CannotOpen -> PdfOpenResult.Failed(StatementError.CannotOpen)
        }
    }
}
