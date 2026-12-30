package com.normans.financetracker.ui.accounts

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.account.AccountBalances
import com.normans.financetracker.account.AccountRules
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.data.AccountWithBalance
import com.normans.financetracker.data.db.AccountEntity
import com.normans.financetracker.data.db.terms
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.ui.KL
import com.normans.financetracker.ui.MINUS
import com.normans.financetracker.ui.NBSP
import com.normans.financetracker.ui.TestTheme
import com.normans.financetracker.ui.components.Formatting
import com.normans.financetracker.ui.components.LocalFormatting
import com.normans.financetracker.ui.navigation.Tab
import com.normans.financetracker.ui.theme.FinanceTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AccountsScreenTest {
    @get:Rule val compose = createComposeRule()
    private val today = LocalDate.of(2026, 12, 9)
    private val now = LocalDateTime.of(2026, 12, 9, 11, 43).atZone(KL).toInstant()

    private fun accountItem(
        id: String,
        name: String,
        type: AccountType,
        provider: String,
        anchorMinor: Long,
        last4: String? = null,
        creditLimitMinor: Long? = null,
        principalMinor: Long? = null,
        statementDate: LocalDate? = null,
        dueDay: Int? = null,
    ): AccountWithBalance {
        val entity = AccountEntity(
            id = id,
            name = name,
            type = type,
            provider = provider,
            last4 = last4,
            anchorMinor = anchorMinor,
            balanceAsOf = AccountRules.anchorInstant(now),
            asOfDate = today,
            creditLimitMinor = creditLimitMinor,
            principalMinor = principalMinor,
            statementDate = statementDate,
            dueDay = dueDay,
            createdAt = now,
            updatedAt = now,
        )
        return AccountWithBalance(
            account = entity,
            balance = AccountBalances.compute(entity.terms(), null, today),
            maskedNumber = AccountRules.maskedNumber(last4),
        )
    }

    private fun show(
        state: AccountsUiState,
        onAdd: () -> Unit = {},
        onOpen: (String) -> Unit = {},
        onRetry: () -> Unit = {},
    ) {
        compose.setContent {
            TestTheme {
                AccountsScreen(
                    state = state,
                    onAddAccount = onAdd,
                    onOpenAccount = onOpen,
                    onRetry = onRetry,
                )
            }
        }
    }

    @Test fun bottomNavigationIncludesAccountsBetweenHomeAndAdd() {
        assertEquals(listOf(Tab.HOME, Tab.ACCOUNTS, Tab.ADD, Tab.SETTINGS), Tab.entries)
    }

    @Test fun emptyStateOffersAddAccount() {
        var added = false
        show(AccountsUiState(loading = false), onAdd = { added = true })
        compose.onNodeWithText("No accounts yet.").assertIsDisplayed()
        compose.onNodeWithText("Add account").performClick()
        assertTrue(added)
    }

    @Test fun filledListShowsAssetRevolvingAndLoanCards() {
        var openedId: String? = null
        val savings = accountItem(
            id = "a1",
            name = "Harbour Savings",
            type = AccountType.SAVINGS,
            provider = "River Bank",
            anchorMinor = 385_000,
            last4 = "1234",
        )
        val cash = accountItem(
            id = "a2",
            name = "Overdrawn Wallet",
            type = AccountType.CASH,
            provider = "Cash",
            anchorMinor = -2_500,
        )
        val card = accountItem(
            id = "d1",
            name = "Coral Card",
            type = AccountType.CREDIT_CARD,
            provider = "Palm Bank",
            anchorMinor = 120_000,
            last4 = "5678",
            creditLimitMinor = 500_000,
            statementDate = LocalDate.of(2026, 11, 15),
            dueDay = 5,
        )
        val loan = accountItem(
            id = "d2",
            name = "Cedar Loan",
            type = AccountType.LOAN,
            provider = "Oak Finance",
            anchorMinor = 500_000,
            principalMinor = 1_000_000,
            dueDay = 25,
        )
        show(
            AccountsUiState(loading = false, assets = listOf(savings, cash), debts = listOf(card, loan)),
            onOpen = { openedId = it },
        )

        compose.onNodeWithText("ASSETS").assertIsDisplayed()
        compose.onNodeWithText("Harbour Savings").assertIsDisplayed()
        compose.onNodeWithText("**** 1234").assertIsDisplayed()
        compose.onNodeWithText("River Bank · Savings").assertIsDisplayed()
        compose.onNodeWithText("RM${NBSP}3,850.00").assertIsDisplayed()
        compose.onNodeWithText("${MINUS}RM${NBSP}25.00").assertIsDisplayed()

        compose.onNodeWithTag("accounts_list").performScrollToNode(hasText("Coral Card"))
        compose.onNodeWithText("DEBT").assertIsDisplayed()
        compose.onNodeWithText("Coral Card").assertIsDisplayed()
        compose.onNodeWithText("**** 5678").assertIsDisplayed()
        compose.onNodeWithText("Available: RM${NBSP}3,800.00").assertIsDisplayed()
        compose.onNodeWithText("Used: RM${NBSP}1,200.00 / RM${NBSP}5,000.00 (24%)").assertIsDisplayed()
        compose.onNodeWithText("Next statement 15 Dec · Due day 5").assertIsDisplayed()

        compose.onNodeWithTag("accounts_list").performScrollToNode(hasText("Cedar Loan"))
        compose.onNodeWithText("Cedar Loan").assertIsDisplayed()
        compose.onNodeWithText("Outstanding: RM${NBSP}5,000.00").assertIsDisplayed()
        compose.onNodeWithText("Paid off 50%").assertIsDisplayed()
        compose.onNodeWithText("Due day 25").assertIsDisplayed()

        compose.onNodeWithTag("account_card_d2").performClick()
        assertEquals("d2", openedId)
    }

    @Test fun overpaidAndOverLimitRevolvingCardsDisplayAccurately() {
        val overpaid = accountItem(
            id = "c1",
            name = "Breeze Card",
            type = AccountType.CREDIT_CARD,
            provider = "Palm Bank",
            anchorMinor = -20_000,
            creditLimitMinor = 500_000,
        )
        val overLimit = accountItem(
            id = "c2",
            name = "Pebble BNPL",
            type = AccountType.BNPL,
            provider = "Pebble Pay",
            anchorMinor = 110_000,
            creditLimitMinor = 100_000,
        )
        show(AccountsUiState(loading = false, debts = listOf(overpaid, overLimit)))

        compose.onNodeWithText("Available: RM${NBSP}5,200.00").assertIsDisplayed()
        compose.onNodeWithText("In credit RM${NBSP}200.00 · Limit RM${NBSP}5,000.00 (0%)").assertIsDisplayed()

        compose.onNodeWithTag("accounts_list").performScrollToNode(hasText("Pebble BNPL"))
        compose.onNodeWithText("Available: ${MINUS}RM${NBSP}100.00").assertIsDisplayed()
        compose.onNodeWithText("Used: RM${NBSP}1,100.00 / RM${NBSP}1,000.00 (110%)").assertIsDisplayed()
    }

    @Test fun loanCardNeverShowsAvailableCreditOrLimit() {
        val loan = accountItem(
            id = "l1",
            name = "Cedar Loan",
            type = AccountType.LOAN,
            provider = "Oak Finance",
            anchorMinor = 250_000,
        )
        show(AccountsUiState(loading = false, debts = listOf(loan)))

        compose.onNodeWithText("Outstanding: RM${NBSP}2,500.00").assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasText("Available", substring = true)).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("Limit", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test fun readErrorShowsTryAgainButton() {
        var retried = false
        show(AccountsUiState(loading = false, error = true), onRetry = { retried = true })
        compose.onNodeWithText("Couldn't load your accounts.").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertTrue(retried)
    }

    @Test fun maskedNumberStacksBelowNameAtLargeFontSize() {
        val savings = accountItem(
            id = "a1",
            name = "Harbour Savings",
            type = AccountType.SAVINGS,
            provider = "River Bank",
            anchorMinor = 100_000,
            last4 = "1234",
        )
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 2f)) {
                TestTheme {
                    AccountsScreen(
                        state = AccountsUiState(loading = false, assets = listOf(savings)),
                        onAddAccount = {},
                        onOpenAccount = {},
                        onRetry = {},
                    )
                }
            }
        }
        val nameBounds = compose.onNodeWithText("Harbour Savings", useUnmergedTree = true).getBoundsInRoot()
        val maskBounds = compose.onNodeWithText("**** 1234", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("masked number should sit below name: name=$nameBounds mask=$maskBounds", maskBounds.top >= nameBounds.bottom)
    }

    @Test fun rendersInDarkTheme() {
        val savings = accountItem(
            id = "a1",
            name = "Harbour Savings",
            type = AccountType.SAVINGS,
            provider = "River Bank",
            anchorMinor = 100_000,
        )
        compose.setContent {
            val formatting = Formatting(Locale.forLanguageTag("en-MY"), CurrencyCatalog.get("MYR"), false) { KL }
            FinanceTheme(ThemeSetting.DARK) {
                CompositionLocalProvider(LocalFormatting provides formatting) {
                    AccountsScreen(
                        state = AccountsUiState(loading = false, assets = listOf(savings)),
                        onAddAccount = {},
                        onOpenAccount = {},
                        onRetry = {},
                    )
                }
            }
        }
        compose.onNodeWithContentDescription("Add account").assertIsDisplayed()
        compose.onNodeWithText("Harbour Savings").assertIsDisplayed()
    }
}
