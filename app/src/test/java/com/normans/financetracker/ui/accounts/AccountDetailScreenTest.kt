package com.normans.financetracker.ui.accounts

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.account.AccountAlias
import com.normans.financetracker.account.AccountForm
import com.normans.financetracker.account.OpeningBalance
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountSaveResult
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.MatcherKind
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.NBSP
import com.normans.financetracker.ui.TestTheme
import com.normans.financetracker.ui.capture.InstalledApp
import com.normans.financetracker.ui.capture.InstalledApps
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AccountDetailScreenTest {
    @get:Rule val compose = createComposeRule()
    private val t = TestDb()
    private val accounts = AccountRepository(t.db, t.time)
    private val fakeApps = InstalledApps {
        listOf(InstalledApp("com.example.harbour", "Harbour Pay", null))
    }

    @After fun close() = t.close()

    private fun show(
        id: String,
        onEdit: (String) -> Unit = {},
        onOpenTransaction: (String) -> Unit = {},
        onBackToAccounts: () -> Unit = {},
    ) {
        val vm = AccountDetailViewModel(id, accounts, fakeApps)
        compose.setContent {
            TestTheme {
                AccountDetailScreen(
                    vm = vm,
                    onBack = {},
                    onEdit = onEdit,
                    onOpenTransaction = onOpenTransaction,
                    onBackToAccounts = onBackToAccounts,
                )
            }
        }
    }

    private fun waitForText(text: String) {
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun assetDetailShowsBalanceAliasesEmptyTransactionsAndEditAction() {
        var editedId: String? = null
        val id = runBlocking {
            val form = AccountForm(
                name = "Harbour Savings",
                type = AccountType.SAVINGS,
                provider = "River Bank",
                last4 = "1234",
                aliases = listOf(
                    AccountAlias(MatcherKind.APP, "com.example.harbour"),
                    AccountAlias(MatcherKind.KEYWORD, "HRB"),
                ),
            )
            (accounts.add(form, OpeningBalance(250_000)) as AccountSaveResult.Saved).accountId
        }
        show(id, onEdit = { editedId = it })
        waitForText("Harbour Savings")

        compose.onNodeWithText("River Bank · Savings · **** 1234").assertIsDisplayed()
        compose.onNodeWithText("RM${NBSP}2,500.00").assertIsDisplayed()
        compose.onNodeWithText("Balance anchored 9 Dec, 11:43").assertIsDisplayed()
        waitForText("Aliases: Harbour Pay · HRB")
        compose.onNodeWithText("Aliases: Harbour Pay · HRB").assertIsDisplayed()
        compose.onNodeWithText("No transactions on this account yet.").assertIsDisplayed()

        compose.onNodeWithTag("account_detail_edit").performClick()
        assertEquals(id, editedId)
    }

    @Test fun revolvingDetailShowsUtilizationStatementAndDueDay() {
        val id = runBlocking {
            val form = AccountForm(
                name = "Coral Card",
                type = AccountType.CREDIT_CARD,
                provider = "Palm Bank",
                last4 = "5678",
                creditLimitMinor = 500_000,
                statementDate = LocalDate.of(2026, 11, 15),
                dueDay = 5,
            )
            (accounts.add(form, OpeningBalance(120_000)) as AccountSaveResult.Saved).accountId
        }
        show(id)
        waitForText("Coral Card")

        compose.onNodeWithText("Available credit").assertIsDisplayed()
        compose.onNodeWithText("RM${NBSP}3,800.00").assertIsDisplayed()
        compose.onNodeWithText("Used: RM${NBSP}1,200.00 / RM${NBSP}5,000.00 (24%)").assertIsDisplayed()
        compose.onNodeWithText("Next statement 15 Dec · Due day 5").assertIsDisplayed()
    }

    @Test fun loanDetailShowsPaidOffAndNoCreditLimit() {
        val id = runBlocking {
            val form = AccountForm(
                name = "Cedar Loan",
                type = AccountType.LOAN,
                provider = "Oak Finance",
                principalMinor = 1_000_000,
                dueDay = 20,
            )
            (accounts.add(form, OpeningBalance(400_000)) as AccountSaveResult.Saved).accountId
        }
        show(id)
        waitForText("Cedar Loan")

        compose.onNodeWithText("Outstanding").assertIsDisplayed()
        compose.onNodeWithText("RM${NBSP}4,000.00").assertIsDisplayed()
        compose.onNodeWithText("Paid off 60%").assertIsDisplayed()
        compose.onNodeWithText("Due day 20").assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasText("Available credit", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test fun transactionListMarksNotCountedRowsAndRendersAdjustmentsNeutrally() {
        var openedTx: String? = null
        val id = runBlocking {
            val form = AccountForm(name = "Harbour Savings", type = AccountType.SAVINGS, provider = "River Bank")
            val accId = (accounts.add(form, OpeningBalance(100_000)) as AccountSaveResult.Saved).accountId
            // Row after anchor -> countsInBalance = true
            t.ledger.addManual(
                t.draft(TxType.EXPENSE, 2_500, LocalDate.of(2026, 12, 10), "Fresh Bread", LocalTime.of(9, 0))
                    .copy(accountId = accId),
                "MYR",
            )
            // Row before anchor -> countsInBalance = false
            t.ledger.addManual(
                t.draft(TxType.EXPENSE, 1_500, LocalDate.of(2026, 12, 4), "Old Coffee", LocalTime.of(9, 0))
                    .copy(accountId = accId),
                "MYR",
            )
            // Balance Adjustment row (stored as INCOME internally, isAdjustment = true)
            val adjOcc = t.draft(TxType.INCOME, 1_000, LocalDate.of(2026, 12, 8), AccountRepository.ADJUSTMENT_TITLE).occurrence
            t.db.transactions().insert(
                TransactionEntity(
                    id = "adj-1",
                    type = TxType.INCOME,
                    amountMinor = 1_000,
                    currencyCode = "MYR",
                    title = "Ignored custom title",
                    categoryId = null,
                    note = null,
                    occurredAt = adjOcc.instant,
                    utcOffsetMinutes = adjOcc.utcOffsetMinutes,
                    localDate = adjOcc.localDate,
                    source = TxSource.MANUAL,
                    importBatchId = null,
                    sourceHash = null,
                    sourceApp = null,
                    notificationKey = null,
                    createdAt = adjOcc.instant,
                    updatedAt = adjOcc.instant,
                    accountId = accId,
                    isAdjustment = true,
                ),
            )
            accId
        }
        show(id, onOpenTransaction = { openedTx = it })
        waitForText("Harbour Savings")
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasContentDescription("Balance Adjustment, RM${NBSP}10.00, 8 December"))
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Balance reflects only the after-anchor expense (1000.00 - 25.00 = 975.00)
        compose.onNodeWithText("RM${NBSP}975.00").assertIsDisplayed()

        // Counting row: normal spoken label, no not-counted suffix
        compose.onNodeWithContentDescription(
            "Expense, Fresh Bread, minus RM${NBSP}25.00, 10 December",
        ).assertIsDisplayed()

        // Before-anchor row: marked as not counted
        compose.onNodeWithContentDescription(
            "Expense, Old Coffee, minus RM${NBSP}15.00, 4 December, not counted in balance",
        ).assertIsDisplayed()

        // Adjustment row: neutral spoken label (no income/expense, no sign, no not-counted suffix), titled Balance Adjustment
        compose.onNodeWithContentDescription(
            "Balance Adjustment, RM${NBSP}10.00, 8 December",
        ).assertIsDisplayed()
        assertTrue(
            compose.onAllNodes(hasContentDescription("Income, Balance Adjustment", substring = true))
                .fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(
            compose.onAllNodes(hasContentDescription("Balance Adjustment", substring = true) and hasContentDescription("not counted", substring = true))
                .fetchSemanticsNodes().isEmpty(),
        )

        compose.onNodeWithContentDescription("Balance Adjustment, RM${NBSP}10.00, 8 December").performClick()
        assertEquals("adj-1", openedTx)
    }

    @Test fun missingAccountShowsNotFound() {
        var returned = false
        show("missing-account", onBackToAccounts = { returned = true })
        waitForText("This account no longer exists.")
        compose.onNodeWithText("Back to Accounts").performClick()
        assertTrue(returned)
    }
}
