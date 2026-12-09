package com.normans.financetracker.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.normans.financetracker.domain.ThemeSetting

/** Static schemes (no dynamic colour) so the amount colours can be checked for contrast (PRD §13). */
object Palette {
    val LightScheme: ColorScheme = lightColorScheme(
        primary = Color(0xFF1B6B3A),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFA4F4B4),
        onPrimaryContainer = Color(0xFF00210C),
        secondary = Color(0xFF506352),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFD3E8D3),
        onSecondaryContainer = Color(0xFF0E1F12),
        background = Color(0xFFFBFDF8),
        onBackground = Color(0xFF191C19),
        surface = Color(0xFFFBFDF8),
        onSurface = Color(0xFF191C19),
        surfaceVariant = Color(0xFFDDE5DA),
        onSurfaceVariant = Color(0xFF414941),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF5F7F2),
        surfaceContainer = Color(0xFFEFF2EC),
        surfaceContainerHigh = Color(0xFFE9ECE6),
        surfaceContainerHighest = Color(0xFFE3E6E1),
        outline = Color(0xFF717970),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
    )

    val DarkScheme: ColorScheme = darkColorScheme(
        primary = Color(0xFF88D79A),
        onPrimary = Color(0xFF00391A),
        primaryContainer = Color(0xFF005228),
        onPrimaryContainer = Color(0xFFA4F4B4),
        secondary = Color(0xFFB7CCB8),
        onSecondary = Color(0xFF233426),
        secondaryContainer = Color(0xFF394B3B),
        onSecondaryContainer = Color(0xFFD3E8D3),
        background = Color(0xFF101411),
        onBackground = Color(0xFFE0E4DE),
        surface = Color(0xFF101411),
        onSurface = Color(0xFFE0E4DE),
        surfaceVariant = Color(0xFF414941),
        onSurfaceVariant = Color(0xFFC1C9BE),
        surfaceContainerLowest = Color(0xFF0B0F0C),
        surfaceContainerLow = Color(0xFF181D19),
        surfaceContainer = Color(0xFF1C211D),
        surfaceContainerHigh = Color(0xFF272B27),
        surfaceContainerHighest = Color(0xFF313632),
        outline = Color(0xFF8B9389),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
    )

    /** Income green tuned per scheme; expenses use `onSurface` (UI.md §1, §9 Q3). */
    val IncomeLight = Color(0xFF146C2E)
    val IncomeDark = Color(0xFF7DDA8B)
}

@Immutable
data class AmountColors(val income: Color, val expense: Color)

val LocalAmountColors = staticCompositionLocalOf { AmountColors(Palette.IncomeLight, Palette.LightScheme.onSurface) }

fun ThemeSetting.isDark(systemDark: Boolean): Boolean = when (this) {
    ThemeSetting.SYSTEM -> systemDark
    ThemeSetting.LIGHT -> false
    ThemeSetting.DARK -> true
}

/** Applies the stored theme live: a change recomposes the tree, no restart (PRD §8.4). */
@Composable
fun FinanceTheme(theme: ThemeSetting, content: @Composable () -> Unit) {
    val dark = theme.isDark(isSystemInDarkTheme())
    val scheme = if (dark) Palette.DarkScheme else Palette.LightScheme
    val amounts = AmountColors(
        income = if (dark) Palette.IncomeDark else Palette.IncomeLight,
        expense = scheme.onSurface,
    )
    CompositionLocalProvider(LocalAmountColors provides amounts) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
