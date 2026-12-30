package com.normans.financetracker.ui.accounts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.account.AccountForm
import com.normans.financetracker.account.AccountRules
import com.normans.financetracker.account.OpeningBalance
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountSaveResult
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.data.db.AccountEntity
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.KL
import com.normans.financetracker.ui.MINUS
import com.normans.financetracker.ui.NBSP
import com.normans.financetracker.ui.TestTheme
import com.normans.financetracker.ui.capture.InstalledApps
import com.normans.financetracker.ui.components.Formatting
import com.normans.financetracker.ui.components.LocalFormatting
import com.normans.financetracker.ui.theme.FinanceTheme
import kotlinx.coroutines.flow.first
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
import java.time.YearMonth
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AdjustBalanceTest {
    @get:Rule val compose = createComposeRule()
    private val t = TestDb()
    private val accounts = AccountRepository(t.db, t.time)
    private val emptyApps = InstalledApps { emptyList() }
    private var lastMessage: String? = null
    private var editedAccountId: String? = null

    @After fun close() = t.close()

    private fun show(
        id: String,
        fontScale: Float = 1f,
        theme: ThemeSetting = ThemeSetting.LIGHT,
    ) {
        val vm = AccountDetailViewModel(id, accounts, emptyApps)
        compose.setContent {
            val formatting = Formatting(Locale.forLanguageTag("en-MY"), CurrencyCatalog.get("MYR"), false) { KL }
            CompositionLocalProvider(
                LocalDensity provides Density(density = 1f, fontScale = fontScale),
                LocalDialogFrame provides windowlessFrame,
            ) {
                if (theme == ThemeSetting.LIGHT) {
                    TestTheme {
                        AccountDetailScreen(
                            vm = vm,
                            onBack = {},
                            onEdit = { editedAccountId = it },
                            onOpenTransaction = {},
                            onBackToAccounts = {},
                            onMessage = { lastMessage = it },
                        )
                    }
                } else {
                    FinanceTheme(theme) {
                        CompositionLocalProvider(LocalFormatting provides formatting) {
                            AccountDetailScreen(
                                vm = vm,
                                onBack = {},
                                onEdit = { editedAccountId = it },
                                onOpenTransaction = {},
                                onBackToAccounts = {},
                                onMessage = { lastMessage = it },
                            )
                        }
                    }
                }
            }
        }
    }

    /** The dialog's parts without its window: see [LocalDialogFrame]. */
    private val windowlessFrame: @Composable (DialogParts) -> Unit = { parts ->
        Surface(parts.modifier) {
            Column {
                parts.title()
                Box(Modifier.weight(1f, fill = false)) { parts.text() }
                Row {
                    parts.dismissButton()
                    parts.confirmButton()
                }
            }
        }
    }

    private fun waitForTag(tag: String) {
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForText(text: String) {
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForContentDescription(description: String) {
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForMessage() {
        compose.waitForIdle()
        compose.waitUntil(5_000) { lastMessage != null }
    }

    @Test fun assetAdjustShowsLivePreviewUpdatesBalanceWritesAdjustmentAndMarksHistoryOnly() {
        val id = runBlocking {
            val accId = (
                accounts.add(
                    AccountForm("Harbour Savings", AccountType.SAVINGS, "River Bank"),
                    OpeningBalance(100_000),
                ) as AccountSaveResult.Saved
                ).accountId
            // Row in the current minute counts against the opening anchor, and becomes history only on adjust.
            t.ledger.addManual(
                t.draft(TxType.EXPENSE, 2_500, LocalDate.of(2026, 12, 9), "Fresh Bread", LocalTime.of(11, 43))
                    .copy(accountId = accId),
                "MYR",
            )
            accId
        }

        show(id)
        waitForText("RM${NBSP}975.00")

        compose.onNodeWithTag("account_detail_adjust").performClick()
        waitForTag("adjust_balance_dialog")
        compose.onNodeWithText("Current balance: RM${NBSP}975.00").assertIsDisplayed()

        compose.onNodeWithTag("adjust_amount").performTextInput("1200")
        waitForTag("adjust_preview_card")

        compose.onNodeWithTag("adjust_preview_computed").assertTextContains("RM${NBSP}975.00", substring = true)
        compose.onNodeWithTag("adjust_preview_entered").assertTextContains("RM${NBSP}1,200.00", substring = true)
        compose.onNodeWithTag("adjust_preview_difference").assertTextContains("+RM${NBSP}225.00", substring = true)
        compose.onNodeWithTag("adjust_preview_summary").assertTextContains(
            "Writes a Balance Adjustment of RM${NBSP}225.00. Excluded from monthly Income and Expenses.",
        )
        compose.onNodeWithTag("adjust_history_only_notice").assertTextContains(
            "1 existing transaction on this account will become history only so your balance matches.",
        )

        compose.onNodeWithTag("adjust_confirm").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("adjust_balance_dialog")).fetchSemanticsNodes().isEmpty()
        }
        waitForMessage()
        waitForText("RM${NBSP}1,200.00")

        assertEquals("Balance adjusted to RM${NBSP}1,200.00 (+RM${NBSP}225.00)", lastMessage)
        waitForContentDescription("Balance Adjustment, RM${NBSP}225.00, 9 December")
        compose.onNodeWithContentDescription("Balance Adjustment, RM${NBSP}225.00, 9 December").assertIsDisplayed()
        waitForContentDescription("Expense, Fresh Bread, minus RM${NBSP}25.00, 9 December, not counted in balance")
        compose.onNodeWithContentDescription(
            "Expense, Fresh Bread, minus RM${NBSP}25.00, 9 December, not counted in balance",
        ).assertIsDisplayed()

        // Monthly totals exclude the Balance Adjustment (Requirement 71.4).
        val totals = runBlocking { t.ledger.monthTotals(YearMonth.of(2026, 12)).first() }
        assertEquals(0L, totals.incomeMinor)
        assertEquals(2_500L, totals.expenseMinor)
    }

    @Test fun assetAdjustSupportsNegativeBalance() {
        val id = runBlocking {
            (
                accounts.add(
                    AccountForm("Pocket Cash", AccountType.CASH, "Cash"),
                    OpeningBalance(5_000),
                ) as AccountSaveResult.Saved
                ).accountId
        }

        show(id)
        waitForText("RM${NBSP}50.00")

        compose.onNodeWithTag("account_detail_adjust").performClick()
        waitForTag("adjust_balance_dialog")
        compose.onNodeWithTag("adjust_sign_negative").performClick()
        compose.onNodeWithTag("adjust_amount").performTextInput("25")
        waitForTag("adjust_preview_card")

        compose.onNodeWithTag("adjust_preview_entered").assertTextContains("${MINUS}RM${NBSP}25.00", substring = true)
        compose.onNodeWithTag("adjust_preview_difference").assertTextContains("${MINUS}RM${NBSP}75.00", substring = true)

        compose.onNodeWithTag("adjust_confirm").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("adjust_balance_dialog")).fetchSemanticsNodes().isEmpty()
        }
        waitForMessage()
        waitForText("${MINUS}RM${NBSP}25.00")
        assertEquals("Balance adjusted to ${MINUS}RM${NBSP}25.00 (${MINUS}RM${NBSP}75.00)", lastMessage)
    }

    @Test fun zeroDifferenceSaysNoEntryAndWritesNoAdjustmentRow() {
        val id = runBlocking {
            (
                accounts.add(
                    AccountForm("Harbour Savings", AccountType.SAVINGS, "River Bank"),
                    OpeningBalance(100_000),
                ) as AccountSaveResult.Saved
                ).accountId
        }

        show(id)
        waitForText("RM${NBSP}1,000.00")

        compose.onNodeWithTag("account_detail_adjust").performClick()
        waitForTag("adjust_balance_dialog")
        compose.onNodeWithTag("adjust_amount").performTextInput("1000")
        waitForTag("adjust_preview_card")

        compose.onNodeWithTag("adjust_preview_summary").assertTextContains(
            "Matches current balance. Updates the anchor time with no adjustment entry.",
        )

        compose.onNodeWithTag("adjust_confirm").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("adjust_balance_dialog")).fetchSemanticsNodes().isEmpty()
        }
        waitForMessage()

        assertEquals("Balance adjusted to RM${NBSP}1,000.00 · No adjustment entry", lastMessage)
        assertEquals(0, runBlocking { t.db.transactions().count() })
    }

    @Test fun revolvingAdjustSupportsAvailableCreditIncludingOverpaid() {
        val id = runBlocking {
            (
                accounts.add(
                    AccountForm(
                        name = "Coral Card",
                        type = AccountType.CREDIT_CARD,
                        provider = "Palm Bank",
                        creditLimitMinor = 500_000,
                    ),
                    OpeningBalance(120_000),
                ) as AccountSaveResult.Saved
                ).accountId
        }

        show(id)
        waitForText("RM${NBSP}3,800.00")

        compose.onNodeWithTag("account_detail_adjust").performClick()
        waitForTag("adjust_balance_dialog")
        compose.onNodeWithText("Available credit: RM${NBSP}3,800.00").assertIsDisplayed()
        compose.onNodeWithText("Current outstanding: RM${NBSP}1,200.00").assertIsDisplayed()

        compose.onNodeWithTag("adjust_mode_available").performClick()
        compose.onNodeWithTag("adjust_amount").performTextInput("5200")
        waitForTag("adjust_preview_card")

        compose.onNodeWithTag("adjust_preview_computed_available").assertTextContains("RM${NBSP}3,800.00", substring = true)
        compose.onNodeWithTag("adjust_preview_entered_available").assertTextContains("RM${NBSP}5,200.00", substring = true)
        compose.onNodeWithTag("adjust_preview_entered").assertTextContains("In credit RM${NBSP}200.00", substring = true)
        compose.onNodeWithTag("adjust_preview_difference").assertTextContains("${MINUS}RM${NBSP}1,400.00", substring = true)

        compose.onNodeWithTag("adjust_confirm").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("adjust_balance_dialog")).fetchSemanticsNodes().isEmpty()
        }
        waitForMessage()
        waitForText("RM${NBSP}5,200.00")
        compose.onNodeWithText("In credit RM${NBSP}200.00 · Limit RM${NBSP}5,000.00 (0%)").assertIsDisplayed()
        assertEquals("Balance adjusted · Available RM${NBSP}5,200.00 (${MINUS}RM${NBSP}1,400.00)", lastMessage)
    }

    @Test fun revolvingMissingCreditLimitOffersEditAccount() {
        val id = "card-no-limit"
        runBlocking {
            val now = t.time.now()
            t.db.accounts().insert(
                AccountEntity(
                    id = id,
                    name = "Pebble BNPL",
                    type = AccountType.BNPL,
                    provider = "Pebble Pay",
                    anchorMinor = 50_000,
                    balanceAsOf = AccountRules.anchorInstant(now),
                    asOfDate = t.time.today(),
                    creditLimitMinor = null,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        }

        show(id)
        waitForText("Pebble BNPL")

        compose.onNodeWithTag("account_detail_adjust").performClick()
        waitForTag("adjust_balance_dialog")
        compose.onNodeWithTag("adjust_mode_available").performClick()
        compose.onNodeWithTag("adjust_amount").performTextInput("100")
        waitForTag("adjust_edit_credit_limit")

        compose.onNodeWithText("Set a credit limit first").assertIsDisplayed()
        compose.onNodeWithTag("adjust_edit_credit_limit").performClick()
        assertEquals(id, editedAccountId)
    }

    @Test fun loanAdjustShowsOutstandingOnlyAndNeverOffersAvailableCredit() {
        val id = runBlocking {
            (
                accounts.add(
                    AccountForm(
                        name = "Cedar Loan",
                        type = AccountType.LOAN,
                        provider = "Oak Finance",
                        principalMinor = 1_000_000,
                    ),
                    OpeningBalance(500_000),
                ) as AccountSaveResult.Saved
                ).accountId
        }

        show(id)
        waitForText("RM${NBSP}5,000.00")

        compose.onNodeWithTag("account_detail_adjust").performClick()
        waitForTag("adjust_balance_dialog")
        assertTrue(compose.onAllNodes(hasTestTag("adjust_mode_available")).fetchSemanticsNodes().isEmpty())
        assertTrue(
            compose.onAllNodes(hasText("Available credit", substring = true) and hasAnyAncestor(hasTestTag("adjust_balance_dialog")))
                .fetchSemanticsNodes().isEmpty(),
        )

        compose.onNodeWithTag("adjust_amount").performTextInput("4000")
        waitForTag("adjust_preview_card")
        compose.onNodeWithTag("adjust_preview_difference").assertTextContains("${MINUS}RM${NBSP}1,000.00", substring = true)

        compose.onNodeWithTag("adjust_confirm").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("adjust_balance_dialog")).fetchSemanticsNodes().isEmpty()
        }
        waitForText("RM${NBSP}4,000.00")
        compose.onNodeWithText("Paid off 60%").assertIsDisplayed()
    }

    @Test fun archivedAccountMayBeAdjusted() {
        val id = runBlocking {
            val accId = (
                accounts.add(
                    AccountForm("Old Wallet", AccountType.E_WALLET, "Breeze Pay"),
                    OpeningBalance(20_000),
                ) as AccountSaveResult.Saved
                ).accountId
            accounts.archive(accId)
            accId
        }

        show(id)
        waitForText("RM${NBSP}200.00")

        compose.onNodeWithTag("account_detail_adjust").performClick()
        waitForTag("adjust_balance_dialog")
        compose.onNodeWithTag("adjust_amount").performTextInput("350")
        waitForTag("adjust_preview_card")
        compose.onNodeWithTag("adjust_confirm").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("adjust_balance_dialog")).fetchSemanticsNodes().isEmpty()
        }
        waitForText("RM${NBSP}350.00")
    }

    @Test fun emptyAndTooLargeInputsShowValidationErrorsAndWriteNothing() {
        val id = runBlocking {
            (
                accounts.add(
                    AccountForm("Harbour Savings", AccountType.SAVINGS, "River Bank"),
                    OpeningBalance(10_000),
                ) as AccountSaveResult.Saved
                ).accountId
        }

        show(id)
        waitForText("RM${NBSP}100.00")

        compose.onNodeWithTag("account_detail_adjust").performClick()
        waitForTag("adjust_balance_dialog")

        compose.onNodeWithTag("adjust_confirm").performClick()
        compose.onNodeWithText("Enter a valid amount").assertIsDisplayed()
        assertEquals(0, runBlocking { t.db.transactions().count() })

        compose.onNodeWithTag("adjust_amount").performTextInput("10000000000.00")
        compose.onNodeWithText("That amount is too large.").assertIsDisplayed()
        compose.onNodeWithTag("adjust_confirm").performClick()
        assertEquals(0, runBlocking { t.db.transactions().count() })
    }

    @Test fun appliedPlanShownWhenBalanceChangesBetweenPreviewAndConfirm() {
        val id = runBlocking {
            (
                accounts.add(
                    AccountForm("Harbour Savings", AccountType.SAVINGS, "River Bank"),
                    OpeningBalance(100_000),
                ) as AccountSaveResult.Saved
                ).accountId
        }

        show(id)
        waitForText("RM${NBSP}1,000.00")

        compose.onNodeWithTag("account_detail_adjust").performClick()
        waitForTag("adjust_balance_dialog")
        compose.onNodeWithTag("adjust_amount").performTextInput("1200")
        waitForTag("adjust_preview_card")
        compose.onNodeWithTag("adjust_preview_difference").assertTextContains("+RM${NBSP}200.00", substring = true)

        // A transaction arrives after the preview was calculated: computed is now RM 1,050.00.
        runBlocking {
            t.ledger.addManual(
                t.draft(TxType.INCOME, 5_000, LocalDate.of(2026, 12, 9), "Late Refund", LocalTime.of(11, 43))
                    .copy(accountId = id),
                "MYR",
            )
        }

        compose.onNodeWithTag("adjust_confirm").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("adjust_balance_dialog")).fetchSemanticsNodes().isEmpty()
        }
        waitForMessage()

        // The snackbar reports the applied difference (+RM 150.00), not the stale preview (+RM 200.00).
        assertEquals("Balance adjusted to RM${NBSP}1,200.00 (+RM${NBSP}150.00)", lastMessage)
        waitForContentDescription("Balance Adjustment, RM${NBSP}150.00, 9 December")
    }

    @Test fun dialogStacksPreviewAtLargeFontSizeAndRendersInDarkTheme() {
        val id = runBlocking {
            (
                accounts.add(
                    AccountForm("Harbour Savings", AccountType.SAVINGS, "River Bank"),
                    OpeningBalance(100_000),
                ) as AccountSaveResult.Saved
                ).accountId
        }

        show(id, fontScale = 2f, theme = ThemeSetting.DARK)
        waitForText("Harbour Savings")

        compose.onNodeWithTag("account_detail_adjust").performClick()
        waitForTag("adjust_balance_dialog")
        compose.onNodeWithTag("adjust_amount").performScrollTo().performTextInput("1500")
        waitForTag("adjust_preview_card")
        compose.onNodeWithTag("adjust_preview_computed").performScrollTo()

        val labelBounds = compose.onNode(
            hasText("Current balance") and hasAnyAncestor(hasTestTag("adjust_preview_computed")),
            useUnmergedTree = true,
        ).getBoundsInRoot()
        val valueBounds = compose.onNode(
            hasText("RM${NBSP}1,000.00") and hasAnyAncestor(hasTestTag("adjust_preview_computed")),
            useUnmergedTree = true,
        ).getBoundsInRoot()
        assertTrue(
            "preview value should sit below label at 200% text size: label=$labelBounds value=$valueBounds",
            valueBounds.top >= labelBounds.bottom,
        )
        compose.onNodeWithTag("adjust_confirm").assertIsDisplayed()
    }
}
