package com.normans.financetracker.notification

import com.normans.financetracker.domain.ReviewReason
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.statement.AmountParsing
import java.math.BigDecimal

/** What the parser decided for one notification. Pure data: nothing here touches Android or the disk. */
sealed interface ParseOutcome {
    /** One amount and one direction: write the transaction. A null [title] means "use the app name". */
    data class Clear(val type: TxType, val amountMinor: Long, val title: String?) : ParseOutcome

    /** Anything else goes to Needs review. [amountsMinor] feeds the Save… amount chips. */
    data class NeedsReview(
        val reason: ReviewReason,
        val amountsMinor: List<Long>,
        val guessedType: TxType?,
        val title: String?,
    ) : ParseOutcome
}

/**
 * On-device parsing (PRD §8.2). Only `RM` amounts count, so account endings, REF numbers, and
 * balances in other currencies are never read as amounts. Direction comes from the first matching
 * [ProviderRule], then from the PRD's generic words. A generic word is not trusted when the text also
 * says the money has not moved (failed, requested, still to come, or an offer). Never logs anything.
 */
class NotificationParser(private val rules: List<ProviderRule> = ProviderRegistry.rules) {

    fun parse(packageName: String, title: String?, text: String?): ParseOutcome {
        val combined = listOfNotNull(title, text).joinToString("\n")

        val ruleMatch = rules.asSequence()
            .filter { it.appliesTo(packageName) }
            .mapNotNull { rule -> rule.pattern.find(combined)?.let { rule to it } }
            .firstOrNull()
        val direction = ruleMatch?.first?.type ?: genericDirection(combined)
        val name = ruleMatch?.let { (rule, match) -> rule.titleFor(match) } ?: genericMerchant(combined)

        val found = AMOUNT.findAll(combined).toList()
        val minors = found.mapNotNull { toMinor(it.groupValues[1]) }

        return when {
            found.isEmpty() || (found.size == 1 && minors.isEmpty()) ->
                ParseOutcome.NeedsReview(ReviewReason.NO_AMOUNT, emptyList(), direction, name)
            found.size > 1 ->
                ParseOutcome.NeedsReview(ReviewReason.MULTIPLE_AMOUNTS, minors, direction, name)
            direction == null ->
                ParseOutcome.NeedsReview(ReviewReason.DIRECTION_UNCLEAR, minors, null, name)
            else -> ParseOutcome.Clear(direction, minors.single(), name)
        }
    }

    private fun toMinor(raw: String): Long? {
        val value = raw.replace(",", "").toBigDecimalOrNull() ?: return null
        return AmountParsing.toMinor(value, RM_DECIMALS)?.takeIf { it > 0 }
    }

    /**
     * The generic words from PRD §8.2. Both kinds present, or wording that says the money has not
     * moved, means the direction is unclear.
     */
    private fun genericDirection(text: String): TxType? {
        if (NOT_MOVED.any { it.containsMatchIn(text) }) return null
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

        /**
         * Wording for money that has not moved. A real payment caught here only waits in Needs review,
         * while a miss changes the balance, so these lean towards catching. Provider rules skip them:
         * each matches one exact wording, and Maybank's own text ends "Did not perform this…".
         */
        val NOT_MOVED = listOf(
            // Failed or turned down.
            """\b(?:unsuccessful(?:ly)?|failed|declined|rejected|cancell?ed)\b""",
            // "was not successful", "has not been paid", "couldn't be processed".
            """(?:\bnot|n['’]t)\s+(?:(?:be|been|yet)\s+)*(?:successful|paid|sent|deducted|received|credited|processed|completed)\b""",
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
