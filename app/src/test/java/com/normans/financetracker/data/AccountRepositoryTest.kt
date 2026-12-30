package com.normans.financetracker.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.account.AccountAlias
import com.normans.financetracker.account.AccountFieldError
import com.normans.financetracker.account.AccountForm
import com.normans.financetracker.account.AccountRules
import com.normans.financetracker.account.OpeningBalance
import com.normans.financetracker.data.db.ReviewItemEntity
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.MatcherKind
import com.normans.financetracker.domain.ReviewReason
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

/** AccountRepository and the account paths of the ledger (Requirements 66 to 70, 72). Invented data. */
@RunWith(AndroidJUnit4::class)
class AccountRepositoryTest {
    private val t = TestDb()
    private val accounts = AccountRepository(t.db, t.time)
    private val before = LocalDate.of(2026, 12, 1)
    private val after = LocalDate.of(2026, 12, 10)

    @After fun close() = t.close()

    private fun savings(name: String = "Daily") = AccountForm(name, AccountType.SAVINGS, "Maybank")
    private fun card() = AccountForm(
        "Card", AccountType.CREDIT_CARD, "CIMB", creditLimitMinor = 500_000, dueDay = 31,
        statementDate = LocalDate.of(2026, 11, 15),
    )

    private suspend fun addAccount(form: AccountForm = savings(), opening: Long = 100_000): String {
        val r = accounts.add(form, OpeningBalance(opening))
        return (r as AccountSaveResult.Saved).accountId
    }

    private suspend fun row(id: String) = accounts.observeAccount(id).first()!!

    /** The form keeps times to the minute, so a row typed in the minute the account was added must count. */
    @Test fun aRowEnteredInTheSameMinuteAsTheAccountCounts() = runTest {
        val today = LocalDate.of(2026, 12, 9)
        t.time.setLocal(LocalDateTime.of(2026, 12, 9, 11, 43, 45))
        val id = addAccount(opening = 100_000)
        t.ledger.addManual(t.draft(TxType.EXPENSE, 500, today, time = LocalTime.of(11, 43)).copy(accountId = id), "MYR")
        assertEquals(99_500L, row(id).balance.balanceMinor)
    }

    @Test fun aRowFromTheMinuteBeforeTheAccountDoesNotCount() = runTest {
        val today = LocalDate.of(2026, 12, 9)
        t.time.setLocal(LocalDateTime.of(2026, 12, 9, 11, 43, 45))
        val id = addAccount(opening = 100_000)
        t.ledger.addManual(t.draft(TxType.EXPENSE, 500, today, time = LocalTime.of(11, 42)).copy(accountId = id), "MYR")
        assertEquals(100_000L, row(id).balance.balanceMinor)
    }

    @Test fun addStoresTheAnchorAtNowAndWritesNoTransaction() = runTest {
        val id = addAccount(opening = -2_500)
        val a = row(id)
        assertEquals(-2_500L, a.balance.balanceMinor)
        assertEquals(AccountRules.anchorInstant(t.time.now()), a.account.balanceAsOf)
        assertEquals(LocalDate.of(2026, 12, 9), a.account.asOfDate)
        assertFalse(t.ledger.hasAny().first())
    }

    @Test fun invalidAddWritesNothingAndReportsEveryError() = runTest {
        val r = accounts.add(AccountForm(" ", AccountType.CREDIT_CARD, "", last4 = "12"), opening = null)
        assertEquals(
            AccountSaveResult.Invalid(
                listOf(
                    AccountFieldError.NAME_BLANK,
                    AccountFieldError.PROVIDER_BLANK,
                    AccountFieldError.LAST4_NOT_FOUR_DIGITS,
                    AccountFieldError.CREDIT_LIMIT_INVALID,
                    AccountFieldError.BALANCE_MISSING,
                ),
            ),
            r,
        )
        assertTrue(accounts.observeAccounts(includeArchived = true).first().isEmpty())
    }

    @Test fun cardWithAvailableCreditStoresOutstandingAndShowsUtilization() = runTest {
        val r = accounts.add(card(), OpeningBalance(320_000, isAvailableCredit = true))
        val a = row((r as AccountSaveResult.Saved).accountId)
        assertEquals(180_000L, a.balance.outstandingMinor)
        assertEquals(320_000L, a.balance.availableCreditMinor)
        assertEquals(36, a.balance.utilizationPercent)
    }

    @Test fun maskedNumberShowsLastFourOnly() = runTest {
        val id = addAccount(savings().copy(last4 = "1234"))
        assertEquals("**** 1234", row(id).maskedNumber)
    }

    @Test fun aliasesAreSavedWithTheAccountAndReplacedOnEdit() = runTest {
        val id = addAccount(
            savings().copy(
                aliases = listOf(
                    AccountAlias(MatcherKind.KEYWORD, " salary "),
                    AccountAlias(MatcherKind.KEYWORD, "Salary"),
                    AccountAlias(MatcherKind.APP, "com.example.bank"),
                ),
            ),
        )
        assertEquals(
            listOf(AccountAlias(MatcherKind.APP, "com.example.bank"), AccountAlias(MatcherKind.KEYWORD, "salary")),
            accounts.aliases(id),
        )
        assertTrue(accounts.update(id, savings().copy(aliases = listOf(AccountAlias(MatcherKind.KEYWORD, "pay")))) is AccountSaveResult.Saved)
        assertEquals(listOf(AccountAlias(MatcherKind.KEYWORD, "pay")), accounts.aliases(id))
        assertEquals(WriteResult.Success, accounts.saveAliases(id, emptyList()))
        assertTrue(accounts.aliases(id).isEmpty())
        assertEquals(WriteResult.Failed, accounts.saveAliases("nope", emptyList()))
    }

    @Test fun editNeverChangesTheAnchor() = runTest {
        val id = addAccount(opening = 100_000)
        val r = accounts.update(id, savings("Renamed").copy(provider = "RHB", last4 = "0042"))
        assertEquals(AccountSaveResult.Saved(id), r)
        val a = row(id)
        assertEquals("Renamed", a.account.name)
        assertEquals(100_000L, a.balance.balanceMinor)
        assertEquals(AccountRules.anchorInstant(t.time.now()), a.account.balanceAsOf)
        assertEquals(AccountSaveResult.NotFound, accounts.update("nope", savings()))
    }

    @Test fun typeFamilyIsLockedOnceTheAccountHasTransactions() = runTest {
        val id = addAccount()
        assertFalse(accounts.isTypeFamilyLocked(id))
        assertTrue(accounts.update(id, savings().copy(type = AccountType.CASH)) is AccountSaveResult.Saved)
        t.ledger.addManual(t.draft(TxType.EXPENSE, 500, after).copy(accountId = id), "MYR")
        assertTrue(accounts.isTypeFamilyLocked(id))
        assertEquals(
            AccountSaveResult.Invalid(listOf(AccountFieldError.TYPE_FAMILY_LOCKED)),
            accounts.update(id, card()),
        )
        assertEquals(AccountType.CASH, row(id).account.type)
        // Within the family the type may still change.
        assertTrue(accounts.update(id, savings().copy(type = AccountType.E_WALLET)) is AccountSaveResult.Saved)
    }

    @Test fun typeFamilyMayChangeWhileThereAreNoTransactions() = runTest {
        val id = addAccount(opening = 0)
        assertTrue(accounts.update(id, card()) is AccountSaveResult.Saved)
        assertEquals(AccountType.CREDIT_CARD, row(id).account.type)
    }

    private fun loan() = AccountForm("Loan", AccountType.LOAN, "CIMB")

    @Test fun withNoTransactionsAndAStoredBalanceTheTypeStaysOnItsSide() = runTest {
        val asset = addAccount(opening = 100_000)
        assertTrue(accounts.isTypeSideLocked(asset))
        assertFalse(accounts.isTypeFamilyLocked(asset))
        // Money you have to money you owe: refused, nothing written.
        assertEquals(
            AccountSaveResult.Invalid(listOf(AccountFieldError.TYPE_SIDE_LOCKED)),
            accounts.update(asset, card()),
        )
        assertEquals(
            AccountSaveResult.Invalid(listOf(AccountFieldError.TYPE_SIDE_LOCKED)),
            accounts.update(asset, loan()),
        )
        assertEquals(AccountType.SAVINGS, row(asset).account.type)
        assertEquals(100_000L, row(asset).account.anchorMinor)
        // Asset to asset is allowed.
        assertTrue(accounts.update(asset, savings().copy(type = AccountType.E_WALLET)) is AccountSaveResult.Saved)
        assertEquals(AccountType.E_WALLET, row(asset).account.type)

        // A debt account: card to loan and back are allowed, to an asset type is not.
        val debt = addAccount(card(), opening = 50_000)
        assertTrue(accounts.update(debt, loan()) is AccountSaveResult.Saved)
        assertEquals(AccountType.LOAN, row(debt).account.type)
        assertTrue(accounts.update(debt, card()) is AccountSaveResult.Saved)
        assertEquals(
            AccountSaveResult.Invalid(listOf(AccountFieldError.TYPE_SIDE_LOCKED)),
            accounts.update(debt, savings()),
        )
        assertEquals(AccountType.CREDIT_CARD, row(debt).account.type)
        assertEquals(50_000L, row(debt).account.anchorMinor)
    }

    @Test fun aNegativeStoredBalanceAlsoKeepsTheSide() = runTest {
        val id = addAccount(opening = -2_500)
        assertEquals(
            AccountSaveResult.Invalid(listOf(AccountFieldError.TYPE_SIDE_LOCKED)),
            accounts.update(id, card()),
        )
    }

    @Test fun withNoTransactionsAndAZeroBalanceAnyTypeIsAllowedBothWays() = runTest {
        val id = addAccount(opening = 0)
        assertFalse(accounts.isTypeSideLocked(id))
        assertTrue(accounts.update(id, loan()) is AccountSaveResult.Saved)
        assertEquals(AccountType.LOAN, row(id).account.type)
        assertTrue(accounts.update(id, card()) is AccountSaveResult.Saved)
        assertTrue(accounts.update(id, savings()) is AccountSaveResult.Saved)
        assertEquals(AccountType.SAVINGS, row(id).account.type)
        assertEquals(0L, row(id).account.anchorMinor)
    }

    @Test fun withTransactionsTheFamilyLockStillWinsEvenWithAZeroBalance() = runTest {
        val id = addAccount(opening = 0)
        t.ledger.addManual(t.draft(TxType.EXPENSE, 500, after).copy(accountId = id), "MYR")
        assertEquals(
            AccountSaveResult.Invalid(listOf(AccountFieldError.TYPE_FAMILY_LOCKED)),
            accounts.update(id, card()),
        )
        assertFalse(accounts.isTypeSideLocked(id))
    }

    @Test fun isTypeSideLockedIsFalseForAnUnknownAccount() = runTest {
        assertFalse(accounts.isTypeSideLocked("nope"))
    }

    // Requirement 67.2: no full account or card numbers.

    @Test fun addRefusesAFullNumberInTheNameProviderOrKeywordAndWritesNothing() = runTest {
        val bad = listOf(
            savings("Daily 12345678") to AccountFieldError.NAME_HAS_FULL_NUMBER,
            savings().copy(provider = "Maybank 1234-5678") to AccountFieldError.PROVIDER_HAS_FULL_NUMBER,
            savings().copy(aliases = listOf(AccountAlias(MatcherKind.KEYWORD, "acct 1234 5678"))) to
                AccountFieldError.KEYWORD_HAS_FULL_NUMBER,
        )
        for ((form, error) in bad) {
            assertEquals(AccountSaveResult.Invalid(listOf(error)), accounts.add(form, OpeningBalance(0)))
        }
        assertTrue(accounts.observeAccounts(includeArchived = true).first().isEmpty())
    }

    @Test fun addAllowsSevenDigitsAndAppAliasesWithDigits() = runTest {
        val id = addAccount(
            savings("Daily 1234567").copy(
                provider = "Maybank 123 4567",
                aliases = listOf(
                    AccountAlias(MatcherKind.KEYWORD, "acct 123-4567"),
                    AccountAlias(MatcherKind.APP, "com.example.app12345678"),
                ),
            ),
        )
        assertEquals("Daily 1234567", row(id).account.name)
        assertEquals(2, accounts.aliases(id).size)
    }

    @Test fun updateRefusesAFullNumberAndKeepsTheStoredAccount() = runTest {
        val id = addAccount(savings("Daily").copy(aliases = listOf(AccountAlias(MatcherKind.KEYWORD, "pay"))))
        assertEquals(
            AccountSaveResult.Invalid(listOf(AccountFieldError.NAME_HAS_FULL_NUMBER)),
            accounts.update(id, savings("Acct 12345678").copy(aliases = listOf(AccountAlias(MatcherKind.KEYWORD, "pay")))),
        )
        assertEquals(
            AccountSaveResult.Invalid(listOf(AccountFieldError.PROVIDER_HAS_FULL_NUMBER)),
            accounts.update(id, savings().copy(provider = "12345678")),
        )
        assertEquals(
            AccountSaveResult.Invalid(listOf(AccountFieldError.KEYWORD_HAS_FULL_NUMBER)),
            accounts.update(id, savings().copy(aliases = listOf(AccountAlias(MatcherKind.KEYWORD, "1234.5678")))),
        )
        assertEquals("Daily", row(id).account.name)
        assertEquals("Maybank", row(id).account.provider)
        assertEquals(listOf(AccountAlias(MatcherKind.KEYWORD, "pay")), accounts.aliases(id))
        // 7 digits is fine on an edit.
        assertTrue(accounts.update(id, savings("Acct 1234567")) is AccountSaveResult.Saved)
    }

    @Test fun saveAliasesRefusesAKeywordWithAFullNumber() = runTest {
        val id = addAccount(savings().copy(aliases = listOf(AccountAlias(MatcherKind.KEYWORD, "pay"))))
        assertEquals(
            WriteResult.Failed,
            accounts.saveAliases(id, listOf(AccountAlias(MatcherKind.KEYWORD, "12345678"))),
        )
        assertEquals(listOf(AccountAlias(MatcherKind.KEYWORD, "pay")), accounts.aliases(id))
        assertEquals(
            WriteResult.Success,
            accounts.saveAliases(id, listOf(AccountAlias(MatcherKind.KEYWORD, "1234567"), AccountAlias(MatcherKind.APP, "com.example.app12345678"))),
        )
    }

    @Test fun ledgerAddWithAccountMovesTheBalanceOnlyAfterTheAnchor() = runTest {
        val id = addAccount(opening = 100_000)
        t.ledger.addManual(t.draft(TxType.EXPENSE, 4_000, after).copy(accountId = id), "MYR")
        t.ledger.addManual(t.draft(TxType.EXPENSE, 9_000, before).copy(accountId = id), "MYR")
        assertEquals(96_000L, row(id).balance.balanceMinor)
        val rows = accounts.observeTransactions(id).first()
        assertEquals(2, rows.size)
        assertEquals(listOf(true, false), rows.map { it.countsInBalance })
    }

    @Test fun ledgerRefusesUnknownAndArchivedAccounts() = runTest {
        val id = addAccount()
        archive(id)
        val (r1, saved1) = t.ledger.addManual(t.draft(TxType.EXPENSE, 100, after).copy(accountId = id), "MYR")
        assertEquals(WriteResult.Failed, r1)
        assertNull(saved1)
        val (r2, _) = t.ledger.addManual(t.draft(TxType.EXPENSE, 100, after).copy(accountId = "nope"), "MYR")
        assertEquals(WriteResult.Failed, r2)
        assertFalse(t.ledger.hasAny().first())
    }

    @Test fun editWithoutAccountsInMindKeepsTheRowsAccount() = runTest {
        val id = addAccount()
        val tx = t.ledger.addManual(t.draft(TxType.EXPENSE, 4_000, after).copy(accountId = id), "MYR").second!!
        // The Phase 1 call: a draft with the default null account, includeAccount left false.
        assertEquals(WriteResult.Success, t.ledger.update(tx.id, t.draft(TxType.EXPENSE, 5_000, after)))
        assertEquals(id, t.ledger.byId(tx.id)!!.accountId)
        assertEquals(5_000L, t.ledger.byId(tx.id)!!.amountMinor)
    }

    @Test fun editWithIncludeAccountWritesChangesAndClears() = runTest {
        val a = addAccount(savings("A"))
        val b = addAccount(savings("B"))
        val tx = t.ledger.addManual(t.draft(TxType.EXPENSE, 4_000, after).copy(accountId = a), "MYR").second!!
        assertEquals(WriteResult.Success, t.ledger.update(tx.id, t.draft(TxType.EXPENSE, 4_000, after).copy(accountId = b), includeAccount = true))
        assertEquals(b, t.ledger.byId(tx.id)!!.accountId)
        assertEquals(WriteResult.Success, t.ledger.update(tx.id, t.draft(TxType.EXPENSE, 4_000, after), includeAccount = true))
        assertNull(t.ledger.byId(tx.id)!!.accountId)
        assertEquals(WriteResult.Failed, t.ledger.update(tx.id, t.draft(TxType.EXPENSE, 4_000, after).copy(accountId = "nope"), includeAccount = true))
    }

    @Test fun assignChangeAndClearReportWhetherTheBalanceMoves() = runTest {
        val a = addAccount(opening = 100_000)
        val old = t.add(TxType.EXPENSE, 9_000, before)
        val new = t.add(TxType.EXPENSE, 4_000, after)
        assertEquals(AssignResult.Assigned(countsInBalance = false), accounts.assignAccount(old.id, a))
        assertEquals(100_000L, row(a).balance.balanceMinor)
        assertEquals(AssignResult.Assigned(countsInBalance = true), accounts.assignAccount(new.id, a))
        assertEquals(96_000L, row(a).balance.balanceMinor)
        assertEquals(AssignResult.Cleared, accounts.assignAccount(new.id, null))
        assertEquals(100_000L, row(a).balance.balanceMinor)
        assertNull(t.ledger.byId(new.id)!!.accountId)
    }

    @Test fun assignRefusals() = runTest {
        val a = addAccount()
        val b = addAccount(savings("B"))
        val tx = t.add(TxType.EXPENSE, 4_000, after)
        assertEquals(AssignResult.TransactionNotFound, accounts.assignAccount("nope", a))
        assertEquals(AssignResult.AccountNotFound, accounts.assignAccount(tx.id, "nope"))
        archive(b)
        assertEquals(AssignResult.AccountArchived, accounts.assignAccount(tx.id, b))
        assertNull(t.ledger.byId(tx.id)!!.accountId)
    }

    @Test fun sourceAndDestinationMustDiffer() = runTest {
        val a = addAccount()
        val b = addAccount(savings("B"))
        // A loan instalment: an expense on B with A as destination.
        val tx = insertRow(accountId = b, transferAccountId = a)
        assertEquals(AssignResult.SameAsDestination, accounts.assignAccount(tx, a))
        assertEquals(b, t.ledger.byId(tx)!!.accountId)
        assertEquals(
            WriteResult.Failed,
            t.ledger.update(tx, t.draft(TxType.EXPENSE, 100, after).copy(accountId = a), includeAccount = true),
        )
        assertEquals(b, t.ledger.byId(tx)!!.accountId)
    }

    @Test fun reassigningStartsWithHistoryOnlyOff() = runTest {
        val a = addAccount()
        val b = addAccount(savings("B"))
        val tx = insertRow(accountId = a, historyOnly = true)
        assertEquals(AssignResult.Assigned(countsInBalance = true), accounts.assignAccount(tx, b))
        assertFalse(t.ledger.byId(tx)!!.historyOnly)
    }

    @Test fun adjustmentRowsAreReadOnly() = runTest {
        val a = addAccount()
        val tx = insertRow(accountId = null, adjustment = true)
        assertEquals(AssignResult.ReadOnly, accounts.assignAccount(tx, a))
    }

    @Test fun pickerListsActiveAccountsOnly() = runTest {
        val a = addAccount(savings("A").copy(last4 = "9876"))
        val b = addAccount(savings("B"))
        archive(b)
        val picks = accounts.pickerAccounts().first()
        assertEquals(listOf(a), picks.map { it.id })
        assertEquals("**** 9876", picks.single().maskedNumber)
        assertEquals(listOf(a), accounts.observeAccounts().first().map { it.account.id })
        assertEquals(2, accounts.observeAccounts(includeArchived = true).first().size)
    }

    @Test fun isAfterAnchorTellsTheFormWhetherTheBalanceWillMove() = runTest {
        val a = addAccount()
        assertEquals(true, accounts.isAfterAnchor(a, t.draft(TxType.EXPENSE, 1, after).occurrence))
        assertEquals(false, accounts.isAfterAnchor(a, t.draft(TxType.EXPENSE, 1, before).occurrence))
        // A statement row dated on the anchor date counts.
        val onAnchorDate = t.draft(TxType.EXPENSE, 1, LocalDate.of(2026, 12, 9), time = java.time.LocalTime.MIDNIGHT).occurrence
        assertEquals(true, accounts.isAfterAnchor(a, onAnchorDate, TxSource.IMPORT))
        assertEquals(false, accounts.isAfterAnchor(a, onAnchorDate, TxSource.MANUAL))
        assertNull(accounts.isAfterAnchor("nope", onAnchorDate))
    }

    @Test fun providerSuggestionsIncludeProvidersAlreadyUsed() = runTest {
        addAccount(savings().copy(provider = "Kampung Credit Union"))
        assertTrue(accounts.providerSuggestions("kampung").contains("Kampung Credit Union"))
        assertTrue(accounts.providerSuggestions().containsAll(listOf("Maybank", "Kampung Credit Union")))
    }

    @Test fun saveFromNeedsReviewCarriesTheAccount() = runTest {
        val a = addAccount()
        val reviews = ReviewRepository(t.db, t.time)
        t.db.reviewItems().insert(reviewItem("r1"))
        t.db.reviewItems().insert(reviewItem("r2"))
        val (ok, saved) = reviews.saveAsTransaction("r1", t.draft(TxType.EXPENSE, 1_250, after).copy(accountId = a), "MYR")
        assertEquals(WriteResult.Success, ok)
        assertEquals(a, saved!!.accountId)
        assertEquals(a, t.ledger.byId(saved.id)!!.accountId)
        // An unknown account fails the save and keeps the item.
        val (bad, none) = reviews.saveAsTransaction("r2", t.draft(TxType.EXPENSE, 1_250, after).copy(accountId = "nope"), "MYR")
        assertEquals(WriteResult.Failed, bad)
        assertNull(none)
        assertNotNull(reviews.byId("r2"))
        // Without an account the row stays Unassigned, as in Phase 1.
        val (ok2, saved2) = reviews.saveAsTransaction("r2", t.draft(TxType.EXPENSE, 1_250, after), "MYR")
        assertEquals(WriteResult.Success, ok2)
        assertNull(saved2!!.accountId)
    }

    private fun reviewItem(id: String) = ReviewItemEntity(
        id = id, notificationKey = "k-$id", sourceApp = "com.example.pay", postedAt = t.time.now(),
        utcOffsetMinutes = 480, reason = ReviewReason.NO_AMOUNT, rawText = "text", amountsMinor = "1250",
        guessedType = null, suggestedTitle = null, createdAt = t.time.now(),
    )

    private suspend fun archive(id: String) {
        val dao = t.db.accounts()
        dao.update(dao.byId(id)!!.copy(archived = true))
    }

    private var nextId = 0
    private suspend fun insertRow(
        accountId: String?,
        transferAccountId: String? = null,
        historyOnly: Boolean = false,
        adjustment: Boolean = false,
    ): String {
        val id = "row${nextId++}"
        val at = t.draft(TxType.EXPENSE, 1, after).occurrence
        t.db.transactions().insert(
            TransactionEntity(
                id = id, type = TxType.EXPENSE, amountMinor = 100, currencyCode = "MYR", title = "Row",
                categoryId = null, note = null, occurredAt = at.instant, utcOffsetMinutes = at.utcOffsetMinutes,
                localDate = at.localDate, source = TxSource.MANUAL, importBatchId = null, sourceHash = null,
                sourceApp = null, notificationKey = null, createdAt = t.time.now(), updatedAt = t.time.now(),
                accountId = accountId, transferAccountId = transferAccountId, historyOnly = historyOnly,
                isAdjustment = adjustment,
            ),
        )
        return id
    }
}
