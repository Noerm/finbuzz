package com.normans.financetracker.ui.detail

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.account.AccountForm
import com.normans.financetracker.account.OpeningBalance
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountSaveResult
import com.normans.financetracker.data.AdjustBalanceResult
import com.normans.financetracker.data.CategoryRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.ui.KL
import com.normans.financetracker.ui.MINUS
import com.normans.financetracker.ui.NBSP
import com.normans.financetracker.ui.TestTheme
import com.normans.financetracker.ui.components.Formatting
import com.normans.financetracker.ui.components.LocalFormatting
import com.normans.financetracker.ui.form.EditScreen
import com.normans.financetracker.ui.form.TransactionFormViewModel
import com.normans.financetracker.ui.theme.FinanceTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.YearMonth
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AdjustmentDetailTest {
    @get:Rule val compose = createComposeRule()
    private val t = TestDb()
    private val accounts = AccountRepository(t.db, t.time)
    private var deletedMonth: YearMonth? = null

    @After fun close() = t.close()

    private fun createAdjustment(openingMinor: Long, adjustedMinor: Long): Pair<String, String> = runBlocking {
        val accId = (
            accounts.add(
                AccountForm("Harbour Savings", AccountType.SAVINGS, "River Bank"),
                OpeningBalance(openingMinor),
            ) as AccountSaveResult.Saved
            ).accountId
        val adjusted = accounts.adjustBalance(accId, OpeningBalance(adjustedMinor)) as AdjustBalanceResult.Adjusted
        accId to adjusted.adjustmentId!!
    }

    private fun showDetail(
        id: String,
        fontScale: Float = 1f,
        theme: ThemeSetting = ThemeSetting.LIGHT,
    ) {
        val vm = DetailViewModel(id, t.ledger)
        compose.setContent {
            val formatting = Formatting(Locale.forLanguageTag("en-MY"), CurrencyCatalog.get("MYR"), false) { KL }
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = fontScale)) {
                if (theme == ThemeSetting.LIGHT) {
                    TestTheme {
                        DetailScreen(
                            vm = vm,
                            onBack = {},
                            onEdit = {},
                            onDeleted = { deletedMonth = it },
                            onDeleteFailed = {},
                            onBackToHome = {},
                        )
                    }
                } else {
                    FinanceTheme(theme) {
                        CompositionLocalProvider(LocalFormatting provides formatting) {
                            DetailScreen(
                                vm = vm,
                                onBack = {},
                                onEdit = {},
                                onDeleted = { deletedMonth = it },
                                onDeleteFailed = {},
                                onBackToHome = {},
                            )
                        }
                    }
                }
            }
        }
    }

    private fun waitForText(text: String) {
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun incomeDirectionAdjustmentIsReadOnlyNeutralAndDeletesWithoutChangingBalance() {
        val (accId, adjId) = createAdjustment(openingMinor = 100_000, adjustedMinor = 125_000)
        showDetail(adjId)
        waitForText("Created by Adjust Balance")

        // No Edit button, no Set category, no Category row, no Typed by hand source.
        assertTrue(compose.onAllNodes(hasContentDescription("Edit")).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("Set")).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("No category")).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("Category")).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("Typed by hand")).fetchSemanticsNodes().isEmpty())

        // Neutral unsigned amount and Balance Adjustment badge (never Income or Expense).
        compose.onNodeWithTag("detail_amount").assertTextEquals("RM${NBSP}250.00")
        compose.onNodeWithTag("detail_type_badge").assertTextEquals("Balance Adjustment")
        assertTrue(compose.onAllNodes(hasText("+RM", substring = true)).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("Income", ignoreCase = false)).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("Expense", ignoreCase = false)).fetchSemanticsNodes().isEmpty())

        // Read-only notice and adjusted minute timestamp.
        compose.onNodeWithTag("detail_adjustment_notice").assertIsDisplayed()
        compose.onNodeWithText("Wed 9 Dec 2026, 11:43").assertIsDisplayed()

        // Delete uses adjustment-specific confirmation text and leaves the account balance unchanged.
        compose.onNodeWithContentDescription("Delete").performClick()
        compose.onNodeWithText("Delete this balance adjustment?").assertIsDisplayed()
        compose.onNodeWithText("Your account balance and monthly totals will not change.").assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasText("totals will update", substring = true)).fetchSemanticsNodes().isEmpty())

        compose.onNode(hasText("Delete") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { deletedMonth != null }

        assertEquals(YearMonth.of(2026, 12), deletedMonth)
        assertNull(runBlocking { t.ledger.byId(adjId) })
        assertEquals(125_000L, runBlocking { accounts.observeAccount(accId).first()!!.balance.balanceMinor })
        assertEquals(0L, runBlocking { t.ledger.balance().first() })
    }

    @Test fun expenseDirectionAdjustmentIsNeutralWithoutMinusSign() {
        val (_, adjId) = createAdjustment(openingMinor = 100_000, adjustedMinor = 80_000)
        showDetail(adjId)
        waitForText("Created by Adjust Balance")

        compose.onNodeWithTag("detail_amount").assertTextEquals("RM${NBSP}200.00")
        compose.onNodeWithTag("detail_type_badge").assertTextEquals("Balance Adjustment")
        assertTrue(compose.onAllNodes(hasText("${MINUS}RM", substring = true)).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasContentDescription("Edit")).fetchSemanticsNodes().isEmpty())
    }

    @Test fun editScreenRefusesAdjustmentAndNavigatesBackWithoutShowingForm() {
        val (_, adjId) = createAdjustment(openingMinor = 100_000, adjustedMinor = 115_000)
        val vm = TransactionFormViewModel(
            editId = adjId,
            handle = SavedStateHandle(),
            ledger = t.ledger,
            settings = SettingsRepository(t.db),
            categories = CategoryRepository(t.db),
            time = t.time,
        )
        var backedOut = false
        compose.setContent {
            TestTheme {
                EditScreen(
                    vm = vm,
                    onDone = {},
                    onSaveFailed = {},
                    onBack = { backedOut = true },
                )
            }
        }
        compose.waitForIdle()
        compose.waitUntil(5_000) { backedOut }

        assertTrue(vm.state.value.readOnly)
        assertTrue(compose.onAllNodes(hasTestTag("form_save")).fetchSemanticsNodes().isEmpty())

        // Calling save directly on a read-only form writes nothing.
        vm.save(CurrencyCatalog.get("MYR"))
        val stored = runBlocking { t.ledger.byId(adjId)!! }
        assertEquals(15_000L, stored.amountMinor)
        assertEquals(AccountRepository.ADJUSTMENT_TITLE, stored.title)
    }

    @Test fun adjustmentDetailStacksFieldsAtLargeFontSizeAndRendersInDarkTheme() {
        val (_, adjId) = createAdjustment(openingMinor = 100_000, adjustedMinor = 125_000)
        showDetail(adjId, fontScale = 2f, theme = ThemeSetting.DARK)
        waitForText("Created by Adjust Balance")

        val labelBounds = compose.onNodeWithText("Date", useUnmergedTree = true).getBoundsInRoot()
        val valueBounds = compose.onNodeWithText("Wed 9 Dec 2026, 11:43", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(
            "date value should sit below label at 200% text size: label=$labelBounds value=$valueBounds",
            valueBounds.top >= labelBounds.bottom,
        )
        compose.onNodeWithTag("detail_adjustment_notice").assertIsDisplayed()
    }
}
