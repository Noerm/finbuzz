package com.normans.financetracker.account

import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.domain.AccountType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** Balance math (Requirement 70). Plain JVM, invented data. */
class BalanceMathTest {
    // The anchor: Wed 9 Dec 2026, 11:43 in Kuala Lumpur (UTC+8).
    private val asOf: Instant = Instant.parse("2026-12-09T03:43:00Z")
    private val asOfDate: LocalDate = LocalDate.of(2026, 12, 9)
    private val today: LocalDate = LocalDate.of(2026, 12, 20)

    private fun line(
        kind: LineKind,
        amount: Long,
        account: String? = "A",
        to: String? = null,
        at: Instant = asOf.plusSeconds(3_600),
        date: LocalDate = asOfDate,
        isImport: Boolean = false,
        historyOnly: Boolean = false,
        transferHistoryOnly: Boolean = false,
    ) = LedgerLine(kind, amount, account, to, historyOnly, transferHistoryOnly, isImport, at, date)

    private fun flowOf(id: String, vararg lines: LedgerLine) = BalanceMath.flow(id, asOf, asOfDate, lines.toList())

    private fun terms(
        type: AccountType,
        anchor: Long,
        limit: Long? = null,
        principal: Long? = null,
        statement: LocalDate? = null,
    ) = AccountTerms(type, anchor, limit, principal, statement)

    private fun compute(t: AccountTerms, flow: AccountFlow?) = AccountBalances.compute(t, flow, today)

    // ---- families ----

    @Test fun everyAssetTypeIsAnchorPlusInMinusOut() {
        val flow = flowOf("A", line(LineKind.INCOME, 5_000), line(LineKind.EXPENSE, 1_200))
        assertEquals(AccountFlow(5_000, 1_200), flow)
        for (type in AccountType.entries.filter { it.family == AccountFamily.ASSET }) {
            val b = compute(terms(type, 100_000), flow)
            assertEquals("$type", 103_800L, b.balanceMinor)
            assertNull("$type", b.outstandingMinor)
            assertNull("$type", b.availableCreditMinor)
            assertNull("$type", b.utilizationPercent)
            assertNull("$type", b.paidOffPercent)
            assertNull("$type", b.nextStatementDate)
        }
    }

    @Test fun revolvingIsAnchorPlusOutMinusIn() {
        val flow = flowOf("A", line(LineKind.EXPENSE, 30_000), line(LineKind.INCOME, 10_000))
        for (type in listOf(AccountType.CREDIT_CARD, AccountType.BNPL)) {
            val b = compute(terms(type, 50_000, limit = 200_000), flow)
            assertEquals("$type", 70_000L, b.outstandingMinor)
            assertNull("$type", b.balanceMinor)
            assertEquals("$type", 130_000L, b.availableCreditMinor)
            assertEquals("$type", 35, b.utilizationPercent)
            assertNull("$type", b.paidOffPercent)
        }
    }

    @Test fun loanIsAnchorPlusOutMinusInWithoutCreditFields() {
        val b = compute(
            terms(AccountType.LOAN, 800_000, limit = 999, principal = 1_000_000),
            AccountFlow(inMinor = 50_000, outMinor = 0),
        )
        assertEquals(750_000L, b.outstandingMinor)
        assertNull(b.balanceMinor)
        assertNull("a loan has no credit limit", b.creditLimitMinor)
        assertNull(b.availableCreditMinor)
        assertNull(b.utilizationPercent)
        assertEquals(25, b.paidOffPercent)
    }

    @Test fun noFlowMeansTheAnchor() {
        assertEquals(42_000L, compute(terms(AccountType.CASH, 42_000), null).balanceMinor)
        assertEquals(9_000L, compute(terms(AccountType.LOAN, 9_000), AccountFlow.ZERO).outstandingMinor)
    }

    @Test fun rowsOfOtherAccountsAreIgnored() {
        val f = flowOf("A", line(LineKind.EXPENSE, 700, account = "B"), line(LineKind.INCOME, 900, account = null))
        assertEquals(AccountFlow.ZERO, f)
    }

    // ---- anchor edges ----

    @Test fun rowExactlyAtBalanceAsOfDoesNotCount() {
        val f = flowOf(
            "A",
            line(LineKind.INCOME, 5_000, at = asOf),
            line(LineKind.EXPENSE, 300, at = asOf),
        )
        assertEquals(AccountFlow.ZERO, f)
    }

    @Test fun rowOneMillisecondAfterTheAnchorCounts() {
        assertEquals(AccountFlow(0, 300), flowOf("A", line(LineKind.EXPENSE, 300, at = asOf.plusMillis(1))))
    }

    @Test fun rowBeforeTheAnchorDoesNotCount() {
        assertEquals(AccountFlow.ZERO, flowOf("A", line(LineKind.EXPENSE, 300, at = asOf.minusMillis(1))))
    }

    @Test fun statementRowDatedOnTheAnchorDateCountsWhateverItsMidnightTime() {
        // Stored at 00:00 local, which is before the 11:43 anchor instant.
        val midnight = Instant.parse("2026-12-08T16:00:00Z")
        assertEquals(
            AccountFlow(0, 4_500),
            flowOf("A", line(LineKind.EXPENSE, 4_500, at = midnight, date = asOfDate, isImport = true)),
        )
    }

    @Test fun statementRowDatedTheDayBeforeDoesNotCount() {
        val midnight = Instant.parse("2026-12-07T16:00:00Z")
        assertEquals(
            AccountFlow.ZERO,
            flowOf("A", line(LineKind.EXPENSE, 4_500, at = midnight, date = asOfDate.minusDays(1), isImport = true)),
        )
    }

    @Test fun statementRowAfterTheAnchorDateCounts() {
        val midnight = Instant.parse("2026-12-09T16:00:00Z")
        assertEquals(
            AccountFlow(2_000, 0),
            flowOf("A", line(LineKind.INCOME, 2_000, at = midnight, date = asOfDate.plusDays(1), isImport = true)),
        )
    }

    @Test fun aManualRowOnTheAnchorDateBeforeTheAnchorTimeDoesNotCount() {
        // Only imports are compared by date; a manual or captured row uses its time.
        val morning = Instant.parse("2026-12-09T01:00:00Z")
        assertEquals(AccountFlow.ZERO, flowOf("A", line(LineKind.EXPENSE, 100, at = morning, date = asOfDate)))
    }

    // ---- history only ----

    @Test fun historyOnlyOnTheSourceSideSkipsOnlyTheSource() {
        val t = line(LineKind.TRANSFER, 10_000, account = "A", to = "B", historyOnly = true)
        assertEquals(AccountFlow.ZERO, flowOf("A", t))
        assertEquals(AccountFlow(10_000, 0), flowOf("B", t))
    }

    @Test fun transferHistoryOnlyOnTheDestinationSideSkipsOnlyTheDestination() {
        val t = line(LineKind.TRANSFER, 10_000, account = "A", to = "B", transferHistoryOnly = true)
        assertEquals(AccountFlow(0, 10_000), flowOf("A", t))
        assertEquals(AccountFlow.ZERO, flowOf("B", t))
    }

    @Test fun historyOnlyOnIncomeAndExpenseRowsSkipsThem() {
        assertEquals(AccountFlow.ZERO, flowOf("A", line(LineKind.INCOME, 800, historyOnly = true)))
        assertEquals(AccountFlow.ZERO, flowOf("A", line(LineKind.EXPENSE, 800, historyOnly = true)))
    }

    @Test fun historyOnlyDoesNotSkipTheOtherFlag() {
        // The source flag has no effect on the destination, and the other way round.
        val t = line(LineKind.TRANSFER, 5_000, account = "A", to = "B", historyOnly = true, transferHistoryOnly = true)
        assertEquals(AccountFlow.ZERO, flowOf("A", t))
        assertEquals(AccountFlow.ZERO, flowOf("B", t))
    }

    // ---- transfers and instalments ----

    @Test fun transferFromAssetToDebtLowersBothTheBalanceAndTheOutstanding() {
        val pay = line(LineKind.TRANSFER, 20_000, account = "SAV", to = "CARD")
        val savings = compute(terms(AccountType.SAVINGS, 100_000), flowOf("SAV", pay))
        val card = compute(terms(AccountType.CREDIT_CARD, 60_000, limit = 300_000), flowOf("CARD", pay))
        assertEquals(80_000L, savings.balanceMinor)
        assertEquals(40_000L, card.outstandingMinor)
        assertEquals(260_000L, card.availableCreditMinor)
    }

    @Test fun transferFromDebtToAssetRaisesBoth() {
        // A cash advance: the card owes more and the wallet holds more.
        val adv = line(LineKind.TRANSFER, 15_000, account = "CARD", to = "WAL")
        assertEquals(75_000L, compute(terms(AccountType.CREDIT_CARD, 60_000, limit = 300_000), flowOf("CARD", adv)).outstandingMinor)
        assertEquals(25_000L, compute(terms(AccountType.E_WALLET, 10_000), flowOf("WAL", adv)).balanceMinor)
    }

    @Test fun transferBetweenTwoAssetsMovesMoneyWithoutChangingTheTotal() {
        val t = line(LineKind.TRANSFER, 12_000, account = "SAV", to = "CASH")
        val sav = compute(terms(AccountType.SAVINGS, 50_000), flowOf("SAV", t)).balanceMinor!!
        val cash = compute(terms(AccountType.CASH, 1_000), flowOf("CASH", t)).balanceMinor!!
        assertEquals(38_000L, sav)
        assertEquals(13_000L, cash)
        assertEquals(51_000L, sav + cash)
    }

    @Test fun loanInstalmentIsAnExpenseWithADestination() {
        val instalment = line(LineKind.EXPENSE, 85_000, account = "SAV", to = "LOAN")
        val savings = compute(terms(AccountType.SAVINGS, 500_000), flowOf("SAV", instalment))
        val loan = compute(
            terms(AccountType.LOAN, 2_000_000, principal = 2_500_000),
            flowOf("LOAN", instalment),
        )
        assertEquals(415_000L, savings.balanceMinor)
        assertEquals(1_915_000L, loan.outstandingMinor)
        assertEquals(23, loan.paidOffPercent) // 585_000 / 2_500_000 = 23.4%
    }

    @Test fun loanInstalmentWithTheLoanSideHistoryOnlyLeavesTheLoanAlone() {
        val instalment = line(LineKind.EXPENSE, 85_000, account = "SAV", to = "LOAN", transferHistoryOnly = true)
        assertEquals(AccountFlow(0, 85_000), flowOf("SAV", instalment))
        assertEquals(AccountFlow.ZERO, flowOf("LOAN", instalment))
    }

    // ---- negative amounts ----

    @Test fun anAssetBalanceCanBeNegative() {
        val b = compute(terms(AccountType.CURRENT, 1_000), flowOf("A", line(LineKind.EXPENSE, 5_000)))
        assertEquals(-4_000L, b.balanceMinor)
    }

    @Test fun aNegativeAnchorOnAnAssetIsKept() {
        assertEquals(-2_500L, compute(terms(AccountType.CASH, -2_500), null).balanceMinor)
    }

    @Test fun aNegativeOutstandingMeansOverpaid() {
        val b = compute(
            terms(AccountType.CREDIT_CARD, 2_000, limit = 100_000),
            flowOf("A", line(LineKind.INCOME, 5_000)),
        )
        assertEquals(-3_000L, b.outstandingMinor)
        assertEquals(103_000L, b.availableCreditMinor)
        assertEquals("never below 0%", 0, b.utilizationPercent)
    }

    @Test fun aNegativeOutstandingOnALoanIsPaidOffInFull() {
        val b = compute(terms(AccountType.LOAN, 1_000, principal = 500_000), flowOf("A", line(LineKind.INCOME, 4_000)))
        assertEquals(-3_000L, b.outstandingMinor)
        assertEquals(100, b.paidOffPercent)
    }

    // ---- percentages ----

    @Test fun utilizationRoundsHalfUp() {
        fun pct(outstanding: Long, limit: Long) =
            compute(terms(AccountType.CREDIT_CARD, outstanding, limit = limit), null).utilizationPercent
        assertEquals(33, pct(1, 3))
        assertEquals(67, pct(2, 3))
        assertEquals(1, pct(5, 1_000)) // 0.5% rounds up
        assertEquals(0, pct(4, 1_000))
        assertEquals(0, pct(0, 1_000))
        assertEquals(100, pct(1_000, 1_000))
    }

    @Test fun utilizationAbove100WhenOverTheLimit() {
        val b = compute(terms(AccountType.CREDIT_CARD, 150_000, limit = 100_000), null)
        assertEquals(150, b.utilizationPercent)
        assertEquals(-50_000L, b.availableCreditMinor)
    }

    @Test fun aRevolvingAccountWithNoPositiveLimitHasNoCreditFields() {
        for (limit in listOf(null, 0L)) {
            val b = compute(terms(AccountType.BNPL, 10_000, limit = limit), null)
            assertNull(b.creditLimitMinor)
            assertNull(b.availableCreditMinor)
            assertNull(b.utilizationPercent)
        }
    }

    @Test fun paidOffRoundsDownAndStaysInRange() {
        fun pct(outstanding: Long, principal: Long?) =
            compute(terms(AccountType.LOAN, outstanding, principal = principal), null).paidOffPercent
        assertEquals(75, pct(250_000, 1_000_000))
        assertEquals(99, pct(1, 1_000_000)) // 99.9999% rounds down
        assertEquals(0, pct(1_000_000, 1_000_000))
        assertEquals(0, pct(1_200_000, 1_000_000)) // owes more than was borrowed
        assertEquals(100, pct(0, 1_000_000))
        assertNull(pct(250_000, null))
        assertNull(pct(250_000, 0))
    }

    @Test fun paidOffAppliesToALoanOnly() {
        assertNull(compute(terms(AccountType.CREDIT_CARD, 100, limit = 1_000, principal = 5_000), null).paidOffPercent)
    }

    // ---- next statement date ----

    @Test fun nextStatementDateIsTodayOnTheStatementDay() {
        val picked = LocalDate.of(2026, 6, 20)
        assertEquals(LocalDate.of(2026, 12, 20), StatementDates.next(picked, LocalDate.of(2026, 12, 20)))
    }

    @Test fun nextStatementDateMovesToNextMonthOnceThePickedDayHasPassed() {
        val picked = LocalDate.of(2026, 6, 15)
        assertEquals(LocalDate.of(2027, 1, 15), StatementDates.next(picked, LocalDate.of(2026, 12, 20)))
        assertEquals(LocalDate.of(2026, 12, 15), StatementDates.next(picked, LocalDate.of(2026, 12, 1)))
    }

    @Test fun aThirtyFirstFallsOnTheLastDayOfShortMonthsAndComesBack() {
        val picked = LocalDate.of(2026, 1, 31)
        assertEquals(LocalDate.of(2026, 2, 28), StatementDates.next(picked, LocalDate.of(2026, 2, 10)))
        assertEquals(LocalDate.of(2028, 2, 29), StatementDates.next(picked, LocalDate.of(2028, 2, 10)))
        assertEquals(LocalDate.of(2026, 3, 31), StatementDates.next(picked, LocalDate.of(2026, 3, 1)))
        assertEquals(LocalDate.of(2026, 4, 30), StatementDates.next(picked, LocalDate.of(2026, 4, 12)))
        // The day after the clamped 28 February: next is 31 March, not 28 March.
        assertEquals(LocalDate.of(2026, 3, 31), StatementDates.next(picked, LocalDate.of(2026, 3, 1)))
    }

    @Test fun aStatementDateOnAccountsIsExposedForDebtAccountsOnly() {
        val picked = LocalDate.of(2026, 3, 5)
        assertEquals(LocalDate.of(2027, 1, 5), compute(terms(AccountType.CREDIT_CARD, 0, limit = 1_000, statement = picked), null).nextStatementDate)
        assertEquals(LocalDate.of(2027, 1, 5), compute(terms(AccountType.LOAN, 0, statement = picked), null).nextStatementDate)
        assertNull(compute(terms(AccountType.SAVINGS, 0, statement = picked), null).nextStatementDate)
        assertNull(compute(terms(AccountType.LOAN, 0), null).nextStatementDate)
    }
}
