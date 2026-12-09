package com.normans.financetracker.statement.pdf

import android.content.Context
import com.normans.financetracker.core.log.AppLog
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.statement.DateOrder
import com.normans.financetracker.statement.StatementError
import com.normans.financetracker.statement.StatementFile
import com.normans.financetracker.ui.statement.PdfOpenResult
import com.normans.financetracker.ui.statement.PdfStatementOpener
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.coroutineContext

sealed interface PdfExtraction {
    data class Pages(val pages: List<String>) : PdfExtraction
    data object PasswordNeeded : PdfExtraction
    data object NoTextLayer : PdfExtraction
    data object CannotOpen : PdfExtraction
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
                val stripper = PDFTextStripper().apply { sortByPosition = true }
                val pages = (1..doc.numberOfPages).map { page ->
                    coroutineContext.ensureActive() // Cancel on "Reading…" stops between pages.
                    stripper.startPage = page
                    stripper.endPage = page
                    stripper.getText(doc)
                }
                val textChars = pages.sumOf { p -> p.count { !it.isWhitespace() } }
                if (textChars < MIN_TEXT_CHARS) PdfExtraction.NoTextLayer else PdfExtraction.Pages(pages)
            } catch (e: IOException) {
                AppLog.warn("pdf_text_failed", e)
                PdfExtraction.CannotOpen
            }
        }
    }
}

/** Plugs PDF statements into the import flow (slice 5). */
class AndroidPdfOpener(
    private val context: Context,
    private val settings: SettingsRepository,
    private val time: TimeSource,
    private val locale: () -> Locale = Locale::getDefault,
) : PdfStatementOpener {
    override suspend fun open(file: StatementFile, password: String?): PdfOpenResult = withContext(Dispatchers.Default) {
        when (val x = PdfTextExtractor.extract(context, file.bytes, password)) {
            is PdfExtraction.Pages -> {
                val ctx = PdfParseContext(
                    fileName = file.name,
                    currency = settings.settings().first().currency,
                    today = time.today(),
                    dateOrder = DateOrder.forLocale(locale()),
                )
                PdfOpenResult.Parsed(PdfStatementParser.parse(x.pages, ctx))
            }
            PdfExtraction.PasswordNeeded -> PdfOpenResult.PasswordNeeded
            PdfExtraction.NoTextLayer -> PdfOpenResult.Failed(StatementError.NoTextLayer)
            PdfExtraction.CannotOpen -> PdfOpenResult.Failed(StatementError.CannotOpen)
        }
    }
}
