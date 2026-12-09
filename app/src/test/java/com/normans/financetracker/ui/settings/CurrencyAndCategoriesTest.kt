package com.normans.financetracker.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.MainDispatcherRule
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.data.CategoryRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.data.TransactionDraft
import com.normans.financetracker.core.time.occurrenceOf
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.NBSP
import com.normans.financetracker.ui.TestTheme
import com.normans.financetracker.ui.form.TransactionFormViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class CurrencyAndCategoriesTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val main = MainDispatcherRule()
    private val t = TestDb()
    private val settings = SettingsRepository(t.db)

    @After fun close() = t.close()

    private suspend fun <T> real(block: suspend () -> T): T =
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(5_000) { block() } }

    @Test fun emptyLedgerSwitchesAtOnceWithoutAWarning() = runBlocking {
        val vm = CurrencyPickerViewModel(settings, t.ledger)
        vm.pick(CurrencyCatalog.get("JPY"))
        real { vm.events.first() }
        assertEquals("JPY", settings.settings().first().currency.code)
        assertNull(vm.state.value.pending)
    }

    @Test fun switchingWithRowsAsksAndNeverConvertsAmounts() {
        val row = runBlocking { t.add(TxType.INCOME, 124_050, LocalDate.of(2026, 12, 1), "Salary") }
        val vm = CurrencyPickerViewModel(settings, t.ledger)
        var done = false
        compose.setContent { TestTheme { CurrencyPickerScreen(vm, onBack = {}, onDone = { done = true }, onFailed = {}) } }
        compose.onNodeWithTag("currency_search").performTextInput("yen")
        compose.onNodeWithText("JPY  Japanese yen").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Switch to JPY?")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(
            "Amounts won't be converted. RM${NBSP}1,240.50 will show as ¥${NBSP}124,050. Only the symbol and format change.",
        ).assertIsDisplayed()
        compose.onNodeWithText("Switch").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { done }
        runBlocking {
            assertEquals("JPY", settings.settings().first().currency.code)
            assertEquals(124_050L, t.ledger.byId(row.id)!!.amountMinor)
            assertEquals(124_050L, t.ledger.balance().first())
        }
    }

    @Test fun switchResetsTheSymbolPositionToTheNewCurrencyDefault() = runBlocking {
        settings.setCurrency(CurrencyCatalog.get("EUR"))
        assertTrue(settings.settings().first().symbolAfter)
        settings.setCurrency(CurrencyCatalog.get("MYR"))
        assertFalse(settings.settings().first().symbolAfter)
    }

    @Test fun noMatchMessageForUnknownSearch() {
        val vm = CurrencyPickerViewModel(settings, t.ledger)
        compose.setContent { TestTheme { CurrencyPickerScreen(vm, {}, {}, {}) } }
        compose.onNodeWithTag("currency_search").performTextInput("xyz")
        compose.onNodeWithText("No currency matches 'xyz'").assertIsDisplayed()
    }

    @Test fun renameShowsOnExistingRows() = runBlocking {
        val categories = CategoryRepository(t.db)
        val groceries = t.db.categories().allOnce().first { it.seedKey == "expense.groceries" }
        val draft = TransactionDraft(TxType.EXPENSE, 4_210, "Grocery", groceries.id, null,
            occurrenceOf(LocalDate.of(2026, 12, 8), LocalTime.NOON, t.time.zone()))
        t.ledger.addManual(draft, "MYR")
        categories.rename(groceries.id, "  Market ")
        val row = t.ledger.monthList(java.time.YearMonth.of(2026, 12), null).first().single()
        assertEquals("Market", row.categoryName)
    }

    @Test fun hiddenCategoryLeavesTheFormButStaysOnRowsAndInEdit() {
        val categories = CategoryRepository(t.db)
        val groceries = runBlocking { t.db.categories().allOnce().first { it.seedKey == "expense.groceries" } }
        val id = runBlocking {
            val draft = TransactionDraft(TxType.EXPENSE, 4_210, "Grocery", groceries.id, null,
                occurrenceOf(LocalDate.of(2026, 12, 8), LocalTime.NOON, t.time.zone()))
            t.ledger.addManual(draft, "MYR").second!!.id
        }
        runBlocking { categories.setHidden(groceries.id, true) }

        val add = TransactionFormViewModel(null, SavedStateHandle(), t.ledger, settings, categories, t.time)
        val edit = TransactionFormViewModel(id, SavedStateHandle(), t.ledger, settings, categories, t.time)
        runBlocking {
            val addChoices = real { add.categoryChoices.first { it.isNotEmpty() } }
            assertTrue(addChoices.none { it.id == groceries.id })
            real { edit.state.first { it.loaded && it.fields.categoryId == groceries.id } }
            val editChoices = real { edit.categoryChoices.first { list -> list.any { it.id == groceries.id } } }
            assertNotNull(editChoices.firstOrNull { it.id == groceries.id })
            val row = t.ledger.monthList(java.time.YearMonth.of(2026, 12), null).first().single()
            assertEquals("Groceries", row.categoryName)
        }
    }

    @Test fun emptyRenameIsRejectedInline() {
        val vm = CategoriesViewModel(CategoryRepository(t.db))
        compose.setContent { TestTheme { CategoriesScreen(vm, onBack = {}, onFailure = {}) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Groceries")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Rename Groceries").performClick()
        compose.onNodeWithTag("rename_field").performTextClearance()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Name can't be empty").assertIsDisplayed()
        assertEquals("Groceries", runBlocking { t.db.categories().allOnce().first { it.seedKey == "expense.groceries" }.name })
        assertFalse(vm.rename("x", "   "))
    }

    @Test fun visibleSwitchHidesTheCategory() {
        val vm = CategoriesViewModel(CategoryRepository(t.db))
        compose.setContent { TestTheme { CategoriesScreen(vm, onBack = {}, onFailure = {}) } }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Groceries")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("visible_expense.groceries").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { runBlocking { t.db.categories().allOnce().first { it.seedKey == "expense.groceries" }.hidden } }
    }
}
