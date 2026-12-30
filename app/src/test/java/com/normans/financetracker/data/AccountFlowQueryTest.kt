package com.normans.financetracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.account.AccountFlow
import com.normans.financetracker.account.BalanceMath
import com.normans.financetracker.account.LedgerLine
import com.normans.financetracker.account.LineKind
import com.normans.financetracker.data.db.AccountEntity
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate

/** The aggregate query of Requirement 70, checked against `BalanceMath.flow` on the same rows. */
@RunWith(AndroidJUnit4::class)
class AccountFlowQueryTest {
    private val t = TestDb()
    private val asOf: Instant = Instant.parse("2026-12-09T03:43:00Z")
    private val asOfDate: LocalDate = LocalDate.of(2026, 12, 9)
    private val lines = mutableListOf<LedgerLine>()
    private var next = 0

    @After fun close() = t.close()

    private suspend fun account(id: String, type: AccountType, anchor: Long, asOfAt: Instant = asOf, date: LocalDate = asOfDate) =
        t.db.accounts().insert(
            AccountEntity(
                id = id, name = id, type = type, provider = "Test", anchorMinor = anchor,
                balanceAsOf = asOfAt, asOfDate = date, createdAt = asOfAt, updatedAt = asOfAt,
            ),
        )

    private suspend fun put(
        kind: LineKind,
        amount: Long,
        account: String?,
        to: String? = null,
        at: Instant = asOf.plusSeconds(3_600),
        date: LocalDate = asOfDate,
        isImport: Boolean = false,
        historyOnly: Boolean = false,
        transferHistoryOnly: Boolean = false,
    ) {
        val id = "tx${next++}"
        t.db.transactions().insert(
            TransactionEntity(
                id = id, type = if (kind == LineKind.INCOME) TxType.INCOME else TxType.EXPENSE,
                amountMinor = amount, currencyCode = "MYR", title = "Row", categoryId = null, note = null,
                occurredAt = at, utcOffsetMinutes = 480, localDate = date,
                source = if (isImport) TxSource.IMPORT else TxSource.MANUAL,
                importBatchId = null, sourceHash = null, sourceApp = null, notificationKey = null,
                createdAt = at, updatedAt = at, accountId = account, transferAccountId = to,
                historyOnly = historyOnly, transferHistoryOnly = transferHistoryOnly,
            ),
        )
        // TxType.TRANSFER arrives in task 8.1; the query reads the stored word.
        if (kind == LineKind.TRANSFER) {
            t.db.openHelper.writableDatabase.execSQL("UPDATE transactions SET type = 'transfer' WHERE id = ?", arrayOf(id))
        }
        lines += LedgerLine(kind, amount, account, to, historyOnly, transferHistoryOnly, isImport, at, date)
    }

    private suspend fun flows() = t.db.accounts().flows().first().associate { it.accountId to it.toFlow() }

    @Test fun anAccountWithNoRowsGetsZeros() = runTest {
        account("SAV", AccountType.SAVINGS, 100_000)
        assertEquals(mapOf("SAV" to AccountFlow.ZERO), flows())
    }

    @Test fun matchesTheMathOnEveryEdgeAtOnce() = runTest {
        account("SAV", AccountType.SAVINGS, 500_000)
        account("CARD", AccountType.CREDIT_CARD, 60_000)
        account("LOAN", AccountType.LOAN, 2_000_000)
        val midnightOnAnchorDate = Instant.parse("2026-12-08T16:00:00Z")
        val midnightDayBefore = Instant.parse("2026-12-07T16:00:00Z")

        put(LineKind.INCOME, 5_000, "SAV")
        put(LineKind.EXPENSE, 1_200, "SAV")
        put(LineKind.INCOME, 9_999, "SAV", at = asOf) // exactly at the anchor: no
        put(LineKind.EXPENSE, 8_888, "SAV", at = asOf.minusSeconds(1)) // before: no
        put(LineKind.EXPENSE, 4_500, "SAV", at = midnightOnAnchorDate, date = asOfDate, isImport = true) // on the date: yes
        put(LineKind.EXPENSE, 7_777, "SAV", at = midnightDayBefore, date = asOfDate.minusDays(1), isImport = true) // day before: no
        put(LineKind.TRANSFER, 20_000, "SAV", "CARD") // asset to debt
        put(LineKind.EXPENSE, 85_000, "SAV", "LOAN") // loan instalment
        put(LineKind.TRANSFER, 3_000, "SAV", "CARD", historyOnly = true) // card side only
        put(LineKind.TRANSFER, 2_000, "SAV", "CARD", transferHistoryOnly = true) // savings side only
        put(LineKind.EXPENSE, 6_500, "CARD") // a purchase on the card
        put(LineKind.INCOME, 700, "SAV", historyOnly = true) // skipped
        put(LineKind.EXPENSE, 55, null) // unassigned

        val got = flows()
        for (id in listOf("SAV", "CARD", "LOAN")) {
            assertEquals(id, BalanceMath.flow(id, asOf, asOfDate, lines), got.getValue(id))
        }
        // Spot values, so the comparison cannot pass with both sides wrong in the same way.
        assertEquals(AccountFlow(5_000, 1_200 + 4_500 + 20_000 + 85_000 + 2_000), got.getValue("SAV"))
        assertEquals(AccountFlow(20_000 + 3_000, 6_500), got.getValue("CARD"))
        assertEquals(AccountFlow(85_000, 0), got.getValue("LOAN"))
    }

    @Test fun eachAccountUsesItsOwnAnchor() = runTest {
        val later = asOf.plusSeconds(7_200)
        account("OLD", AccountType.CASH, 0)
        account("NEW", AccountType.CASH, 0, asOfAt = later, date = asOfDate)
        put(LineKind.EXPENSE, 100, "OLD") // 1 h after OLD's anchor, 1 h before NEW's
        put(LineKind.EXPENSE, 100, "NEW")
        val got = flows()
        assertEquals(AccountFlow(0, 100), got.getValue("OLD"))
        assertEquals(AccountFlow.ZERO, got.getValue("NEW"))
    }

    @Test fun aChangeToATransactionIsObserved() = runTest {
        account("SAV", AccountType.SAVINGS, 0)
        put(LineKind.EXPENSE, 100, "SAV")
        assertEquals(AccountFlow(0, 100), flows().getValue("SAV"))
        t.db.transactions().delete("tx0")
        assertEquals(AccountFlow.ZERO, flows().getValue("SAV"))
    }
}
