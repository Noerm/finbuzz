package com.normans.financetracker.statement

import com.normans.financetracker.data.db.StoredEntryRow
import com.normans.financetracker.domain.TxType
import java.security.MessageDigest
import java.time.LocalDate
import java.util.Locale

/** PRD §10 normalization: trim, collapse whitespace (including U+00A0), case-fold. */
object TitleNormalizer {
    fun normalize(s: String): String {
        val out = StringBuilder(s.length)
        var pendingSpace = false
        for (ch in s.trim()) {
            if (ch.isWhitespace()) {
                pendingSpace = true
            } else {
                if (pendingSpace && out.isNotEmpty()) out.append(' ')
                pendingSpace = false
                out.append(ch)
            }
        }
        // upper-then-lower is a JVM-portable case fold (ß and SS match).
        return out.toString().uppercase(Locale.ROOT).lowercase(Locale.ROOT)
    }

    private fun String.length8() = codePointCount(0, length) >= 8

    /** Same normalized title, or one contains the other when both are at least 8 characters. */
    fun titlesMatch(a: String, b: String): Boolean {
        val x = normalize(a)
        val y = normalize(b)
        return x == y || (x.length8() && y.length8() && (x.contains(y) || y.contains(x)))
    }
}

/** Identity of a statement row across imports (PRD §8.5): survives title edits in the Preview. */
object SourceHash {
    fun of(row: ParsedRow, occurrence: Int): String {
        val canonical = listOf(
            "v1",
            row.date.toEpochDay().toString(),
            row.type.stored,
            row.amountMinor.toString(),
            TitleNormalizer.normalize(row.hashText),
            occurrence.toString(),
        ).joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Hashes every row, numbering identical rows within the file 0, 1, … so each keeps its own hash. */
    fun all(rows: List<ParsedRow>): List<String> {
        val seen = HashMap<String, Int>()
        return rows.map { row ->
            val key = "${row.date}|${row.type}|${row.amountMinor}|${TitleNormalizer.normalize(row.hashText)}"
            val occurrence = seen.getOrDefault(key, 0)
            seen[key] = occurrence + 1
            of(row, occurrence)
        }
    }
}

/** A stored transaction a statement row appears to repeat, for the Preview warning. */
data class DuplicateRef(val title: String, val date: LocalDate)

/**
 * PRD §10 and agents/kiro.md: same calendar date, same absolute minor-unit amount, and matching
 * normalized titles; or the same source-row hash as a transaction saved by an earlier import. All
 * sources are compared. Rows inside one file are not compared with each other.
 */
class DuplicateDetector(stored: List<StoredEntryRow>) {
    private val byDateAndAmount: Map<Pair<LocalDate, Long>, List<StoredEntryRow>> =
        stored.groupBy { it.localDate to it.amountMinor }
    private val byHash: Map<String, StoredEntryRow> =
        stored.mapNotNull { e -> e.sourceHash?.let { it to e } }.toMap()

    fun match(row: ParsedRow, sourceHash: String): DuplicateRef? {
        byHash[sourceHash]?.let { return DuplicateRef(it.title, it.localDate) }
        val candidates = byDateAndAmount[row.date to row.amountMinor].orEmpty()
        return candidates.firstOrNull { TitleNormalizer.titlesMatch(row.description, it.title) }
            ?.let { DuplicateRef(it.title, it.localDate) }
    }
}

/** One proposed transaction in the Preview. [title], [type], [categoryId], and [checked] are editable. */
data class ProposedRow(
    val index: Int,
    val date: LocalDate,
    val type: TxType,
    val amountMinor: Long,
    val originalTitle: String,
    val title: String,
    val categoryId: String?,
    val sourceHash: String,
    val duplicateOf: DuplicateRef?,
    val checked: Boolean,
)

data class ImportPlan(
    val kind: StatementKind,
    val fileName: String,
    val rows: List<ProposedRow>,
    val unreadable: Int,
    val mixedCurrency: Boolean,
) {
    val duplicateCount: Int get() = rows.count { it.duplicateOf != null }
    val allDuplicates: Boolean get() = rows.isNotEmpty() && rows.all { it.duplicateOf != null }
    val selectedCount: Int get() = rows.count { it.checked }
}

object ImportPlanner {
    /** Every row starts checked except possible duplicates, which start unchecked (PRD §8.3). */
    fun plan(parsed: ParsedStatement, stored: List<StoredEntryRow>): ImportPlan {
        val detector = DuplicateDetector(stored)
        val hashes = SourceHash.all(parsed.rows)
        val rows = parsed.rows.mapIndexed { i, row ->
            val duplicate = detector.match(row, hashes[i])
            ProposedRow(
                index = i,
                date = row.date,
                type = row.type,
                amountMinor = row.amountMinor,
                originalTitle = row.description,
                title = row.description,
                categoryId = null,
                sourceHash = hashes[i],
                duplicateOf = duplicate,
                checked = duplicate == null,
            )
        }
        return ImportPlan(parsed.kind, parsed.fileName, rows, parsed.unreadable, parsed.currenciesSeen.size > 1)
    }

    /** The date range to load stored entries for (one indexed query). */
    fun dateRange(parsed: ParsedStatement): ClosedRange<LocalDate>? {
        val dates = parsed.rows.map { it.date }
        return if (dates.isEmpty()) null else dates.min()..dates.max()
    }
}
