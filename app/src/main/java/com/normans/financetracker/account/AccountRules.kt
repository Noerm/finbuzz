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
}

object AccountRules {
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
     * The type-family lock needs the database and is added by the repository.
     */
    fun validate(form: AccountForm, opening: OpeningBalance?, requireOpening: Boolean): List<AccountFieldError> {
        val family = form.type.family
        return buildList {
            if (form.name.isEmpty()) add(AccountFieldError.NAME_BLANK)
            if (form.provider.isEmpty()) add(AccountFieldError.PROVIDER_BLANK)
            if (form.last4 != null && !isFourDigits(form.last4)) add(AccountFieldError.LAST4_NOT_FOUR_DIGITS)
            if (family == AccountFamily.REVOLVING && (form.creditLimitMinor ?: 0L) <= 0L) {
                add(AccountFieldError.CREDIT_LIMIT_INVALID)
            }
            if (family == AccountFamily.LOAN && form.principalMinor != null && form.principalMinor <= 0L) {
                add(AccountFieldError.PRINCIPAL_NOT_POSITIVE)
            }
            if (form.dueDay != null && form.dueDay !in 1..31) add(AccountFieldError.DUE_DAY_OUT_OF_RANGE)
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
