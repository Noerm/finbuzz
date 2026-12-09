package com.normans.financetracker.core.log

import android.util.Log

/**
 * The only place allowed to call [android.util.Log] (enforced by a unit test). It logs constant event
 * names and exception class names only, never amounts, titles, notes, notification text, statement
 * text, or exception messages (PRD §11). Release builds strip info logs entirely (proguard-rules.pro).
 */
object AppLog {
    private const val TAG = "FinanceTracker"

    fun event(name: String) {
        Log.i(TAG, name)
    }

    fun warn(name: String, error: Throwable? = null) {
        Log.w(TAG, if (error == null) name else "$name (${error.javaClass.simpleName})")
    }
}
