package com.normans.financetracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.account.AccountAlias
import com.normans.financetracker.account.AccountForm
import com.normans.financetracker.account.OpeningBalance
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.MatcherKind
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

/** Archive, restore, delete, and delete-and-unassign (Requirement 73). Invented data, fixed clock. */
@RunWith(AndroidJUnit4::class)
class AccountRemovalTest {
    private val t = TestDb()
    private val accounts = AccountRepository(t.db, t.time)
    private val day = LocalDate.of(2026, 12, 9)
    private val later = LocalDate.of(2026, 12, 10)
    private var seq = 0

    @After fun close() = t.close()

    private fun savings(name: String = "Daily") = AccountForm(name, AccountType.SAVINGS, "Maybank")

    private suspend fun addAccount(form: AccountForm = savings(), opening: Long = 100_000): String =
        (accounts.add(form, OpeningBalance(opening)) as AccountSaveResult.Saved).accountId

    private suspend fun stored(id: String) = t.ledger.byId(id)

    private suspend fun ready(id: String) =
        (accounts.previewRemoval(id) as RemovalPreviewResult.Ready).preview

    private suspend fun insertRow(
        accountId: String?,
        transferTo: String? = null,
        date: LocalDate = later,
        amount: Long = 100,
        type: TxType = TxType.EXPENSE,
        source: TxSource = TxSource.MANUAL,
        historyOnly: Boolean = false,
        transferHistoryOnly: Boolean = false,
        adjustment: Boolean = false,
        title: String = "Row",
    ): String {
        val id = "r${seq++}"
        val start = LocalDateTime.of(date, LocalTime.NOON).atZone(t.time.zone())
        t.db.transactions().insert(
            TransactionEntity(
                id = id, type = type, amountMinor = amount, currencyCode = "MYR", title = title,
                categoryId = null, note = null, occurredAt = start.toInstant(), utcOffsetMinutes = 480,
                localDate = date, source = source, importBatchId = null, sourceHash = null,
                sourceApp = null, notificationKey = null, createdAt = t.time.now(), updatedAt = t.time.now(),
                accountId = accountId, transferAccountId = transferTo, isAdjustment = adjustment,
                historyOnly = historyOnly, transferHistoryOnly = transferHistoryOnly,
            ),
        )
        return id
    }

    private suspend fun accountExists(id: String) = t.db.accounts().byId(id) != null

    // ---- 73.3: archive and restore ----

    @Test fun archiveKeepsRowsAndLeavesPickersAndTheDefaultList() = runTest {
        val a = addAccount()
        val row = insertRow(a)
        assertEquals(ArchiveResult.Archived, accounts.archive(a))

        assertTrue(accounts.pickerAccounts().first().isEmpty())
        assertTrue(accounts.observeAccounts().first().isEmpty())
        assertEquals(listOf(a), accounts.observeAccounts(includeArchived = true).first().map { it.account.id })
        assertEquals(a, stored(row)!!.accountId)
        assertEquals(listOf(row), accounts.observeTransactions(a).first().map { it.row.tx.id })
    }

    @Test fun restoreBringsTheAccountBackWithTheSameBalance() = runTest {
        val a = addAccount(opening = 100_000)
        insertRow(a, amount = 4_000)
        accounts.archive(a)
        assertEquals(RestoreResult.Restored, accounts.restore(a))

        assertEquals(listOf(a), accounts.pickerAccounts().first().map { it.id })
        assertEquals(96_000L, accounts.observeAccount(a).first()!!.balance.balanceMinor)
    }

    @Test fun archiveAndRestoreAreIdempotentAndReportUnknownAccounts() = runTest {
        val a = addAccount()
        assertEquals(RestoreResult.AlreadyActive, accounts.restore(a))
        assertEquals(ArchiveResult.Archived, accounts.archive(a))
        assertEquals(ArchiveResult.AlreadyArchived, accounts.archive(a))
        assertEquals(ArchiveResult.NotFound, accounts.archive("nope"))
        assertEquals(RestoreResult.NotFound, accounts.restore("nope"))
    }

    @Test fun archiveStillCountsInBalanceMath() = runTest {
        val a = addAccount(opening = 100_000)
        insertRow(a, amount = 4_000)
        accounts.archive(a)
        assertEquals(96_000L, accounts.observeAccount(a).first()!!.balance.balanceMinor)
    }

    // ---- 73.1: plain delete ----

    @Test fun deleteRemovesAnAccountWithNoRowsAndItsAliases() = runTest {
        val a = addAccount(savings().copy(aliases = listOf(AccountAlias(MatcherKind.KEYWORD, "salary"))))
        val other = addAccount(savings("Other").copy(aliases = listOf(AccountAlias(MatcherKind.KEYWORD, "rent"))))
        assertFalse(ready(a).hasTransactions)

        assertEquals(DeleteAccountResult.Deleted, accounts.deleteEmpty(a))

        assertFalse(accountExists(a))
        assertTrue(accounts.aliases(a).isEmpty())
        assertEquals(1, t.db.accounts().matcherCount())
        assertEquals(listOf(AccountAlias(MatcherKind.KEYWORD, "rent")), accounts.aliases(other))
    }

    @Test fun deleteRefusesAnAccountThatGainedARowSinceThePreview() = runTest {
        val a = addAccount(savings().copy(aliases = listOf(AccountAlias(MatcherKind.KEYWORD, "salary"))))
        assertFalse(ready(a).hasTransactions)
        val row = insertRow(a)

        assertEquals(DeleteAccountResult.HasTransactions(1), accounts.deleteEmpty(a))

        assertTrue(accountExists(a))
        assertEquals(1, accounts.aliases(a).size)
        assertEquals(a, stored(row)!!.accountId)
    }

    @Test fun deleteRefusesAnAccountWhoseOnlyRowIsOnTheDestinationSide() = runTest {
        val a = addAccount()
        val b = addAccount(savings("B"))
        insertRow(b, transferTo = a)
        assertEquals(DeleteAccountResult.HasTransactions(1), accounts.deleteEmpty(a))
        assertTrue(accountExists(a))
    }

    @Test fun deleteRefusesAnAccountWithOnlyABalanceAdjustmentEntry() = runTest {
        val a = addAccount(opening = 100_000)
        t.time.setLocal(LocalDateTime.of(day, LocalTime.of(12, 30)))
        accounts.adjustBalance(a, OpeningBalance(120_000))
        assertEquals(DeleteAccountResult.HasTransactions(1), accounts.deleteEmpty(a))
        assertTrue(accountExists(a))
    }

    @Test fun deleteWorksOnAnArchivedAccount() = runTest {
        val a = addAccount()
        accounts.archive(a)
        assertEquals(DeleteAccountResult.Deleted, accounts.deleteEmpty(a))
        assertFalse(accountExists(a))
    }

    @Test fun deleteOfAnUnknownAccountIsNotFound() = runTest {
        assertEquals(DeleteAccountResult.NotFound, accounts.deleteEmpty("nope"))
        assertEquals(DeleteAndUnassignResult.NotFound, accounts.deleteAndUnassign("nope"))
    }

    // ---- 73.5: delete and unassign ----

    @Test fun unassignClearsBothSidesAndResetsOnlyThatSidesMark() = runTest {
        val a = addAccount()
        val b = addAccount(savings("B"))
        val asSource = insertRow(a, historyOnly = true)
        val asDestination = insertRow(b, transferTo = a, transferHistoryOnly = true, historyOnly = true)
        val untouched = insertRow(b, historyOnly = true)

        val r = accounts.deleteAndUnassign(a)

        assertEquals(DeleteAndUnassignResult.Deleted(rowsUnassigned = 2, adjustmentsDeleted = 0), r)
        with(stored(asSource)!!) {
            assertNull(accountId)
            assertFalse(historyOnly)
        }
        with(stored(asDestination)!!) {
            assertNull(transferAccountId)
            assertFalse(transferHistoryOnly)
            // B's side is not touched, mark included.
            assertEquals(b, accountId)
            assertTrue(historyOnly)
        }
        with(stored(untouched)!!) {
            assertEquals(b, accountId)
            assertTrue(historyOnly)
        }
    }

    @Test fun unassignDeletesTheAccountsAdjustmentsAliasesAndTheAccount() = runTest {
        val a = addAccount(savings().copy(aliases = listOf(AccountAlias(MatcherKind.APP, "com.example.bank"))))
        val b = addAccount(savings("B"))
        t.time.setLocal(LocalDateTime.of(day, LocalTime.of(12, 30)))
        val adj = (accounts.adjustBalance(a, OpeningBalance(120_000)) as AdjustBalanceResult.Adjusted).adjustmentId!!
        val otherAdj = (accounts.adjustBalance(b, OpeningBalance(90_000)) as AdjustBalanceResult.Adjusted).adjustmentId!!
        val ordinary = insertRow(a)

        val r = accounts.deleteAndUnassign(a)

        assertEquals(DeleteAndUnassignResult.Deleted(rowsUnassigned = 1, adjustmentsDeleted = 1), r)
        assertNull(stored(adj))
        assertNotNull(stored(otherAdj))
        assertNotNull(stored(ordinary))
        assertFalse(accountExists(a))
        assertTrue(accountExists(b))
        assertTrue(accounts.aliases(a).isEmpty())
        assertEquals(0, t.db.accounts().matcherCount())
    }

    @Test fun unassignWorksOnAnArchivedAccount() = runTest {
        val a = addAccount()
        val row = insertRow(a)
        accounts.archive(a)
        assertEquals(DeleteAndUnassignResult.Deleted(1, 0), accounts.deleteAndUnassign(a))
        assertNull(stored(row)!!.accountId)
        assertFalse(accountExists(a))
    }

    @Test fun unassignOfAnAccountWithNoRowsStillDeletesIt() = runTest {
        val a = addAccount()
        assertEquals(DeleteAndUnassignResult.Deleted(0, 0), accounts.deleteAndUnassign(a))
        assertFalse(accountExists(a))
    }

    // ---- 73.5 and Phase 1: no figure moves ----

    @Test fun unassigningChangesNoPhase1Figure() = runTest {
        val a = addAccount(opening = 100_000)
        val b = addAccount(savings("B"), opening = 50_000)
        t.time.setLocal(LocalDateTime.of(day, LocalTime.of(12, 30)))
        t.ledger.addManual(t.draft(TxType.INCOME, 30_000, day, time = LocalTime.of(13, 0)).copy(accountId = a), "MYR")
        t.ledger.addManual(t.draft(TxType.EXPENSE, 4_500, day, time = LocalTime.of(14, 0)).copy(accountId = a), "MYR")
        t.ledger.addManual(t.draft(TxType.EXPENSE, 700, later).copy(accountId = b), "MYR")
        insertRow(b, transferTo = a, amount = 1_200, date = later)
        insertRow(a, amount = 900, date = LocalDate.of(2026, 11, 20), source = TxSource.IMPORT)
        t.add(TxType.EXPENSE, 250, later) // unassigned from the start
        accounts.adjustBalance(a, OpeningBalance(130_000)) // writes an entry; Phase 1 figures leave it out

        val month = YearMonth.of(2026, 12)
        val november = YearMonth.of(2026, 11)
        val totalsBefore = t.ledger.monthTotals(month).first()
        val novBefore = t.ledger.monthTotals(november).first()
        val balanceBefore = t.ledger.balance().first()
        val listBefore = t.ledger.monthList(month, null).first().filter { !it.tx.isAdjustment }
            .map { Triple(it.tx.id, it.tx.type to it.tx.amountMinor, it.tx.localDate) }

        assertTrue(accounts.deleteAndUnassign(a) is DeleteAndUnassignResult.Deleted)

        val totalsAfter = t.ledger.monthTotals(month).first()
        // Income, expenses and the balance are identical. Only the entry's own row left the row count.
        assertEquals(totalsBefore.incomeMinor, totalsAfter.incomeMinor)
        assertEquals(totalsBefore.expenseMinor, totalsAfter.expenseMinor)
        assertEquals(totalsBefore.rowCount - 1, totalsAfter.rowCount)
        assertEquals(novBefore, t.ledger.monthTotals(november).first())
        assertEquals(balanceBefore, t.ledger.balance().first())
        assertEquals(
            listBefore,
            t.ledger.monthList(month, null).first()
                .map { Triple(it.tx.id, it.tx.type to it.tx.amountMinor, it.tx.localDate) },
        )
    }

    // ---- previews ----

    @Test fun previewOfAnEmptyAssetAccount() = runTest {
        val a = addAccount(savings("Daily"), opening = 100_000)
        assertEquals(
            AccountRemovalPreview(
                accountId = a, name = "Daily", type = AccountType.SAVINGS, family = AccountFamily.ASSET,
                archived = false, hasTransactions = false, transactionCount = 0, unassignCount = 0,
                adjustmentCount = 0, amountMinor = 100_000, hasNonZeroAmount = true,
            ),
            ready(a),
        )
    }

    @Test fun previewCountsRowsOnBothSidesAndSeparatesAdjustments() = runTest {
        val a = addAccount(opening = 100_000)
        val b = addAccount(savings("B"))
        insertRow(a)
        insertRow(a, amount = 4_000)
        insertRow(b, transferTo = a)
        insertRow(b) // not a's
        t.time.setLocal(LocalDateTime.of(day, LocalTime.of(12, 30)))
        accounts.adjustBalance(a, OpeningBalance(70_000))

        val p = ready(a)

        assertTrue(p.hasTransactions)
        assertEquals(4, p.transactionCount)
        assertEquals(3, p.unassignCount)
        assertEquals(1, p.adjustmentCount)
        assertEquals(70_000L, p.amountMinor)
    }

    @Test fun previewOfADebtAccountGivesTheOutstandingAmountAndAZeroIsNotNonZero() = runTest {
        val owed = addAccount(
            AccountForm("Card", AccountType.CREDIT_CARD, "CIMB", creditLimitMinor = 500_000),
            opening = 180_000,
        )
        val p = ready(owed)
        assertEquals(AccountFamily.REVOLVING, p.family)
        assertEquals(180_000L, p.amountMinor)
        assertTrue(p.hasNonZeroAmount)

        val clear = addAccount(savings("Zero"), opening = 0)
        assertEquals(0L, ready(clear).amountMinor)
        assertFalse(ready(clear).hasNonZeroAmount)
    }

    @Test fun previewReflectsTheArchivedFlagAndRowsThatNoLongerCount() = runTest {
        val a = addAccount(opening = 100_000)
        insertRow(a, date = LocalDate.of(2026, 12, 1)) // before the anchor, moves nothing, still a row
        accounts.archive(a)
        val p = ready(a)
        assertTrue(p.archived)
        assertTrue(p.hasTransactions)
        assertEquals(100_000L, p.amountMinor)
        assertEquals(RemovalPreviewResult.NotFound, accounts.previewRemoval("nope"))
    }

    // ---- rollback ----

    @Test fun aFailureWhileDeletingTheAccountUndoesTheUnassigning() = runTest {
        val a = addAccount(savings().copy(aliases = listOf(AccountAlias(MatcherKind.KEYWORD, "salary"))))
        val b = addAccount(savings("B"))
        t.time.setLocal(LocalDateTime.of(day, LocalTime.of(12, 30)))
        val adj = (accounts.adjustBalance(a, OpeningBalance(120_000)) as AdjustBalanceResult.Adjusted).adjustmentId!!
        val source = insertRow(a, historyOnly = true)
        val destination = insertRow(b, transferTo = a, transferHistoryOnly = true)
        val rowsBefore = t.db.transactions().count()
        val sourceBefore = stored(source)
        val destinationBefore = stored(destination)
        // The last step fails, after the entries were deleted and both sides were cleared.
        t.db.openHelper.writableDatabase.execSQL(
            "CREATE TEMP TRIGGER fail_account_delete BEFORE DELETE ON accounts BEGIN SELECT RAISE(ABORT, 'injected'); END",
        )

        assertEquals(DeleteAndUnassignResult.Failed, accounts.deleteAndUnassign(a))

        assertTrue(accountExists(a))
        assertEquals(rowsBefore, t.db.transactions().count())
        assertNotNull(stored(adj))
        assertEquals(sourceBefore, stored(source))
        assertEquals(destinationBefore, stored(destination))
        assertEquals(1, accounts.aliases(a).size)
    }

    @Test fun aFailureWhileDeletingAnEmptyAccountKeepsItsAliases() = runTest {
        val a = addAccount(savings().copy(aliases = listOf(AccountAlias(MatcherKind.KEYWORD, "salary"))))
        t.db.openHelper.writableDatabase.execSQL(
            "CREATE TEMP TRIGGER fail_account_delete BEFORE DELETE ON accounts BEGIN SELECT RAISE(ABORT, 'injected'); END",
        )

        assertEquals(DeleteAccountResult.Failed, accounts.deleteEmpty(a))

        assertTrue(accountExists(a))
        assertEquals(1, accounts.aliases(a).size)
    }

    @Test fun aFailureWhileArchivingChangesNothing() = runTest {
        val a = addAccount()
        t.db.openHelper.writableDatabase.execSQL(
            "CREATE TEMP TRIGGER fail_account_update BEFORE UPDATE ON accounts BEGIN SELECT RAISE(ABORT, 'injected'); END",
        )
        assertEquals(ArchiveResult.Failed, accounts.archive(a))
        assertFalse(t.db.accounts().byId(a)!!.archived)
    }
}
