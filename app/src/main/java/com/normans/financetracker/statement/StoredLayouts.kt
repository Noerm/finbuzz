package com.normans.financetracker.statement

import com.normans.financetracker.data.db.StatementLayoutEntity
import java.time.Instant

/**
 * Converts the person's column choices to and from a stored layout (Requirement 63, design.md
 * "Stored layouts"). Columns are stored by heading name, so the row holds no statement content.
 */
object StoredLayouts {
    fun kind(kind: StatementKind): String = when (kind) {
        StatementKind.CSV -> "csv"
        StatementKind.PDF -> "pdf"
    }

    /** A heading cell's stored name: its normalized text, numbered from the second time it repeats. */
    fun columnName(header: List<String>, index: Int): String {
        val key = StatementHeaders.key(header[index])
        val before = header.take(index).count { StatementHeaders.key(it) == key }
        return if (before == 0) key else "$key#${before + 1}"
    }

    fun indexOf(header: List<String>, name: String?): Int? =
        name?.let { n -> header.indices.firstOrNull { columnName(header, it) == n } }

    /**
     * A first row that holds a date or an amount is data, not a heading (a CSV file without a
     * header row). Storing it would store statement content, so nothing is stored (Requirement 63.4).
     */
    fun canStore(table: StatementTable): Boolean = table.header.none { cell ->
        cell.isNotBlank() && (AmountParsing.parse(cell, '.') != null || DateOrder.entries.any { DateParsing.parse(cell, it) != null })
    }

    fun toEntity(source: ColumnSource, mapping: ColumnMapping, id: String, createdAt: Instant, now: Instant): StatementLayoutEntity {
        val header = source.table.header
        fun name(index: Int?) = index?.let { columnName(header, it) }
        val a = mapping.amounts
        return StatementLayoutEntity(
            id = id,
            kind = kind(source.kind),
            signature = source.signature,
            dateColumn = columnName(header, mapping.date),
            descriptionColumn = columnName(header, mapping.description),
            amountColumn = name(
                when (a) {
                    is AmountColumns.Signed -> a.column
                    is AmountColumns.Balance -> a.amount
                    is AmountColumns.ChargesUnlessCredit -> a.column
                    is AmountColumns.Split -> null
                },
            ),
            debitColumn = name((a as? AmountColumns.Split)?.debit),
            creditColumn = name((a as? AmountColumns.Split)?.credit),
            balanceColumn = name((a as? AmountColumns.Balance)?.balance),
            amountLayout = layoutOf(a).stored,
            dateOrder = mapping.dateOrder.name,
            createdAt = createdAt,
            lastUsedAt = now,
        )
    }

    fun layoutOf(a: AmountColumns): AmountLayout = when (a) {
        is AmountColumns.Signed -> AmountLayout.SIGNED
        is AmountColumns.Split -> AmountLayout.SPLIT
        is AmountColumns.Balance -> AmountLayout.BALANCE
        is AmountColumns.ChargesUnlessCredit -> AmountLayout.CHARGES_UNLESS_CREDIT
    }

    /** The stored choices applied to this file's heading, or null when a column can't be found. */
    fun toMapping(layout: StatementLayoutEntity, source: ColumnSource): ColumnMapping? {
        val header = source.table.header
        val date = indexOf(header, layout.dateColumn) ?: return null
        val description = indexOf(header, layout.descriptionColumn) ?: return null
        val order = DateOrder.entries.firstOrNull { it.name == layout.dateOrder } ?: return null
        val amount = indexOf(header, layout.amountColumn)
        val amounts = when (AmountLayout.from(layout.amountLayout) ?: return null) {
            AmountLayout.SPLIT -> AmountColumns.Split(
                indexOf(header, layout.debitColumn) ?: return null,
                indexOf(header, layout.creditColumn) ?: return null,
            )
            AmountLayout.SIGNED -> AmountColumns.Signed(amount ?: return null)
            AmountLayout.BALANCE -> AmountColumns.Balance(amount ?: return null, indexOf(header, layout.balanceColumn) ?: return null, owed = source.card)
            AmountLayout.CHARGES_UNLESS_CREDIT -> AmountColumns.ChargesUnlessCredit(amount ?: return null)
        }
        return ColumnMapping(date, description, amounts, order)
    }
}
