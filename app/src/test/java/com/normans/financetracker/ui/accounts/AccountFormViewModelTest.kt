package com.normans.financetracker.ui.accounts

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.MainDispatcherRule
import com.normans.financetracker.account.AccountAlias
import com.normans.financetracker.account.AccountFieldError
import com.normans.financetracker.account.AccountForm
import com.normans.financetracker.account.AccountRules
import com.normans.financetracker.account.OpeningBalance
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountSaveResult
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.MatcherKind
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.capture.InstalledApp
import com.normans.financetracker.ui.capture.InstalledApps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class AccountFormViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val t = TestDb()
    private val accounts = AccountRepository(t.db, t.time)
    private val settings = SettingsRepository(t.db)
    private val myr = CurrencyCatalog.get("MYR")
    private val fakeApps = InstalledApps {
        listOf(
            InstalledApp("com.example.harbour", "Harbour Pay", null),
            InstalledApp("com.example.coral", "Coral Mobile", null),
        )
    }

    private fun vm(editId: String? = null, handle: SavedStateHandle = SavedStateHandle()) =
        AccountFormViewModel(editId, handle, accounts, settings, fakeApps, t.time)

    private suspend fun <T> real(block: suspend () -> T): T =
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(5_000) { block() } }

    @After fun close() = t.close()

    @Test fun addAssetWithNegativeOpeningStoresAnchorAndWritesNoTransaction() = runTest {
        val vm = vm()
        vm.setName("Harbour Overdraft")
        vm.setType(AccountType.CURRENT)
        vm.setProvider("River Bank")
        vm.setLast4("1234")
        vm.setBalanceNegative(true)
        vm.setBalanceText("45.50", myr)
        vm.toggleAppAlias("com.example.harbour")
        vm.addKeywordAlias("HRB")
        vm.save(myr)

        val saved = real { vm.events.first() } as AccountFormEvent.Saved
        val stored = accounts.observeAccount(saved.accountId).first()!!
        assertEquals("Harbour Overdraft", stored.account.name)
        assertEquals(AccountType.CURRENT, stored.account.type)
        assertEquals("River Bank", stored.account.provider)
        assertEquals("**** 1234", stored.maskedNumber)
        assertEquals(-4_550L, stored.balance.balanceMinor)
        assertEquals(AccountRules.anchorInstant(t.time.now()), stored.account.balanceAsOf)
        assertFalse(t.ledger.hasAny().first())
        assertEquals(
            listOf(
                AccountAlias(MatcherKind.APP, "com.example.harbour"),
                AccountAlias(MatcherKind.KEYWORD, "HRB"),
            ),
            accounts.aliases(saved.accountId),
        )
    }

    @Test fun addCreditCardWithAvailableCreditComputesPreviewAndStoresOutstandingAnchor() = runTest {
        val vm = vm()
        vm.setName("Coral Card")
        vm.setType(AccountType.CREDIT_CARD)
        vm.setProvider("Palm Bank")
        vm.setCreditLimitText("5000", myr)
        vm.setOpeningIsAvailableCredit(true)
        vm.setBalanceText("3800", myr)
        vm.setStatementDate(LocalDate.of(2026, 12, 15))
        vm.setDueDayText("5")

        val preview = vm.state.value.revolvingPreview!!
        assertEquals(120_000L, preview.outstandingMinor)
        assertEquals(380_000L, preview.availableCreditMinor)

        vm.save(myr)
        val saved = real { vm.events.first() } as AccountFormEvent.Saved
        val stored = accounts.observeAccount(saved.accountId).first()!!
        assertEquals(120_000L, stored.balance.outstandingMinor)
        assertEquals(380_000L, stored.balance.availableCreditMinor)
        assertEquals(500_000L, stored.balance.creditLimitMinor)
        assertEquals(LocalDate.of(2026, 12, 15), stored.account.statementDate)
        assertEquals(5, stored.account.dueDay)
    }

    @Test fun addLoanWithOptionalPrincipalStoresNoCreditLimit() = runTest {
        val vm = vm()
        vm.setName("Cedar Loan")
        vm.setType(AccountType.LOAN)
        vm.setProvider("Oak Finance")
        vm.setBalanceText("4000", myr)
        vm.setPrincipalText("10000", myr)
        vm.setStatementDate(LocalDate.of(2026, 12, 20))
        vm.setDueDayText("28")
        vm.save(myr)

        val saved = real { vm.events.first() } as AccountFormEvent.Saved
        val stored = accounts.observeAccount(saved.accountId).first()!!
        assertEquals(400_000L, stored.balance.outstandingMinor)
        assertEquals(60, stored.balance.paidOffPercent)
        assertNull(stored.balance.creditLimitMinor)
        assertNull(stored.balance.availableCreditMinor)
    }

    @Test fun last4RejectsLettersAndMoreThanFourDigits() {
        val vm = vm()
        vm.setLast4("12ab")
        assertEquals("", vm.state.value.fields.last4)
        vm.setLast4("12345")
        assertEquals("", vm.state.value.fields.last4)
        vm.setLast4("9012")
        assertEquals("9012", vm.state.value.fields.last4)
    }

    @Test fun invalidAddReportsFieldErrorsAndWritesNothing() = runTest {
        val vm = vm()
        vm.setType(AccountType.CREDIT_CARD)
        vm.setLast4("12")
        vm.setDueDayText("32")
        vm.save(myr)

        val state = real { vm.state.first { !it.saving && it.fieldErrors.isNotEmpty() } }
        assertTrue(AccountFieldError.NAME_BLANK in state.fieldErrors)
        assertTrue(AccountFieldError.PROVIDER_BLANK in state.fieldErrors)
        assertTrue(AccountFieldError.LAST4_NOT_FOUR_DIGITS in state.fieldErrors)
        assertTrue(AccountFieldError.CREDIT_LIMIT_INVALID in state.fieldErrors)
        assertTrue(AccountFieldError.BALANCE_MISSING in state.fieldErrors)
        assertTrue(AccountFieldError.DUE_DAY_OUT_OF_RANGE in state.fieldErrors)
        assertTrue(accounts.observeAccounts(includeArchived = true).first().isEmpty())
    }

    @Test fun tooLargeAmountIsBlockedBeforeSaving() = runTest {
        val vm = vm()
        vm.setName("Huge")
        vm.setProvider("River Bank")
        vm.setBalanceText("10000000000.00", myr)
        vm.save(myr)

        assertTrue(AccountAmountField.BALANCE in vm.state.value.tooLargeFields)
        assertTrue(accounts.observeAccounts(includeArchived = true).first().isEmpty())
    }

    @Test fun editPrefillsPreservesAnchorAndLocksTypeFamilyWhenTransactionsExist() = runTest {
        val id = (
            accounts.add(
                AccountForm("Harbour Savings", AccountType.SAVINGS, "River Bank", last4 = "1234"),
                OpeningBalance(100_000),
            ) as AccountSaveResult.Saved
            ).accountId
        t.ledger.addManual(
            t.draft(TxType.EXPENSE, 500, LocalDate.of(2026, 12, 10), "Tea").copy(accountId = id),
            "MYR",
        )

        val vm = vm(editId = id)
        real { vm.state.first { it.loaded && it.fields.name == "Harbour Savings" } }
        assertTrue(vm.state.value.typeFamilyLocked)
        assertEquals(
            listOf(AccountType.SAVINGS, AccountType.CURRENT, AccountType.CASH, AccountType.E_WALLET),
            vm.state.value.allowedTypes,
        )

        // Attempting cross-family switch is ignored while locked
        vm.setType(AccountType.CREDIT_CARD)
        assertEquals(AccountType.SAVINGS, vm.state.value.fields.type)

        // Same-family switch and rename succeed, keeping the anchor intact
        vm.setType(AccountType.E_WALLET)
        vm.setName("Harbour Wallet")
        vm.save(myr)
        assertEquals(AccountFormEvent.Saved(id), real { vm.events.first() })

        val updated = accounts.observeAccount(id).first()!!
        assertEquals("Harbour Wallet", updated.account.name)
        assertEquals(AccountType.E_WALLET, updated.account.type)
        assertEquals(100_000L, updated.account.anchorMinor)
        assertEquals(99_500L, updated.balance.balanceMinor)
    }

    private suspend fun savedAccount(type: AccountType, opening: Long, withTransaction: Boolean = false): String {
        val form = when (type.family) {
            com.normans.financetracker.domain.AccountFamily.REVOLVING ->
                AccountForm("Coral Card", type, "Palm Bank", creditLimitMinor = 500_000)
            else -> AccountForm("Harbour Savings", type, "River Bank")
        }
        val id = (accounts.add(form, OpeningBalance(opening)) as AccountSaveResult.Saved).accountId
        if (withTransaction) {
            t.ledger.addManual(t.draft(TxType.EXPENSE, 500, LocalDate.of(2026, 12, 10), "Tea").copy(accountId = id), "MYR")
        }
        return id
    }

    private suspend fun loadedEdit(id: String): AccountFormViewModel {
        val vm = vm(editId = id)
        real { vm.state.first { it.loaded && it.fields.name.isNotEmpty() } }
        return vm
    }

    @Test fun editOfAnAccountWithNoTransactionsAndAStoredBalanceOffersOnlyTheSameSide() = runTest {
        val vm = loadedEdit(savedAccount(AccountType.SAVINGS, opening = 100_000))
        val s = vm.state.value
        assertFalse(s.typeFamilyLocked)
        assertTrue(s.typeSideLocked)
        assertTrue(s.typeRestricted)
        assertEquals(
            listOf(AccountType.SAVINGS, AccountType.CURRENT, AccountType.CASH, AccountType.E_WALLET),
            s.allowedTypes,
        )
        vm.setType(AccountType.CREDIT_CARD)
        assertEquals(AccountType.SAVINGS, vm.state.value.fields.type)
        vm.setType(AccountType.CASH)
        assertEquals(AccountType.CASH, vm.state.value.fields.type)
    }

    @Test fun editOfADebtAccountWithNoTransactionsOffersCardBnplAndLoan() = runTest {
        val vm = loadedEdit(savedAccount(AccountType.CREDIT_CARD, opening = 20_000))
        assertEquals(
            listOf(AccountType.CREDIT_CARD, AccountType.BNPL, AccountType.LOAN),
            vm.state.value.allowedTypes,
        )
        vm.setType(AccountType.SAVINGS)
        assertEquals(AccountType.CREDIT_CARD, vm.state.value.fields.type)
        vm.setType(AccountType.LOAN)
        assertEquals(AccountType.LOAN, vm.state.value.fields.type)
    }

    @Test fun editOfAnAccountWithNoTransactionsAndAZeroBalanceOffersEveryType() = runTest {
        val id = savedAccount(AccountType.SAVINGS, opening = 0)
        val vm = loadedEdit(id)
        val s = vm.state.value
        assertFalse(s.typeRestricted)
        assertEquals(AccountType.entries.toList(), s.allowedTypes)
        vm.setType(AccountType.CREDIT_CARD)
        assertEquals(AccountType.CREDIT_CARD, vm.state.value.fields.type)
        vm.setCreditLimitText("5000", myr)
        vm.save(myr)
        assertEquals(AccountFormEvent.Saved(id), real { vm.events.first() })
        assertEquals(AccountType.CREDIT_CARD, accounts.observeAccount(id).first()!!.account.type)
    }

    @Test fun editOfAnAccountWithTransactionsStaysInItsFamilyWhateverTheBalance() = runTest {
        val vm = loadedEdit(savedAccount(AccountType.SAVINGS, opening = 0, withTransaction = true))
        assertTrue(vm.state.value.typeFamilyLocked)
        assertEquals(
            listOf(AccountType.SAVINGS, AccountType.CURRENT, AccountType.CASH, AccountType.E_WALLET),
            vm.state.value.allowedTypes,
        )
    }

    @Test fun fullNumberInTheNameOrProviderIsShownOnTheFieldAndClearsOnEdit() = runTest {
        val vm = vm()
        vm.setName("Daily 12345678")
        vm.setProvider("River Bank")
        vm.setBalanceText("10", myr)
        vm.save(myr)
        val state = real { vm.state.first { !it.saving && it.fieldErrors.isNotEmpty() } }
        assertEquals(setOf(AccountFieldError.NAME_HAS_FULL_NUMBER), state.fieldErrors)
        assertTrue(accounts.observeAccounts(includeArchived = true).first().isEmpty())

        vm.setName("Daily 1234567")
        assertTrue(vm.state.value.fieldErrors.isEmpty())
        vm.setProvider("Bank 1234 5678")
        vm.save(myr)
        val second = real { vm.state.first { !it.saving && it.fieldErrors.isNotEmpty() } }
        assertEquals(setOf(AccountFieldError.PROVIDER_HAS_FULL_NUMBER), second.fieldErrors)
        vm.setProvider("Bank 123 4567")
        assertTrue(vm.state.value.fieldErrors.isEmpty())
        vm.save(myr)
        real { vm.events.first() } as AccountFormEvent.Saved
    }

    @Test fun aKeywordWithAFullNumberIsRefusedWhenAddedAndASevenDigitOneIsKept() {
        val vm = vm()
        assertFalse(vm.addKeywordAlias("acct 1234-5678"))
        assertTrue(AccountFieldError.KEYWORD_HAS_FULL_NUMBER in vm.state.value.fieldErrors)
        assertTrue(vm.state.value.fields.aliases.isEmpty())
        vm.onKeywordTextChanged()
        assertTrue(vm.state.value.fieldErrors.isEmpty())
        assertTrue(vm.addKeywordAlias("acct 123-4567"))
        assertEquals(listOf(AccountAlias(MatcherKind.KEYWORD, "acct 123-4567")), vm.state.value.fields.aliases)
        assertTrue(vm.state.value.fieldErrors.isEmpty())
    }

    @Test fun anAppAliasWithDigitsIsNotChecked() {
        val vm = vm()
        vm.toggleAppAlias("com.example.app12345678")
        assertEquals(listOf(AccountAlias(MatcherKind.APP, "com.example.app12345678")), vm.state.value.fields.aliases)
        assertTrue(vm.state.value.fieldErrors.isEmpty())
    }

    @Test fun draftSurvivesThroughSavedState() {
        val handle = SavedStateHandle()
        vm(handle = handle).apply {
            setName("Coral Card")
            setType(AccountType.CREDIT_CARD)
            setProvider("Palm Bank")
            setLast4("5678")
            setCreditLimitText("5000", myr)
            setStatementDate(LocalDate.of(2026, 12, 15))
            setDueDayText("5")
            addKeywordAlias("CORAL")
        }
        val restored = vm(handle = handle).state.value.fields
        assertEquals("Coral Card", restored.name)
        assertEquals(AccountType.CREDIT_CARD, restored.type)
        assertEquals("Palm Bank", restored.provider)
        assertEquals("5678", restored.last4)
        assertEquals("5000", restored.creditLimitText)
        assertEquals(LocalDate.of(2026, 12, 15), restored.statementDate)
        assertEquals("5", restored.dueDayText)
        assertEquals(listOf(AccountAlias(MatcherKind.KEYWORD, "CORAL")), restored.aliases)
    }
}
