package com.normans.financetracker.domain

/** Stored values match PRD §9 (`income`, `expense`, …) so SQL can compare against literals. */
enum class TxType(val stored: String) {
    INCOME("income"),
    EXPENSE("expense");

    companion object {
        fun from(stored: String): TxType = entries.first { it.stored == stored }
    }
}

enum class TxSource(val stored: String) {
    MANUAL("manual"),
    IMPORT("import"),
    NOTIFICATION("notification");

    companion object {
        fun from(stored: String): TxSource = entries.first { it.stored == stored }
    }
}

/** Why a notification went to Needs review instead of the ledger (UI.md §7 reason chips). */
enum class ReviewReason(val stored: String) {
    NO_AMOUNT("no_amount"),
    MULTIPLE_AMOUNTS("multiple_amounts"),
    DIRECTION_UNCLEAR("direction_unclear"),
    OTHER_CURRENCY("other_currency");

    companion object {
        fun from(stored: String): ReviewReason = entries.first { it.stored == stored }
    }
}

enum class ThemeSetting(val stored: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun from(stored: String): ThemeSetting = entries.first { it.stored == stored }
    }
}

enum class WeekStart(val stored: String) {
    MONDAY("monday"),
    SUNDAY("sunday");

    companion object {
        fun from(stored: String): WeekStart = entries.first { it.stored == stored }
    }
}
