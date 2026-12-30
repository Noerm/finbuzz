package com.normans.financetracker.account

import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.domain.TxType
import java.time.LocalDate

/**
 * The arithmetic of Adjust Balance (Requirement 71). Pure Kotlin: no Android imports, no `Float` or
 * `Double`. A screen shows these numbers and does none of its own.
 */

/** Why an Adjust Balance entry was refused. Nothing is written. */
enum class AdjustError {
    /** The entry is available credit, but the account is not a credit card or BNPL. */
    AVAILABLE_CREDIT_NOT_FOR_TYPE,

    /** The entry is available credit, but the account has no credit limit to count from. */
    CREDIT_LIMIT_MISSING,

    /** A figure would not fit in a `Long`. */
    AMOUNT_OUT_OF_RANGE,
}

/**
 * What Adjust Balance will do, or did. Every figure is in minor units. "Balance" means the balance of an
 * asset account, and "outstanding" the amount owed on a debt account; [family] says which one
 * [computedMinor], [enteredMinor] and [differenceMinor] are.
 */
data class AdjustmentPlan(
    val family: AccountFamily,
    /** What the account shows now. */
    val computedMinor: Long,
    /** What the person entered, as a balance or an outstanding amount (available credit is converted). */
    val enteredMinor: Long,
    /** [enteredMinor] − [computedMinor]. Zero means no adjustment entry is written. */
    val differenceMinor: Long,
    /** Type of the Balance Adjustment entry, or null when [differenceMinor] is zero. */
    val adjustmentType: TxType?,
    /** Amount of the Balance Adjustment entry, always positive; zero when there is none. */
    val adjustmentAmountMinor: Long,
    /** Credit card and BNPL only: the available credit now. */
    val computedAvailableCreditMinor: Long?,
    /** Credit card and BNPL only: the available credit after the adjustment. */
    val enteredAvailableCreditMinor: Long?,
)

sealed interface AdjustPlanResult {
    data class Ready(val plan: AdjustmentPlan) : AdjustPlanResult
    data class Rejected(val error: AdjustError) : AdjustPlanResult
}

object BalanceAdjustment {
    /**
     * Plans an adjustment of an account with [terms] and money [flow] since its anchor. [entry] is the
     * balance, or the outstanding amount, or for a credit card or BNPL the available credit
     * ([OpeningBalance.isAvailableCredit]). [today] only feeds the statement date of the computed balance.
     *
     * The entry is an income for an asset account when the balance goes up, and an expense when it goes
     * down. For a debt account it is an expense when the amount owed goes up, and an income when it
     * goes down.
     */
    fun plan(terms: AccountTerms, flow: AccountFlow?, entry: OpeningBalance, today: LocalDate): AdjustPlanResult {
        val family = terms.type.family
        if (entry.isAvailableCredit) {
            if (family != AccountFamily.REVOLVING) return rejected(AdjustError.AVAILABLE_CREDIT_NOT_FOR_TYPE)
            if ((terms.creditLimitMinor ?: 0L) <= 0L) return rejected(AdjustError.CREDIT_LIMIT_MISSING)
        }
        val shown = AccountBalances.compute(terms, flow, today)
        val computed = shown.balanceMinor ?: shown.outstandingMinor ?: 0L
        return try {
            val limit = terms.creditLimitMinor?.takeIf { family == AccountFamily.REVOLVING && it > 0 }
            val entered = if (entry.isAvailableCredit) Math.subtractExact(limit!!, entry.minor) else entry.minor
            val difference = Math.subtractExact(entered, computed)
            val goesUp = difference > 0
            val type = when {
                difference == 0L -> null
                family == AccountFamily.ASSET -> if (goesUp) TxType.INCOME else TxType.EXPENSE
                else -> if (goesUp) TxType.EXPENSE else TxType.INCOME
            }
            AdjustPlanResult.Ready(
                AdjustmentPlan(
                    family = family,
                    computedMinor = computed,
                    enteredMinor = entered,
                    differenceMinor = difference,
                    adjustmentType = type,
                    adjustmentAmountMinor = if (goesUp) difference else Math.negateExact(difference),
                    computedAvailableCreditMinor = limit?.let { Math.subtractExact(it, computed) },
                    enteredAvailableCreditMinor = limit?.let { Math.subtractExact(it, entered) },
                ),
            )
        } catch (e: ArithmeticException) {
            rejected(AdjustError.AMOUNT_OUT_OF_RANGE)
        }
    }

    private fun rejected(error: AdjustError) = AdjustPlanResult.Rejected(error)
}
