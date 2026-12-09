package com.normans.financetracker.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.data.db.TransactionListRow
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.components.Formatting
import com.normans.financetracker.ui.components.LocalFormatting
import com.normans.financetracker.ui.theme.FinanceTheme
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

const val NBSP = "\u00A0"
const val MINUS = "\u2212"
val KL: ZoneId = ZoneId.of("Asia/Kuala_Lumpur")

@Composable
fun TestTheme(currencyCode: String = "MYR", symbolAfter: Boolean = false, content: @Composable () -> Unit) {
    val formatting = Formatting(Locale.forLanguageTag("en-MY"), CurrencyCatalog.get(currencyCode), symbolAfter) { KL }
    FinanceTheme(ThemeSetting.LIGHT) {
        CompositionLocalProvider(LocalFormatting provides formatting, content = content)
    }
}

fun listRow(
    title: String,
    amountMinor: Long,
    type: TxType,
    date: LocalDate = LocalDate.of(2026, 12, 8),
    category: String? = null,
    source: TxSource = TxSource.MANUAL,
    sourceApp: String? = null,
    id: String = title,
): TransactionListRow {
    val instant = date.atTime(LocalTime.NOON).atZone(KL).toInstant()
    val tx = TransactionEntity(
        id = id, type = type, amountMinor = amountMinor, currencyCode = "MYR", title = title, categoryId = null,
        note = null, occurredAt = instant, utcOffsetMinutes = 480, localDate = date, source = source,
        importBatchId = null, sourceHash = null, sourceApp = sourceApp, notificationKey = null,
        createdAt = instant, updatedAt = instant,
    )
    return TransactionListRow(tx, category, category?.let { "expense.groceries" })
}
