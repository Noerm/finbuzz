package com.normans.financetracker.statement.csv

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

object TextDecoding {
    /** Honours a UTF-8 or UTF-16 BOM; otherwise strict UTF-8, falling back to Windows-1252. */
    fun decode(bytes: ByteArray): String {
        fun startsWith(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
        return when {
            startsWith(0xEF, 0xBB, 0xBF) -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            startsWith(0xFF, 0xFE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            startsWith(0xFE, 0xFF) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString()
            } catch (e: CharacterCodingException) {
                String(bytes, Charset.forName("windows-1252"))
            }
        }
    }
}

/** A small RFC 4180 reader: quoted fields, doubled quotes, and newlines inside quotes. */
object CsvReader {
    private val candidates = listOf(',', ';', '\t', '|')

    fun parse(text: String, delimiter: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        fun endField() {
            row += field.toString()
            field.setLength(0)
        }
        fun endRow() {
            endField()
            rows += row.toList()
            row.clear()
        }
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> if (field.isBlank()) { field.setLength(0); inQuotes = true } else field.append(c)
                    delimiter -> endField()
                    '\r' -> {
                        endRow()
                        if (i + 1 < text.length && text[i + 1] == '\n') i++
                    }
                    '\n' -> endRow()
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    /** The delimiter giving the most consistent multi-column rows over the first 20 lines. */
    fun detectDelimiter(text: String): Char {
        val sample = text.lineSequence().filter { it.isNotBlank() }.take(20).joinToString("\n")
        var best = ','
        var bestScore = -1
        for (d in candidates) {
            val counts = parse(sample, d).map { it.size }.filter { it > 1 }
            val modal = counts.groupingBy { it }.eachCount().maxByOrNull { it.value }
            val score = modal?.value ?: 0
            if (score > bestScore) {
                best = d
                bestScore = score
            }
        }
        return best
    }

    fun isBlankRow(row: List<String>) = row.all { it.isBlank() }
}
