package com.normans.financetracker.ui.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.data.db.MonthTotals
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.MINUS
import com.normans.financetracker.ui.NBSP
import com.normans.financetracker.ui.TestTheme
import com.normans.financetracker.ui.components.SummaryHeader
import com.normans.financetracker.ui.listRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.YearMonth

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi") // a phone-size screen, like the Pixel AVDs
class HomeScreenTest {
    @get:Rule val compose = createComposeRule()
    private val dec = YearMonth.of(2026, 12)

    private fun show(state: HomeUiState, onFilter: (TxType?) -> Unit = {}, onAdd: () -> Unit = {}, onRetry: () -> Unit = {}) {
        compose.setContent {
            TestTheme {
                HomeScreen(
                    state = state, highlightId = null, onPreviousMonth = {}, onNextMonth = {}, onToday = {},
                    onFilter = onFilter, onRetry = onRetry, onAddInMonth = onAdd, onOpenTransaction = {}, onHighlightShown = {},
                )
            }
        }
    }

    @Test fun filledMonthShowsBalanceTotalsAndRows() {
        show(
            HomeUiState(
                loading = false, greetingName = "Alex", month = dec, balanceMinor = 124_050,
                totals = MonthTotals(2, 80_000, 55_950),
                rows = listOf(
                    listRow("Grocery", 4_210, TxType.EXPENSE, category = "Groceries"),
                    listRow("Salary", 80_000, TxType.INCOME),
                ),
            ),
        )
        compose.onNodeWithText("Alex").assertIsDisplayed()
        compose.onNodeWithText("December 2026").assertIsDisplayed()
        compose.onNodeWithText("RM${NBSP}1,240.50").assertIsDisplayed()
        compose.onNodeWithText("+RM${NBSP}800.00").assertIsDisplayed()
        compose.onNodeWithText("${MINUS}RM${NBSP}559.50").assertIsDisplayed()
        compose.onNodeWithContentDescription(
            "Expense, Grocery, minus RM${NBSP}42.10, 8 December, Groceries",
        ).assertIsDisplayed()
    }

    @Test fun blankNameShowsTheDefaultGreeting() {
        show(HomeUiState(loading = false, month = dec, balanceMinor = 0, totals = MonthTotals.EMPTY))
        compose.onNodeWithText("Your money").assertIsDisplayed()
    }

    @Test fun emptyMonthKeepsTheBalanceAndOffersAdd() {
        var added = false
        show(
            HomeUiState(loading = false, month = dec, balanceMinor = 124_050, totals = MonthTotals.EMPTY),
            onAdd = { added = true },
        )
        compose.onNodeWithText("RM${NBSP}1,240.50").assertIsDisplayed()
        compose.onNodeWithText("+RM${NBSP}0.00").assertIsDisplayed()
        compose.onNodeWithText("${MINUS}RM${NBSP}0.00").assertIsDisplayed()
        compose.onNodeWithText("No transactions this month").assertIsDisplayed()
        compose.onNodeWithText("Add transaction").performClick()
        assertTrue(added)
    }

    @Test fun emptyFilterIsItsOwnStateWithShowAll() {
        var filter: TxType? = TxType.INCOME
        show(
            HomeUiState(loading = false, month = dec, balanceMinor = 0, totals = MonthTotals(1, 0, 100), filter = TxType.INCOME),
            onFilter = { filter = it },
        )
        compose.onNodeWithText("No income this month").assertIsDisplayed()
        compose.onNodeWithText("Show all").performClick()
        assertEquals(null, filter)
    }

    @Test fun negativeBalanceShowsTheMinusSign() {
        show(HomeUiState(loading = false, month = dec, balanceMinor = -12_000, totals = MonthTotals.EMPTY))
        compose.onNodeWithText("${MINUS}RM${NBSP}120.00").assertIsDisplayed()
    }

    @Test fun readErrorReplacesTheSummaryWithRetry() {
        var retried = false
        show(HomeUiState(loading = false, error = true, month = dec), onRetry = { retried = true })
        compose.onNodeWithText("Couldn't load your transactions.").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertTrue(retried)
    }

    @Test fun todayButtonAppearsOnlyAwayFromTheCurrentMonth() {
        show(HomeUiState(loading = false, month = dec.minusMonths(1), isCurrentMonth = false, balanceMinor = 0, totals = MonthTotals.EMPTY))
        compose.onNodeWithText("Today").assertIsDisplayed()
    }

    @Test fun importedAndCapturedRowsCarryASourceGlyph() {
        show(
            HomeUiState(
                loading = false, month = dec, balanceMinor = 0, totals = MonthTotals(2, 0, 2_000),
                rows = listOf(
                    listRow("Coffee", 1_000, TxType.EXPENSE, source = TxSource.IMPORT, id = "a"),
                    listRow("Kedai", 1_000, TxType.EXPENSE, source = TxSource.NOTIFICATION, sourceApp = "GrabPay", id = "b"),
                ),
            ),
        )
        compose.onNodeWithContentDescription("Expense, Coffee, minus RM${NBSP}10.00, 8 December").assertIsDisplayed()
        compose.onNodeWithContentDescription("Expense, Kedai, minus RM${NBSP}10.00, 8 December").assertIsDisplayed()
    }

    @Test fun incomeAndExpensesStackAtLargeFontSizes() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 2f)) {
                TestTheme { SummaryHeader(balanceMinor = 0, incomeMinor = 0, expenseMinor = 0) }
            }
        }
        val income = compose.onNodeWithText("+RM${NBSP}0.00").getBoundsInRoot()
        val expense = compose.onNodeWithText("${MINUS}RM${NBSP}0.00").getBoundsInRoot()
        assertTrue("expenses should sit below income: income=$income expense=$expense", expense.top >= income.bottom)
    }

    @Test fun incomeAndExpensesSitSideBySideAtNormalFontSize() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1f)) {
                TestTheme { SummaryHeader(balanceMinor = 0, incomeMinor = 0, expenseMinor = 0) }
            }
        }
        val income = compose.onNodeWithText("+RM${NBSP}0.00").getBoundsInRoot()
        val expense = compose.onNodeWithText("${MINUS}RM${NBSP}0.00").getBoundsInRoot()
        assertEquals(income.top, expense.top)
    }
}
