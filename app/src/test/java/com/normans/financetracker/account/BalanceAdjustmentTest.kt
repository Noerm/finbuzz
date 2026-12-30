package com.normans.financetracker.account

import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** The arithmetic of Adjust Balance (Requirement 71). Plain JVM, invented data. */
class BalanceAdjustmentTest {
    private val today = LocalDate.of(2026, 12, 9)

    private fun plan(terms: AccountTerms, flow: AccountFlow?, entry: OpeningBalance): AdjustmentPlan =
        (BalanceAdjustment.plan(terms, flow, entry, today) as AdjustPlanResult.Ready).plan

    private fun rejected(terms: AccountTerms, entry: OpeningBalance): AdjustError =
        (BalanceAdjustment.plan(terms, null, entry, today) as AdjustPlanResult.Rejected).error

    private val savings = AccountTerms(AccountType.SAVINGS, 100_000)
    private val card = AccountTerms(AccountType.CREDIT_CARD, 180_000, creditLimitMinor = 500_000)
    private val loan = AccountTerms(AccountType.LOAN, 2_000_000, principalMinor = 3_000_000)

    @Test fun anAssetBalanceThatGoesUpIsAnIncomeOfTheDifference() {
        val p = plan(savings, AccountFlow(inMinor = 0, outMinor = 4_000), OpeningBalance(120_000))
        assertEquals(AccountFamily.ASSET, p.family)
        assertEquals(96_000L, p.computedMinor)
        assertEquals(120_000L, p.enteredMinor)
        assertEquals(24_000L, p.differenceMinor)
        assertEquals(TxType.INCOME, p.adjustmentType)
        assertEquals(24_000L, p.adjustmentAmountMinor)
        assertNull(p.computedAvailableCreditMinor)
        assertNull(p.enteredAvailableCreditMinor)
    }

    @Test fun anAssetBalanceThatGoesDownIsAnExpenseOfTheDifference() {
        val p = plan(savings, null, OpeningBalance(-2_500))
        assertEquals(-102_500L, p.differenceMinor)
        assertEquals(TxType.EXPENSE, p.adjustmentType)
        assertEquals(102_500L, p.adjustmentAmountMinor)
    }

    @Test fun anEqualValueMeansNoEntry() {
        val p = plan(savings, null, OpeningBalance(100_000))
        assertEquals(0L, p.differenceMinor)
        assertNull(p.adjustmentType)
        assertEquals(0L, p.adjustmentAmountMinor)
    }

    @Test fun moreOwedOnADebtIsAnExpenseAndLessOwedIsAnIncome() {
        val up = plan(loan, AccountFlow(0, 0), OpeningBalance(2_050_000))
        assertEquals(AccountFamily.LOAN, up.family)
        assertEquals(TxType.EXPENSE, up.adjustmentType)
        assertEquals(50_000L, up.adjustmentAmountMinor)
        val down = plan(loan, AccountFlow(inMinor = 85_000, outMinor = 0), OpeningBalance(1_900_000))
        assertEquals(1_915_000L, down.computedMinor)
        assertEquals(-15_000L, down.differenceMinor)
        assertEquals(TxType.INCOME, down.adjustmentType)
        assertEquals(15_000L, down.adjustmentAmountMinor)
    }

    @Test fun availableCreditIsTurnedIntoOutstandingAndBothAreReported() {
        val p = plan(card, null, OpeningBalance(250_000, isAvailableCredit = true))
        assertEquals(180_000L, p.computedMinor)
        assertEquals(250_000L, p.enteredMinor)
        assertEquals(70_000L, p.differenceMinor)
        assertEquals(TxType.EXPENSE, p.adjustmentType)
        assertEquals(320_000L, p.computedAvailableCreditMinor)
        assertEquals(250_000L, p.enteredAvailableCreditMinor)
    }

    @Test fun outstandingOnACardCanBeEnteredDirectlyToo() {
        val p = plan(card, null, OpeningBalance(100_000))
        assertEquals(-80_000L, p.differenceMinor)
        assertEquals(TxType.INCOME, p.adjustmentType)
        assertEquals(400_000L, p.enteredAvailableCreditMinor)
    }

    @Test fun availableCreditNeedsARevolvingAccountWithALimit() {
        assertEquals(AdjustError.AVAILABLE_CREDIT_NOT_FOR_TYPE, rejected(savings, OpeningBalance(1, true)))
        assertEquals(AdjustError.AVAILABLE_CREDIT_NOT_FOR_TYPE, rejected(loan, OpeningBalance(1, true)))
        assertEquals(
            AdjustError.CREDIT_LIMIT_MISSING,
            rejected(AccountTerms(AccountType.BNPL, 0), OpeningBalance(1, true)),
        )
    }

    @Test fun aFigureThatDoesNotFitIsRefusedNotWrapped() {
        assertEquals(AdjustError.AMOUNT_OUT_OF_RANGE, rejected(savings, OpeningBalance(Long.MIN_VALUE)))
        assertEquals(AdjustError.AMOUNT_OUT_OF_RANGE, rejected(card, OpeningBalance(Long.MIN_VALUE, isAvailableCredit = true)))
    }

    @Test fun anAdjustmentLineNeverMovesTheMathEvenAfterTheAnchor() {
        val asOf = Instant.parse("2026-12-09T03:43:00Z")
        val line = LedgerLine(
            LineKind.EXPENSE, 999, "A", null, false, false, false,
            asOf.plusSeconds(3_600), today, isAdjustment = true,
        )
        assertEquals(AccountFlow.ZERO, BalanceMath.flow("A", asOf, today, listOf(line)))
        assertEquals(AccountFlow(0, 999), BalanceMath.flow("A", asOf, today, listOf(line.copy(isAdjustment = false))))
    }
}
