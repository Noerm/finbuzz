package com.normans.financetracker.statement

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.normans.financetracker.core.log.AppLog
import java.io.IOException

/** A picked statement, held in memory only (PRD §8.5: the file is not kept after the import). */
class StatementFile(val name: String, val mimeType: String?, val bytes: ByteArray)

sealed interface FileKind {
    data object Csv : FileKind
    data object Pdf : FileKind
    data object Unsupported : FileKind
}

object FileKinds {
    const val MAX_CSV_BYTES = 10 * 1024 * 1024
    const val MAX_PDF_BYTES = 20 * 1024 * 1024

    /** Picker types from UI.md §5.1. */
    val PICKER_MIME_TYPES = arrayOf("text/csv", "text/comma-separated-values", "application/pdf")

    /** Decides the real type from the content first, then the MIME type and name (design.md). */
    fun detect(file: StatementFile): FileKind {
        val head = file.bytes.copyOfRange(0, minOf(file.bytes.size, 4096))
        val headText = String(head, Charsets.ISO_8859_1)
        return when {
            headText.startsWith("%PDF-") -> FileKind.Pdf
            headText.contains("OFXHEADER") || headText.contains("<OFX>", ignoreCase = true) -> FileKind.Unsupported
            head.any { it == 0.toByte() } -> FileKind.Unsupported
            file.mimeType == "application/pdf" -> FileKind.Unsupported
            file.bytes.size > MAX_CSV_BYTES -> FileKind.Unsupported
            else -> FileKind.Csv
        }
    }
}

class StatementReader(private val resolver: ContentResolver) {
    /** Reads the whole file into memory, or fails with [StatementError.CannotOpen]. */
    fun read(uri: Uri): Result<StatementFile> = try {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "statement"
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { i -> c.getString(i)?.let { name = it } }
                c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { size = c.getLong(it) }
            }
        }
        if (size > FileKinds.MAX_PDF_BYTES) throw IOException("too large")
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > FileKinds.MAX_PDF_BYTES) throw IOException("too large")
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        } ?: throw IOException("no stream")
        Result.success(StatementFile(name, resolver.getType(uri), bytes))
    } catch (e: IOException) {
        AppLog.warn("statement_read_failed", e)
        Result.failure(e)
    } catch (e: SecurityException) {
        AppLog.warn("statement_read_denied", e)
        Result.failure(e)
    } catch (e: IllegalArgumentException) {
        AppLog.warn("statement_read_bad_uri", e)
        Result.failure(e)
    }
}
