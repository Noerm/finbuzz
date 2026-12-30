package com.normans.financetracker.account

import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.domain.AccountType
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Balance math (Requirement 70, design.md "Balance math"). Pure Kotlin: no Android imports, no
 * `Float` or `Double`. The SQL in `AccountDao.flows()` and [BalanceMath.flow] state the same rule;
 * a Room test checks that they agree.
 */

/** Money into and out of one account since its anchor, in minor units. Both are sums of positive amounts. */
data class AccountFlow(val inMinor: Long, val outMinor: Long) {
    companion object {
        val ZERO = AccountFlow(0, 0)
    }
}

/** How a ledger row moves money. Mirrors `TxType`; `TRANSFER` joins that enum in task 8.1. */
enum class LineKind { INCOME, EXPENSE, TRANSFER }

/**
 * The columns of one ledger row that decide a balance. [transferAccountId] also carries a loan
 * instalment, which is an [LineKind.EXPENSE] with a destination.
 */
data class LedgerLine(
    val kind: LineKind,
    val amountMinor: Long,
    val accountId: String?,
    val transferAccountId: String? = null,
    val historyOnly: Boolean = false,
    val transferHistoryOnly: Boolean = false,
    /** Source is a statement import: no time of day, compared by date. */
    val isImport: Boolean = false,
    val occurredAt: Instant,
    val localDate: LocalDate,
    /** A Balance Adjustment entry: it records a change of anchor and never moves a balance (Requirement 71). */
    val isAdjustment: Boolean = false,
)

object BalanceMath {
    /**
     * Whether a row is after the anchor. A row exactly at [balanceAsOf] is not (strict `>`). A
     * statement row is stored at 00:00, so it is compared by date: one dated on [asOfDate] counts,
     * one dated the day before does not.
     */
    fun isAfterAnchor(
        isImport: Boolean,
        occurredAt: Instant,
        localDate: LocalDate,
        balanceAsOf: Instant,
        asOfDate: LocalDate,
    ): Boolean = if (isImport) !localDate.isBefore(asOfDate) else occurredAt.isAfter(balanceAsOf)

    /**
     * In and out for [accountId] over [lines], skipping history-only sides, rows not after the anchor,
     * and Balance Adjustment entries.
     */
    fun flow(
        accountId: String,
        balanceAsOf: Instant,
        asOfDate: LocalDate,
        lines: List<LedgerLine>,
    ): AccountFlow {
        var inMinor = 0L
        var outMinor = 0L
        for (l in lines) {
            if (l.isAdjustment) continue
            if (!isAfterAnchor(l.isImport, l.occurredAt, l.localDate, balanceAsOf, asOfDate)) continue
            val fromThis = l.accountId == accountId && !l.historyOnly
            val toThis = l.transferAccountId == accountId && !l.transferHistoryOnly
            if ((fromThis && l.kind == LineKind.INCOME) || toThis) inMinor += l.amountMinor
            if (fromThis && l.kind != LineKind.INCOME) outMinor += l.amountMinor
        }
        return AccountFlow(inMinor, outMinor)
    }
}

/** The fields of an account that the math reads. `AccountEntity.terms()` builds one. */
data class AccountTerms(
    val type: AccountType,
    val anchorMinor: Long,
    val creditLimitMinor: Long? = null,
    val principalMinor: Long? = null,
    val statementDate: LocalDate? = null,
)

/**
 * Everything an account screen shows, already computed. Fields that do not apply to the family are null:
 * [balanceMinor] is set for an asset account only, [outstandingMinor] for a debt account only,
 * [creditLimitMinor], [availableCreditMinor] and [utilizationPercent] for credit card and BNPL only,
 * [paidOffPercent] for a loan with a principal only, [nextStatementDate] for a debt account with a
 * statement date only.
 */
data class AccountBalance(
    val family: AccountFamily,
    val balanceMinor: Long?,
    val outstandingMinor: Long?,
    val creditLimitMinor: Long?,
    /** Limit minus outstanding. Negative when over the limit. */
    val availableCreditMinor: Long?,
    /** Outstanding over limit, whole percent (half up), never below 0. Above 100 when over the limit. */
    val utilizationPercent: Int?,
    /** (principal − outstanding) ÷ principal, rounded down, limited to 0–100. */
    val paidOffPercent: Int?,
    val nextStatementDate: LocalDate?,
)

object AccountBalances {
    /** asset: anchor + in − out. debt: anchor + out − in (Requirement 70.2, 70.3). */
    fun compute(terms: AccountTerms, flow: AccountFlow?, today: LocalDate): AccountBalance {
        val f = flow ?: AccountFlow.ZERO
        val family = terms.type.family
        if (family == AccountFamily.ASSET) {
            return AccountBalance(
                family = family,
                balanceMinor = terms.anchorMinor + f.inMinor - f.outMinor,
                outstandingMinor = null,
                creditLimitMinor = null,
                availableCreditMinor = null,
                utilizationPercent = null,
                paidOffPercent = null,
                nextStatementDate = null,
            )
        }
        val outstanding = terms.anchorMinor + f.outMinor - f.inMinor
        val limit = terms.creditLimitMinor?.takeIf { family == AccountFamily.REVOLVING && it > 0 }
        val principal = terms.principalMinor?.takeIf { family == AccountFamily.LOAN && it > 0 }
        return AccountBalance(
            family = family,
            balanceMinor = null,
            outstandingMinor = outstanding,
            creditLimitMinor = limit,
            availableCreditMinor = limit?.let { it - outstanding },
            utilizationPercent = limit?.let { percentHalfUp(outstanding.coerceAtLeast(0), it) },
            paidOffPercent = principal?.let { percentFloor((it - outstanding).coerceAtLeast(0), it).coerceAtMost(100) },
            nextStatementDate = terms.statementDate?.let { StatementDates.next(it, today) },
        )
    }

    /** Whole percent of [part] in [whole], half up. [part] is not negative and [whole] is positive. */
    internal fun percentHalfUp(part: Long, whole: Long): Int =
        ((part * 200 + whole) / (whole * 2)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    internal fun percentFloor(part: Long, whole: Long): Int =
        (part * 100 / whole).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

object StatementDates {
    /**
     * The next statement date on or after [today]. The picked date repeats monthly on its day of
     * month; in a shorter month it falls on that month's last day (Requirement 68.4, 68.5). The picked
     * day is kept, so a 31st returns to the 31st after February.
     */
    fun next(picked: LocalDate, today: LocalDate): LocalDate {
        val day = picked.dayOfMonth
        fun inMonth(m: YearMonth): LocalDate = m.atDay(minOf(day, m.lengthOfMonth()))
        val thisMonth = YearMonth.from(today)
        val candidate = inMonth(thisMonth)
        return if (candidate.isBefore(today)) inMonth(thisMonth.plusMonths(1)) else candidate
    }
}
