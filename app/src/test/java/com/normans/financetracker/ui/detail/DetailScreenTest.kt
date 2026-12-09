package com.normans.financetracker.ui.detail

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.data.db.ImportBatchEntity
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.TestTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

@RunWith(AndroidJUnit4::class)
class DetailScreenTest {
    @get:Rule val compose = createComposeRule()
    private val t = TestDb()
    private var deletedMonth: YearMonth? = null

    @After fun close() = t.close()

    private fun show(id: String) {
        val vm = DetailViewModel(id, t.ledger)
        compose.setContent {
            TestTheme {
                DetailScreen(
                    vm = vm, onBack = {}, onEdit = {}, onDeleted = { deletedMonth = it }, onDeleteFailed = {}, onBackToHome = {},
                )
            }
        }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun typedRowSaysTypedByHandAndHidesAnEmptyNote() {
        val row = runBlocking { t.add(TxType.EXPENSE, 4_210, LocalDate.of(2026, 12, 8), "Grocery", LocalTime.of(18, 42)) }
        show(row.id)
        waitForText("Typed by hand")
        compose.onNodeWithText("Grocery").assertIsDisplayed()
        compose.onNodeWithText("Tue 8 Dec 2026, 18:42").assertIsDisplayed()
        compose.onNodeWithText("No category").assertIsDisplayed()
        compose.onNodeWithText("Set").assertIsDisplayed()
        assertEquals(0, compose.onAllNodes(hasText("Note")).fetchSemanticsNodes().size)
    }

    @Test fun importedRowNamesTheFileAndImportDate() {
        val id = runBlocking {
            val batchAt = LocalDateTime.of(2026, 12, 2, 10, 0).atZone(t.time.zone()).toInstant()
            t.db.importBatches().insert(ImportBatchEntity("b1", "maybank_nov.csv", batchAt, 1, 0))
            val base = t.add(TxType.EXPENSE, 1_250, LocalDate.of(2026, 11, 3), "GRAB*FOOD", LocalTime.MIDNIGHT)
            t.db.transactions().update(base.copy(source = TxSource.IMPORT, importBatchId = "b1"))
            base.id
        }
        show(id)
        waitForText("Imported from statement · maybank_nov.csv · imported 2 Dec 2026")
        compose.onNodeWithText("Tue 3 Nov 2026").assertIsDisplayed()
    }

    @Test fun capturedRowNamesTheAppAndPostTime() {
        val id = runBlocking {
            val base = t.add(TxType.EXPENSE, 1_250, LocalDate.of(2026, 12, 8), "Kedai A", LocalTime.of(18, 42))
            t.db.transactions().update(base.copy(source = TxSource.NOTIFICATION, sourceApp = "GrabPay"))
            base.id
        }
        show(id)
        waitForText("Captured from GrabPay notification · posted 8 Dec, 18:42")
    }

    @Test fun deleteAsksFirstThenRemovesTheRow() {
        val row = runBlocking { t.add(TxType.EXPENSE, 4_210, LocalDate.of(2026, 12, 8), "Grocery") }
        show(row.id)
        waitForText("Grocery")
        compose.onNodeWithContentDescription("Delete").performClick()
        compose.onNodeWithText("Delete this transaction?").assertIsDisplayed()
        compose.onNodeWithText("Your balance and December totals will update.").assertIsDisplayed()
        compose.onNode(hasText("Delete") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { deletedMonth != null }
        assertEquals(YearMonth.of(2026, 12), deletedMonth)
        assertNull(runBlocking { t.ledger.byId(row.id) })
        assertEquals(0L, runBlocking { t.ledger.balance().first() })
    }

    @Test fun missingRowShowsNotFound() {
        show("missing")
        waitForText("This transaction no longer exists.")
        compose.onNodeWithText("Back to Home").assertIsDisplayed()
    }
}
