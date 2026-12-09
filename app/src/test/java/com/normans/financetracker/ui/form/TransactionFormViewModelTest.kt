package com.normans.financetracker.ui.form

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.MainDispatcherRule
import com.normans.financetracker.core.money.AmountError
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.data.CategoryRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class TransactionFormViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val t = TestDb()
    private val myr = CurrencyCatalog.get("MYR")
    private val jpy = CurrencyCatalog.get("JPY")

    private fun vm(editId: String? = null, handle: SavedStateHandle = SavedStateHandle()) =
        TransactionFormViewModel(editId, handle, t.ledger, SettingsRepository(t.db), CategoryRepository(t.db), t.time)

    @After fun close() = t.close()

    /** Room runs on real threads, so wait in real time rather than the test scheduler's virtual time. */
    private suspend fun <T> real(block: suspend () -> T): T =
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(5_000) { block() } }

    @Test fun emptyFormStartsAsExpenseDatedNow() {
        val f = vm().state.value.fields
        assertEquals(TxType.EXPENSE, f.type)
        assertEquals(LocalDate.of(2026, 12, 9), f.date)
        assertEquals(LocalTime.of(11, 43), f.time)
    }

    @Test fun saveWithEmptyFieldsShowsBothErrorsAndWritesNothing() = runTest {
        val vm = vm()
        vm.save(myr)
        val s = vm.state.value
        assertEquals(AmountError.NOT_POSITIVE, s.amountError)
        assertTrue(s.titleError)
        assertEquals(0, t.db.transactions().count())
    }

    @Test fun zeroAmountIsBlocked() = runTest {
        val vm = vm()
        vm.setAmount("0.00", myr)
        vm.setTitle("Coffee")
        vm.save(myr)
        assertEquals(AmountError.NOT_POSITIVE, vm.state.value.amountError)
        assertEquals(0, t.db.transactions().count())
    }

    @Test fun moreThanTwelveDigitsIsBlocked() = runTest {
        val vm = vm()
        vm.setAmount("10000000000.00", myr)
        vm.setTitle("Typo")
        vm.save(myr)
        assertEquals(AmountError.TOO_LARGE, vm.state.value.amountError)
        assertEquals(0, t.db.transactions().count())
    }

    @Test fun whitespaceTitleIsBlocked() = runTest {
        val vm = vm()
        vm.setAmount("5", myr)
        vm.setTitle("   ")
        vm.save(myr)
        assertTrue(vm.state.value.titleError)
        assertEquals(0, t.db.transactions().count())
    }

    @Test fun amountFieldRejectsTextTheCurrencyCannotHold() {
        val vm = vm()
        vm.setAmount("12.5", jpy)
        assertEquals("", vm.state.value.fields.amountText)
        vm.setAmount("-5", myr)
        assertEquals("", vm.state.value.fields.amountText)
        vm.setAmount("12.50", myr)
        assertEquals("12.50", vm.state.value.fields.amountText)
    }

    @Test fun validSaveWritesOneManualRowAndClearsTheDraft() = runTest {
        val vm = vm()
        vm.setAmount("42.10", myr)
        vm.setTitle("  Grocery ")
        vm.setDate(LocalDate.of(2026, 12, 8))
        vm.setTime(LocalTime.of(18, 42))
        vm.setNote("Weekly shop")
        vm.save(myr)
        val event = real { vm.events.first() } as FormEvent.Saved
        val stored = t.ledger.byId(event.transaction.id)!!
        assertEquals(4_210L, stored.amountMinor)
        assertEquals("Grocery", stored.title)
        assertEquals("MYR", stored.currencyCode)
        assertEquals(TxSource.MANUAL, stored.source)
        assertEquals(LocalDate.of(2026, 12, 8), stored.localDate)
        assertEquals(480, stored.utcOffsetMinutes)
        assertEquals("Weekly shop", stored.note)
        assertEquals("", vm.state.value.fields.amountText)
    }

    @Test fun switchingTypeClearsACategoryOfTheOtherKind() = runTest {
        val vm = vm()
        val groceries = t.db.categories().allOnce().first { it.seedKey == "expense.groceries" }
        real { vm.categoryChoices.first { list -> list.any { it.id == groceries.id } } }
        vm.setCategory(groceries.id)
        vm.setType(TxType.INCOME)
        assertNull(vm.state.value.fields.categoryId)
        val choices = real { vm.categoryChoices.first { list -> list.isNotEmpty() && list.all { it.kind == TxType.INCOME } } }
        assertTrue(choices.none { it.kind == TxType.EXPENSE })
    }

    @Test fun prefillAppliesOnlyToAnUntouchedForm() {
        val vm = vm()
        vm.prefillDate(LocalDate.of(2026, 11, 1))
        assertEquals(LocalDate.of(2026, 11, 1), vm.state.value.fields.date)
        vm.setTitle("Lunch")
        vm.prefillDate(LocalDate.of(2026, 10, 1))
        assertEquals(LocalDate.of(2026, 11, 1), vm.state.value.fields.date)
    }

    @Test fun draftSurvivesThroughSavedState() {
        val handle = SavedStateHandle()
        vm(handle = handle).apply {
            setAmount("9.90", myr)
            setTitle("Bus")
        }
        val restored = vm(handle = handle).state.value.fields
        assertEquals("9.90", restored.amountText)
        assertEquals("Bus", restored.title)
    }

    @Test fun editPrefillsAndKeepsTheSource() = runTest {
        val row = t.add(TxType.EXPENSE, 4_210, LocalDate.of(2026, 12, 8), "Grocery", LocalTime.of(18, 42))
        val vm = vm(editId = row.id)
        real { vm.state.first { it.loaded && it.fields.title == "Grocery" } }
        assertEquals("42.10", vm.state.value.fields.amountText)
        vm.setAmount("50", myr)
        vm.save(myr)
        assertEquals(FormEvent.Updated(row.id), real { vm.events.first() })
        val stored = t.ledger.byId(row.id)!!
        assertEquals(5_000L, stored.amountMinor)
        assertEquals(TxSource.MANUAL, stored.source)
    }
}
