package com.normans.financetracker.notification

import com.normans.financetracker.domain.ReviewReason
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.AmountParsing
import java.math.BigDecimal

/**
 * One-time codes (TAC, OTP and the like) are confidential. A message that mentions one is never read
 * for a payment, queued, or stored.
 */
object SecurityCodes {
    private val WORDING = Regex(
        """\b(?:OTPs?|TACs?|one[- ]time\s+(?:password|passcode|pin|code)|""" +
            """(?:verification|security|authori[sz]ation)\s+code|transaction\s+authori[sz]ation)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun mentionedIn(text: String): Boolean = WORDING.containsMatchIn(text)
}

/** What the parser decided for one notification. Pure data: nothing here touches Android or the disk. */
sealed interface ParseOutcome {
    /** A message that records no payment: nothing is written and no text is kept. */
    data object Ignore : ParseOutcome

    /** One amount and one direction: write the transaction. A null [title] means "use the app name". */
    data class Clear(val type: TxType, val amountMinor: Long, val title: String?) : ParseOutcome

    /** Anything else goes to Needs review. [amountsMinor] feeds the Save… amount chips. */
    data class NeedsReview(
        val reason: ReviewReason,
        val amountsMinor: List<Long>,
        val guessedType: TxType?,
        val title: String?,
        /** The text says the payment failed or was turned down. */
        val failed: Boolean = false,
    ) : ParseOutcome
}

/**
 * On-device parsing (PRD §8.2). Only `RM` amounts count, so account endings, REF numbers, and
 * balances in other currencies are never read as amounts. Direction comes from the first matching
 * [ProviderRule], then from the PRD's generic words. A generic word is not trusted when the text also
 * says the money has not moved (failed, requested, still to come, an offer, or waiting for approval) or
 * that someone "sent you" something. A message with a [SecurityCodes] mention is ignored, and so is a
 * promotion or approval prompt with no amount and no direction word. Never logs anything.
 */
class NotificationParser(private val rules: List<ProviderRule> = ProviderRegistry.rules) {

    fun parse(packageName: String, title: String?, text: String?): ParseOutcome {
        val combined = listOfNotNull(title, text).joinToString("\n")
        if (SecurityCodes.mentionedIn(combined)) return ParseOutcome.Ignore

        val ruleMatch = rules.asSequence()
            .filter { it.appliesTo(packageName) }
            .mapNotNull { rule -> rule.pattern.find(combined)?.let { rule to it } }
            .firstOrNull()
        val direction = ruleMatch?.first?.type ?: genericDirection(combined)
        val name = ruleMatch?.let { (rule, match) -> rule.titleFor(match) } ?: genericMerchant(combined)

        val found = AMOUNT.findAll(combined).toList()
        if (found.isEmpty() && isNoise(combined)) return ParseOutcome.Ignore
        val minors = found.mapNotNull { toMinor(it.groupValues[1]) }

        val failed = FAILED.any { it.containsMatchIn(combined) }
        fun held(reason: ReviewReason, amounts: List<Long>, type: TxType?) =
            ParseOutcome.NeedsReview(reason, amounts, type, name, failed)

        return when {
            found.isEmpty() || (found.size == 1 && minors.isEmpty()) ->
                held(ReviewReason.NO_AMOUNT, emptyList(), direction)
            found.size > 1 -> held(ReviewReason.MULTIPLE_AMOUNTS, minors, direction)
            direction == null -> held(ReviewReason.DIRECTION_UNCLEAR, minors, null)
            else -> ParseOutcome.Clear(direction, minors.single(), name)
        }
    }

    /** An approval prompt or a promotion that names no payment. Anything less certain is reviewed. */
    private fun isNoise(text: String) =
        NOISE.any { it.containsMatchIn(text) } && !OUT_WORDS.containsMatchIn(text) && !IN_WORDS.containsMatchIn(text)

    private fun toMinor(raw: String): Long? {
        val value = raw.replace(",", "").toBigDecimalOrNull() ?: return null
        return AmountParsing.toMinor(value, RM_DECIMALS)?.takeIf { it > 0 }
    }

    /**
     * The generic words from PRD §8.2. Both kinds present, or wording that says the money has not
     * moved, means the direction is unclear.
     */
    private fun genericDirection(text: String): TxType? {
        if (NOT_MOVED.any { it.containsMatchIn(text) } || SENT_TO_PERSON.containsMatchIn(text)) return null
        val out = OUT_WORDS.containsMatchIn(text)
        val into = IN_WORDS.containsMatchIn(text)
        return when {
            out && !into -> TxType.EXPENSE
            into && !out -> TxType.INCOME
            else -> null
        }
    }

    private fun genericMerchant(text: String): String? =
        MERCHANT.find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.take(ProviderRule.MAX_TITLE)

    private companion object {
        const val RM_DECIMALS = 2

        /** `RM 12.50`, `RM12.50`, `RM 1,240`. Not preceded by a letter, so "FARM 5" is not an amount. */
        val AMOUNT = Regex("""(?<![A-Za-z])RM\s?(\d[\d,]*(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE)

        val OUT_WORDS = Regex(
            """\b(?:paid|sent|spent|deducted|successful\s+payment)\b|\bpayment\b[^\n]{0,60}?\bsucc(?:ess(?:ful)?|eeded)\b""",
            RegexOption.IGNORE_CASE,
        )
        val IN_WORDS = Regex("""\b(?:received|refund(?:ed)?|credited|incoming)\b""", RegexOption.IGNORE_CASE)

        /** "Ali sent you RM20" is money coming in, although "sent" is a money-out word. */
        val SENT_TO_PERSON = Regex("""\bsent\s+(?:to\s+)?(?:you|your)\b""", RegexOption.IGNORE_CASE)

        val NOISE = listOf(
            """\bto\s+(?:be\s+)?approved?\b""",
            """\bT\s?&\s?Cs?\b""",
            """\bterms\s+(?:and|&)\s+conditions\b""",
            """\bexclusive\s+deals?\b""",
        ).map { Regex(it, RegexOption.IGNORE_CASE) }

        /** Failed or turned down, or "was not successful", "couldn't be processed". */
        val FAILED = listOf(
            """\b(?:unsuccessful(?:ly)?|failed|declined|rejected|cancell?ed)\b""",
            """(?:\bnot|n['’]t)\s+(?:(?:be|been|yet)\s+)*(?:successful|paid|sent|deducted|received|credited|processed|completed)\b""",
        ).map { Regex(it, RegexOption.IGNORE_CASE) }

        /**
         * Wording for money that has not moved. A real payment caught here only waits in Needs review,
         * while a miss changes the balance, so these lean towards catching. Provider rules skip them:
         * each matches one exact wording, and Maybank's own text ends "Did not perform this…".
         */
        val NOT_MOVED = FAILED + listOf(
            // An approval prompt comes before the payment.
            """\bto\s+(?:be\s+)?approved?\b""",
            // Someone asking for money.
            """\b(?:payment|money)\s+request\b|\brequest(?:ed|ing|s)\b""",
            // Still to come.
            """\bwill\b|\b(?:pending|scheduled|upcoming|due)\b""",
            // Offers: "Get RM5…", "win up to RM100".
            """\b(?:get|earn|win|enjoy|claim|redeem)\b[^\n]{0,30}?\bRM\s?\d""",
        ).map { Regex(it, RegexOption.IGNORE_CASE) }

        /** "to Kedai A.", "at Kedai A,", "from Ali on 8 Dec". Never "your account". */
        val MERCHANT = Regex(
            """\b(?:to|at|from)\s+(?!(?:your|my|the|an?)\b)([^.,\n]{2,80}?)\s*(?:[.,\n]|\s+(?:on|via|ref|using|with)\b|$)""",
            RegexOption.IGNORE_CASE,
        )
    }
}
