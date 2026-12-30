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

/** How an account's balance behaves (Requirement 66, Glossary). Asset money is held; debt money is owed. */
enum class AccountFamily { ASSET, REVOLVING, LOAN;

    val isDebt: Boolean get() = this != ASSET
}

/** The seven account types of Requirement 66.1. Stored values are stable, lower-case words. */
enum class AccountType(val stored: String, val family: AccountFamily) {
    SAVINGS("savings", AccountFamily.ASSET),
    CURRENT("current", AccountFamily.ASSET),
    CASH("cash", AccountFamily.ASSET),
    E_WALLET("e_wallet", AccountFamily.ASSET),
    CREDIT_CARD("credit_card", AccountFamily.REVOLVING),
    BNPL("bnpl", AccountFamily.REVOLVING),
    LOAN("loan", AccountFamily.LOAN);

    companion object {
        fun from(stored: String): AccountType = entries.first { it.stored == stored }
    }
}

/** What an account matcher row holds: an installed app's package name, or a keyword (Requirement 66.2). */
enum class MatcherKind(val stored: String) {
    APP("app"),
    KEYWORD("keyword");

    companion object {
        fun from(stored: String): MatcherKind = entries.first { it.stored == stored }
    }
}
