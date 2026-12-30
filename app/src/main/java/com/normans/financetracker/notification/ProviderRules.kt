package com.normans.financetracker.notification

import com.normans.financetracker.domain.TxType

/**
 * One provider's wording, as data. A rule matches the notification text (title and body) and says
 * which way the money moved and, optionally, who it moved to. Rules match on text only: the person's
 * app selection is the package gate, so a provider's package name is never hardcoded. [packages]
 * exists for a provider that needs it and is empty (any selected app) by default.
 *
 * [titleTemplate] fills `{1}`, `{2}`… from the pattern's capture groups. A null template, or a blank
 * result, falls back to the generic merchant guess and then the payment app's name.
 */
data class ProviderRule(
    val name: String,
    val pattern: Regex,
    val type: TxType,
    val titleTemplate: String? = null,
    val packages: Set<String> = emptySet(),
) {
    fun appliesTo(packageName: String) = packages.isEmpty() || packageName in packages

    fun titleFor(match: MatchResult): String? {
        val template = titleTemplate ?: return null
        var title = template
        match.groupValues.forEachIndexed { index, value ->
            if (index > 0) title = title.replace("{$index}", value.trim())
        }
        return title.trim().takeIf { it.isNotEmpty() && !it.contains('{') }?.take(MAX_TITLE)
    }

    companion object {
        const val MAX_TITLE = 80
    }
}

/**
 * The ordered registry; the first matching rule wins. Adding a provider means adding an entry here
 * (or passing a different list to [NotificationParser]); the parser and the service do not change.
 */
object ProviderRegistry {
    private const val APOS = """['’]"""
    private const val RM_AMOUNT = """RM\s?\d[\d,]*(?:\.\d+)?"""

    /** Case-insensitive head only, so the name-end pattern can still tell "Did" from "ALI". */
    private const val TRANSFER = """(?i:\byou${APOS}ve\s+transferred\s+$RM_AMOUNT\s+to\s+)"""

    /** Where a counterparty name stops: a REF label, a new sentence, or the end of the text. */
    private const val NAME_END = """(?:\.?\s+REF\b|\.\s+\p{Lu}\p{Ll}|\.?\s*$|\.?\s*\n)"""

    /** Maybank's money-in wording, whose title can read "Money Sent". */
    private val moneyIn = ProviderRule(
        name = "money received",
        pattern = Regex(
            """(?i:\byou(?:${APOS}ve|\s+have)\s+(?:just\s+)?received\s+$RM_AMOUNT\s+from\s+)(.+?)(?:\s+on\s+\d|$NAME_END)""",
        ),
        type = TxType.INCOME,
        titleTemplate = "{1}",
    )

    /** First parser set (design.md, "Slice 3 handoff"): the two transfer wordings from the samples. */
    private val transferOut = listOf(
        ProviderRule(
            name = "transfer to own account",
            pattern = Regex("""${TRANSFER}(?i:your\s+own\s+account\s+ending\s+)(\d+)"""),
            type = TxType.EXPENSE,
            titleTemplate = "Own account ending {1}",
        ),
        ProviderRule(
            name = "transfer to counterparty",
            pattern = Regex("""$TRANSFER(.+?)$NAME_END"""),
            type = TxType.EXPENSE,
            titleTemplate = "{1}",
        ),
    )

    val rules: List<ProviderRule> = transferOut + moneyIn
}
