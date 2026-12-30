package com.normans.financetracker.account

import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.MatcherKind
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * The add and edit rules of Requirements 66 to 69. Pure Kotlin: no Android imports, no `Float` or
 * `Double`. `AccountRepository` runs these before it writes, so a screen holds no account rules.
 */

/** A notification alias: an installed app's package name or a keyword (Requirement 66.2). */
data class AccountAlias(val kind: MatcherKind, val value: String)

/**
 * What the add and edit form produces. Fields that do not apply to [type] are ignored, not rejected:
 * a credit limit on a savings account, a principal on a card, a statement date or due day on an asset
 * account. The repository clears them with [AccountRules.clean].
 */
data class AccountForm(
    val name: String,
    val type: AccountType,
    val provider: String,
    /** Exactly four digits, or null (Requirement 67). Blank text counts as null. */
    val last4: String? = null,
    /** Credit card and BNPL only. Required, above zero. */
    val creditLimitMinor: Long? = null,
    /** Loan only. Optional, above zero when set. */
    val principalMinor: Long? = null,
    /** Credit card, BNPL and loan. A date picked once; it repeats monthly (Requirement 68.5). */
    val statementDate: LocalDate? = null,
    /** Credit card, BNPL and loan. 1 to 31 (Requirement 68.4). */
    val dueDay: Int? = null,
    val aliases: List<AccountAlias> = emptyList(),
)

/**
 * The balance the person states when adding an account (Requirement 66.3, 68.1, 69.1). [minor] is the
 * balance for an asset account (zero or negative allowed) and the outstanding amount for a debt account.
 * When [isAvailableCredit] is true, [minor] is the available credit instead, and the type must be a
 * credit card or BNPL; the outstanding amount is then limit minus [minor]. Adjust Balance takes the same
 * value (Requirement 71.1).
 */
data class OpeningBalance(val minor: Long, val isAvailableCredit: Boolean = false)

/** One case per field error (Requirements 66 to 69). */
enum class AccountFieldError {
    NAME_BLANK,
    PROVIDER_BLANK,
    LAST4_NOT_FOUR_DIGITS,

    /** Add only: no balance, outstanding amount, or available credit was given. */
    BALANCE_MISSING,

    /** Credit card or BNPL: the limit is missing or not above zero. */
    CREDIT_LIMIT_INVALID,

    /** Loan: a principal was given but is not above zero. */
    PRINCIPAL_NOT_POSITIVE,
    DUE_DAY_OUT_OF_RANGE,

    /** The opening balance is available credit, but the type is not a credit card or BNPL. */
    AVAILABLE_CREDIT_NOT_FOR_TYPE,

    /** Edit only: the type would move between asset, revolving, and loan while the account has transactions (66.6). */
    TYPE_FAMILY_LOCKED,

    /**
     * Edit only: the account has no transactions but a stored balance that is not zero, and the type
     * would move between money you have (asset) and money you owe (revolving, loan) (66.6).
     */
    TYPE_SIDE_LOCKED,

    /** The name has 8 or more digits in a run (67.2). */
    NAME_HAS_FULL_NUMBER,

    /** The bank or provider has 8 or more digits in a run (67.2). */
    PROVIDER_HAS_FULL_NUMBER,

    /** A keyword alias has 8 or more digits in a run (67.2). */
    KEYWORD_HAS_FULL_NUMBER,
}

object AccountRules {
    /** Eight or more digits in a run are taken to be a full account or card number (Requirement 67.2). */
    const val FULL_NUMBER_DIGITS = 8

    /** Single separators that do not break a run of digits: space, non-breaking space, hyphen, dot. */
    private val NUMBER_SEPARATORS = charArrayOf(' ', '\u00A0', '-', '.')

    /**
     * True when [text] has [FULL_NUMBER_DIGITS] or more digits in a run. One space, non-breaking space,
     * hyphen or dot between two digits does not break the run; two separators in a row, or any other
     * character, do (Requirement 67.2).
     */
    fun hasFullNumber(text: String): Boolean {
        var digits = 0
        var afterSeparator = false
        for (c in text) {
            when {
                c.isDigit() -> {
                    digits++
                    afterSeparator = false
                    if (digits >= FULL_NUMBER_DIGITS) return true
                }
                digits > 0 && !afterSeparator && c in NUMBER_SEPARATORS -> afterSeparator = true
                else -> {
                    digits = 0
                    afterSeparator = false
                }
            }
        }
        return false
    }

    /** True when any keyword alias has a full number. App aliases are package names and are not checked. */
    fun hasFullNumberKeyword(aliases: List<AccountAlias>): Boolean =
        aliases.any { it.kind == MatcherKind.KEYWORD && hasFullNumber(it.value) }

    /**
     * The types an edit may choose for an account now of type [current] (Requirement 66.6). With
     * transactions: the same family only. With none and a stored balance that is not zero: the same
     * side only, so asset to asset, or revolving and loan with each other. With none and a zero stored
     * balance: any type. Always includes [current].
     */
    fun allowedTypes(current: AccountType, hasTransactions: Boolean, anchorMinor: Long): List<AccountType> = when {
        hasTransactions -> AccountType.entries.filter { it.family == current.family }
        anchorMinor != 0L -> AccountType.entries.filter { it.family.isDebt == current.family.isDebt }
        else -> AccountType.entries.toList()
    }

    /** The error for moving from [current] to [target], or null when the move is allowed (Requirement 66.6). */
    fun typeChangeError(
        current: AccountType,
        target: AccountType,
        hasTransactions: Boolean,
        anchorMinor: Long,
    ): AccountFieldError? = when {
        target.family == current.family -> null
        hasTransactions -> AccountFieldError.TYPE_FAMILY_LOCKED
        target !in allowedTypes(current, hasTransactions, anchorMinor) -> AccountFieldError.TYPE_SIDE_LOCKED
        else -> null
    }

    /** Trims text, blanks to null, clears the fields that do not apply to the type, and tidies aliases. */
    fun clean(form: AccountForm): AccountForm {
        val family = form.type.family
        return form.copy(
            name = form.name.trim(),
            provider = form.provider.trim(),
            last4 = form.last4?.trim()?.ifEmpty { null },
            creditLimitMinor = form.creditLimitMinor.takeIf { family == AccountFamily.REVOLVING },
            principalMinor = form.principalMinor.takeIf { family == AccountFamily.LOAN },
            statementDate = form.statementDate.takeIf { family.isDebt },
            dueDay = form.dueDay.takeIf { family.isDebt },
            aliases = cleanAliases(form.aliases),
        )
    }

    /**
     * Field errors of a form already passed through [clean]. [requireOpening] is true when adding.
     * The type lock needs the database and is added by the repository ([typeChangeError]).
     */
    fun validate(form: AccountForm, opening: OpeningBalance?, requireOpening: Boolean): List<AccountFieldError> {
        val family = form.type.family
        return buildList {
            if (form.name.isEmpty()) add(AccountFieldError.NAME_BLANK)
            else if (hasFullNumber(form.name)) add(AccountFieldError.NAME_HAS_FULL_NUMBER)
            if (form.provider.isEmpty()) add(AccountFieldError.PROVIDER_BLANK)
            else if (hasFullNumber(form.provider)) add(AccountFieldError.PROVIDER_HAS_FULL_NUMBER)
            if (form.last4 != null && !isFourDigits(form.last4)) add(AccountFieldError.LAST4_NOT_FOUR_DIGITS)
            if (family == AccountFamily.REVOLVING && (form.creditLimitMinor ?: 0L) <= 0L) {
                add(AccountFieldError.CREDIT_LIMIT_INVALID)
            }
            if (family == AccountFamily.LOAN && form.principalMinor != null && form.principalMinor <= 0L) {
                add(AccountFieldError.PRINCIPAL_NOT_POSITIVE)
            }
            if (form.dueDay != null && form.dueDay !in 1..31) add(AccountFieldError.DUE_DAY_OUT_OF_RANGE)
            if (hasFullNumberKeyword(form.aliases)) add(AccountFieldError.KEYWORD_HAS_FULL_NUMBER)
            if (requireOpening) {
                if (opening == null) {
                    add(AccountFieldError.BALANCE_MISSING)
                } else if (opening.isAvailableCredit && family != AccountFamily.REVOLVING) {
                    add(AccountFieldError.AVAILABLE_CREDIT_NOT_FOR_TYPE)
                }
            }
        }
    }

    /** The anchor to store: the stated amount, or limit minus available credit (Requirement 68.1). */
    fun anchorMinor(form: AccountForm, opening: OpeningBalance): Long =
        if (opening.isAvailableCredit) (form.creditLimitMinor ?: 0L) - opening.minor else opening.minor

    /**
     * The `balance_as_of` for a balance stated at [now]: just before the start of that minute. The form,
     * and Save… from Needs review, keep times to the minute, so an anchor kept to the second would leave
     * out a row entered in the same minute after it.
     */
    fun anchorInstant(now: Instant): Instant = now.truncatedTo(ChronoUnit.MINUTES).minusMillis(1)

    /** `**** 1234`, or null when no digits are kept (Requirement 67.3). */
    fun maskedNumber(last4: String?): String? = last4?.let { "**** $it" }

    /**
     * Trims values, drops blanks, and drops repeats (keywords compare ignoring case, apps exactly),
     * keeping the first spelling and the order given.
     */
    fun cleanAliases(aliases: List<AccountAlias>): List<AccountAlias> {
        val seen = HashSet<Pair<MatcherKind, String>>()
        val out = ArrayList<AccountAlias>()
        for (a in aliases) {
            val value = a.value.trim().let { if (a.kind == MatcherKind.KEYWORD) it.replace(WHITESPACE, " ") else it }
            if (value.isEmpty()) continue
            val key = a.kind to (if (a.kind == MatcherKind.KEYWORD) value.lowercase(Locale.ROOT) else value)
            if (seen.add(key)) out += AccountAlias(a.kind, value)
        }
        return out
    }

    private fun isFourDigits(s: String) = s.length == 4 && s.all { it in '0'..'9' }

    private val WHITESPACE = Regex("\\s+")
}

/** The bank and provider suggestion list for the add form (Requirement 66.1). The person may type another. */
object BankProviders {
    val BUILT_IN: List<String> = listOf(
        "Maybank", "CIMB", "Public Bank", "RHB", "Hong Leong Bank", "AmBank", "Bank Islam", "Bank Rakyat",
        "BSN", "Affin Bank", "Alliance Bank", "OCBC", "UOB", "HSBC", "Standard Chartered", "MBSB Bank",
        "Bank Muamalat", "Agrobank", "Citibank",
        "Touch 'n Go eWallet", "GrabPay", "Boost", "ShopeePay", "BigPay", "GXBank", "Atome", "SPayLater",
        "Cash",
    )

    /**
     * Built-in names plus [used] (providers already on accounts), without repeats ignoring case, and
     * limited to those containing [query] ignoring case. Names starting with [query] come first.
     * A blank [query] lists everything.
     */
    fun suggest(query: String, used: List<String> = emptyList()): List<String> {
        val q = query.trim().lowercase(Locale.ROOT)
        val seen = HashSet<String>()
        val all = (used + BUILT_IN).map { it.trim() }.filter { it.isNotEmpty() && seen.add(it.lowercase(Locale.ROOT)) }
        if (q.isEmpty()) return all
        val (starts, rest) = all.filter { it.lowercase(Locale.ROOT).contains(q) }
            .partition { it.lowercase(Locale.ROOT).startsWith(q) }
        return starts + rest
    }
}
