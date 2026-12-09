package com.normans.financetracker

import android.app.Application

class FinanceTrackerApp : Application() {
    /** Tests may replace this before the first activity starts. */
    var containerFactory: (Application) -> AppContainer = { AppContainer(it) }

    val container: AppContainer by lazy { containerFactory(this) }
}
