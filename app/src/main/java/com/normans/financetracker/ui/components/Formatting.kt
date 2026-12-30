package com.normans.financetracker.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.core.money.CurrencyInfo
import com.normans.financetracker.core.money.MoneyFormatter
import com.normans.financetracker.core.money.SignStyle
import com.normans.financetracker.core.time.DateDisplay
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.theme.LocalAmountColors
import java.time.ZoneId
import java.util.Locale

/** Everything a screen needs to show money and dates in the active currency and phone locale. */
@Immutable
class Formatting(
    val locale: Locale,
    val currency: CurrencyInfo,
    val symbolAfter: Boolean,
    zone: () -> ZoneId,
) {
    val money = MoneyFormatter(locale)
    val dates = DateDisplay(locale, zone)

    fun amount(minor: Long, sign: SignStyle = SignStyle.NONE): String =
        money.format(minor, currency, symbolAfter, sign)

    fun signed(minor: Long, type: TxType): String =
        amount(minor, if (type == TxType.INCOME) SignStyle.INCOME else SignStyle.EXPENSE)

    /** Signed delta for previews and applied adjustments: `+`, `−`, or no sign for zero. */
    fun signedDelta(minor: Long): String = when {
        minor > 0L -> amount(minor, SignStyle.INCOME)
        minor < 0L -> amount(minor, SignStyle.EXPENSE)
        else -> amount(0L, SignStyle.NONE)
    }

    companion object {
        val Default: Formatting
            get() = Formatting(Locale.getDefault(), CurrencyCatalog.get("MYR"), false, ZoneId::systemDefault)
    }
}

val LocalFormatting = staticCompositionLocalOf { Formatting.Default }

/** Signed amount for a transaction; income green, expense default text colour (UI.md §1). */
@Composable
fun MoneyText(
    amountMinor: Long,
    type: TxType,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    val f = LocalFormatting.current
    val colors = LocalAmountColors.current
    Text(
        text = f.signed(amountMinor, type),
        modifier = modifier,
        style = style,
        color = if (type == TxType.INCOME) colors.income else colors.expense,
        maxLines = 1,
    )
}

/** Neutral, unsigned amount used for Balance Adjustments and similar non-directional figures. */
@Composable
fun NeutralMoneyText(
    amountMinor: Long,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val f = LocalFormatting.current
    Text(
        text = f.amount(amountMinor, SignStyle.NONE),
        modifier = modifier,
        style = style,
        color = color,
        maxLines = 1,
    )
}

@Composable
fun BalanceText(amountMinor: Long?, modifier: Modifier = Modifier, style: TextStyle, placeholder: String) {
    val f = LocalFormatting.current
    Text(
        text = amountMinor?.let { f.amount(it, SignStyle.BALANCE) } ?: placeholder,
        modifier = modifier,
        style = style,
        color = Color.Unspecified,
        maxLines = 1,
    )
}
