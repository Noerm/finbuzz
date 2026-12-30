package com.normans.financetracker.ui.accounts

import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.account.AccountForm
import com.normans.financetracker.account.OpeningBalance
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountSaveResult
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.NBSP
import com.normans.financetracker.ui.TestTheme
import com.normans.financetracker.ui.capture.InstalledApp
import com.normans.financetracker.ui.capture.InstalledApps
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AccountFormScreenTest {
    @get:Rule val compose = createComposeRule()
    private val t = TestDb()
    private val accounts = AccountRepository(t.db, t.time)
    private val settings = SettingsRepository(t.db)
    private val fakeApps = InstalledApps {
        listOf(
            InstalledApp("com.example.harbour", "Harbour Pay", null),
            InstalledApp("com.example.coral", "Coral Mobile", null),
        )
    }

    @After fun close() = t.close()

    private fun show(editId: String? = null, fontScale: Float = 1f, onSaved: (String) -> Unit = {}) {
        val vm = AccountFormViewModel(editId, SavedStateHandle(), accounts, settings, fakeApps, t.time)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = fontScale)) {
                TestTheme {
                    AccountFormScreen(
                        vm = vm,
                        onSaved = onSaved,
                        onNotFound = {},
                        onSaveFailed = {},
                        onBack = {},
                    )
                }
            }
        }
    }

    @Test fun switchingAccountTypesShowsRevolvingAndLoanFieldsAndStatementDatePicker() {
        show()
        compose.onNodeWithText("Add account").assertIsDisplayed()
        compose.onNodeWithTag("account_balance_positive").assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasText("Credit limit")).fetchSemanticsNodes().isEmpty())

        // Switch to Credit card
        compose.onNodeWithTag("account_type").performClick()
        compose.onNodeWithTag("account_type_option_credit_card").performClick()

        compose.onNodeWithTag("account_credit_limit").performScrollTo().performTextInput("5000")
        compose.onNodeWithTag("account_balance").performScrollTo().performTextInput("1200")
        compose.onNodeWithTag("account_revolving_preview").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Available: RM${NBSP}3,800.00").assertIsDisplayed()

        // Pick and clear statement date
        compose.onNodeWithTag("account_statement_date").performScrollTo().performClick()
        compose.onNodeWithTag("statement_date_ok").performClick()
        compose.onNodeWithText("9 Dec 2026").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Repeats monthly on this day. Does not change balances.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("account_statement_date_clear").performScrollTo().performClick()
        compose.onNodeWithText("Choose date").performScrollTo().assertIsDisplayed()

        // Switch to Loan: credit limit disappears, principal appears
        compose.onNodeWithTag("account_type").performScrollTo().performClick()
        compose.onNodeWithTag("account_type_option_loan").performClick()
        assertTrue(compose.onAllNodes(hasText("Credit limit")).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("account_principal").performScrollTo().assertIsDisplayed()
    }

    @Test fun aliasesSupportAppPickerAndKeywords() {
        show()
        compose.onNodeWithTag("account_pick_apps").performScrollTo().performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("Harbour Pay")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("alias_sheet_app_com.example.harbour").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithTag("alias_app_com.example.harbour").performScrollTo().assertIsDisplayed()

        compose.onNodeWithTag("account_keyword_input").performScrollTo().performTextInput("HRB")
        compose.onNodeWithTag("account_keyword_add").performScrollTo().performClick()
        compose.onNodeWithText("HRB").performScrollTo().assertIsDisplayed()
    }

    @Test fun editModeHidesBalanceAndShowsTypeLockWhenTransactionsExist() {
        val id = runBlocking {
            val accId = (
                accounts.add(
                    AccountForm("Harbour Savings", AccountType.SAVINGS, "River Bank", last4 = "1234"),
                    OpeningBalance(100_000),
                ) as AccountSaveResult.Saved
                ).accountId
            t.ledger.addManual(
                t.draft(TxType.EXPENSE, 500, LocalDate.of(2026, 12, 10), "Snack").copy(accountId = accId),
                "MYR",
            )
            accId
        }
        show(editId = id)
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("Harbour Savings")).fetchSemanticsNodes().isNotEmpty()
        }

        compose.onNodeWithText("Edit account").assertIsDisplayed()
        compose.onNodeWithTag("account_edit_balance_note").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("account_type_locked_helper").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Account type can't switch between asset, credit, and loan while transactions exist.")
            .assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasText("Current balance")).fetchSemanticsNodes().isEmpty())
    }

    private fun savedSavings(opening: Long): String = runBlocking {
        (
            accounts.add(AccountForm("Harbour Savings", AccountType.SAVINGS, "River Bank"), OpeningBalance(opening))
                as AccountSaveResult.Saved
            ).accountId
    }

    private fun waitForText(text: String) = compose.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private val sideHelper = "To switch between money you have and money you owe, delete this account and add it again."
    private val fullNumberError = "Don't enter a full account or card number. Use Last 4 digits."

    @Test fun editWithAStoredBalanceAndNoTransactionsOffersAssetTypesAndTheHelperLine() {
        show(editId = savedSavings(opening = 100_000))
        waitForText("Harbour Savings")
        compose.onNodeWithTag("account_type_locked_helper").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(sideHelper).assertIsDisplayed()

        compose.onNodeWithTag("account_type").performScrollTo().performClick()
        compose.onNodeWithTag("account_type_option_cash").assertExists()
        assertTrue(compose.onAllNodes(hasTestTag("account_type_option_credit_card")).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasTestTag("account_type_option_loan")).fetchSemanticsNodes().isEmpty())
    }

    @Test fun editWithAZeroBalanceAndNoTransactionsOffersEveryTypeAndNoHelperLine() {
        show(editId = savedSavings(opening = 0))
        waitForText("Harbour Savings")
        assertTrue(compose.onAllNodes(hasTestTag("account_type_locked_helper")).fetchSemanticsNodes().isEmpty())

        compose.onNodeWithTag("account_type").performScrollTo().performClick()
        compose.onNodeWithTag("account_type_option_credit_card").assertExists()
        compose.onNodeWithTag("account_type_option_loan").assertExists()
    }

    @Test fun aFullNumberInTheNameShowsTheErrorOnTheFieldAndSavesNothing() {
        var saved = false
        show(onSaved = { saved = true })
        compose.onNodeWithTag("account_name").performTextInput("Daily 12345678")
        compose.onNodeWithTag("account_provider").performTextInput("River Bank")
        compose.onNodeWithTag("account_balance").performScrollTo().performTextInput("10")
        compose.onNodeWithTag("account_save").performScrollTo().performClick()
        waitForText(fullNumberError)
        compose.onNodeWithText(fullNumberError).assertIsDisplayed()
        assertTrue(!saved)
        assertTrue(runBlocking { accounts.observeAccounts(includeArchived = true).first() }.isEmpty())
    }

    @Test fun aFullNumberInTheProviderShowsTheErrorOnTheField() {
        show()
        compose.onNodeWithTag("account_name").performTextInput("Daily")
        compose.onNodeWithTag("account_provider").performTextInput("Bank 1234 5678")
        compose.onNodeWithTag("account_balance").performScrollTo().performTextInput("10")
        compose.onNodeWithTag("account_save").performScrollTo().performClick()
        waitForText(fullNumberError)
        compose.onNodeWithText(fullNumberError).assertIsDisplayed()
    }

    @Test fun aKeywordWithAFullNumberIsRefusedWhenAddedAndASevenDigitOneIsAdded() {
        show()
        compose.onNodeWithTag("account_keyword_input").performScrollTo().performTextInput("acct 1234-5678")
        compose.onNodeWithTag("account_keyword_add").performScrollTo().performClick()
        waitForText(fullNumberError)
        compose.onNodeWithText(fullNumberError).performScrollTo().assertIsDisplayed()

        compose.onNodeWithTag("account_keyword_input").performTextClearance()
        compose.onNodeWithTag("account_keyword_input").performTextInput("acct 123-4567")
        compose.onNodeWithTag("account_keyword_add").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(compose.onAllNodes(hasText(fullNumberError)).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("acct 123-4567").performScrollTo().assertIsDisplayed()
    }

    @Test fun formWorksAtLargeFontSize() {
        show(fontScale = 2f)
        compose.onNodeWithTag("account_name").assertIsDisplayed()
        compose.onNodeWithTag("account_save").performScrollTo().assertIsDisplayed()
    }
}
