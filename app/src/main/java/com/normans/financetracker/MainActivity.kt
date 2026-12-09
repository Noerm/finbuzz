package com.normans.financetracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.normans.financetracker.ui.FinanceApp
import com.normans.financetracker.ui.MainViewModel
import com.normans.financetracker.ui.StartupState

class MainActivity : ComponentActivity() {
    private val container: AppContainer by lazy { (application as FinanceTrackerApp).container }

    private val main: MainViewModel by viewModels {
        viewModelFactory { initializer { MainViewModel(container) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Keep the splash until the database check and the first settings read finish, so the first
        // frame already has the right theme (Requirement 56.1).
        splash.setKeepOnScreenCondition { main.startup.value == StartupState.LOADING }
        enableEdgeToEdge()
        setContent {
            FinanceApp(container, main, onCloseApp = { finishAndRemoveTask() })
        }
    }
}
