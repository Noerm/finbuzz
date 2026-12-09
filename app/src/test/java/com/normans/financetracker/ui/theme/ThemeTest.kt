package com.normans.financetracker.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.domain.ThemeSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeTest {
    @get:Rule val compose = createComposeRule()

    /** WCAG 2 contrast ratio. */
    private fun contrast(a: Color, b: Color): Double {
        val l1 = a.luminance().toDouble()
        val l2 = b.luminance().toDouble()
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    @Test fun amountColoursMeetAaContrastOnEverySurfaceTheyUse() {
        val light = Palette.LightScheme
        val dark = Palette.DarkScheme
        val pairs = listOf(
            "income on light surface" to contrast(Palette.IncomeLight, light.surface),
            "income on light summary card" to contrast(Palette.IncomeLight, light.surfaceContainerHigh),
            "expense on light surface" to contrast(light.onSurface, light.surface),
            "expense on light summary card" to contrast(light.onSurface, light.surfaceContainerHigh),
            "income on dark surface" to contrast(Palette.IncomeDark, dark.surface),
            "income on dark summary card" to contrast(Palette.IncomeDark, dark.surfaceContainerHigh),
            "expense on dark surface" to contrast(dark.onSurface, dark.surface),
            "expense on dark summary card" to contrast(dark.onSurface, dark.surfaceContainerHigh),
        )
        pairs.forEach { (name, ratio) -> assertTrue("$name is ${"%.2f".format(ratio)}:1", ratio >= 4.5) }
    }

    @Test fun themeSettingResolvesAgainstTheSystem() {
        assertTrue(ThemeSetting.SYSTEM.isDark(systemDark = true))
        assertFalse(ThemeSetting.SYSTEM.isDark(systemDark = false))
        assertTrue(ThemeSetting.DARK.isDark(systemDark = false))
        assertFalse(ThemeSetting.LIGHT.isDark(systemDark = true))
    }

    @Test fun changingTheSettingRecomposesWithTheNewSchemeInPlace() {
        var theme by mutableStateOf(ThemeSetting.LIGHT)
        var seen = Color.Unspecified
        compose.setContent {
            FinanceTheme(theme) {
                seen = MaterialTheme.colorScheme.surface
                Text("probe")
            }
        }
        compose.onNodeWithText("probe").assertExists()
        assertEquals(Palette.LightScheme.surface, seen)
        theme = ThemeSetting.DARK
        compose.waitForIdle()
        assertEquals(Palette.DarkScheme.surface, seen)
    }
}
