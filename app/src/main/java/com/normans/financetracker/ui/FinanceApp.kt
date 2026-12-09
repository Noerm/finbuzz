package com.normans.financetracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.normans.financetracker.AppContainer
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.ui.components.Formatting
import com.normans.financetracker.ui.components.LocalFormatting
import com.normans.financetracker.ui.corrupt.CorruptDatabaseScreen
import com.normans.financetracker.ui.navigation.AppNavHost
import com.normans.financetracker.ui.theme.FinanceTheme
import java.util.Locale

/** Root: theme from settings, the corrupt-database gate, then the navigation host. */
@Composable
fun FinanceApp(container: AppContainer, main: MainViewModel, onCloseApp: () -> Unit) {
    val startup by main.startup.collectAsStateWithLifecycle()
    val settings by main.settings.collectAsStateWithLifecycle()
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()

    FinanceTheme(settings?.theme ?: ThemeSetting.SYSTEM) {
        when (startup) {
            StartupState.LOADING -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            )
            StartupState.CORRUPT -> CorruptDatabaseScreen(onClose = onCloseApp)
            StartupState.READY -> {
                val s = settings
                val formatting = remember(locale, s?.currency, s?.symbolAfter) {
                    if (s == null) Formatting.Default else Formatting(locale, s.currency, s.symbolAfter) { container.time.zone() }
                }
                CompositionLocalProvider(LocalFormatting provides formatting) {
                    AppNavHost(container, main)
                }
            }
        }
    }
}
