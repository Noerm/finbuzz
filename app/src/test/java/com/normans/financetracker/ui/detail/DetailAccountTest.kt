package com.normans.financetracker.ui.detail

import android.os.Looper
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
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.AppContainer
import com.normans.financetracker.account.AccountForm
import com.normans.financetracker.account.OpeningBalance
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.core.time.FixedTimeSource
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountSaveResult
import com.normans.financetracker.data.AdjustBalanceResult
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.KL
import com.normans.financetracker.ui.MainViewModel
import com.normans.financetracker.ui.StartupState
import com.normans.financetracker.ui.TestTheme
import com.normans.financetracker.ui.capture.InstalledApps
import com.normans.financetracker.ui.components.Formatting
import com.normans.financetracker.ui.components.LocalFormatting
import com.normans.financetracker.ui.navigation.AppNavHost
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class DetailAccountTest {
    @get:Rule val compose = createComposeRule()
    private val t = TestDb()
    private val accounts = AccountRepository(t.db, t.time)
    private val messages = mutableListOf<String>()

    @After fun close() = t.close()

    private suspend fun addAccount(
        name: String,
        type: AccountType = AccountType.SAVINGS,
        provider: String = "River Bank",
        last4: String? = null,
        openingMinor: Long = 100_000,
        creditLimitMinor: Long? = null,
    ): String = (
        accounts.add(
            AccountForm(
                name = name,
                type = type,
                provider = provider,
                last4 = last4,
                creditLimitMinor = creditLimitMinor,
            ),
            OpeningBalance(openingMinor),
        ) as AccountSaveResult.Saved
        ).accountId

    private fun show(
        id: String,
        fontScale: Float = 1f,
        theme: ThemeSetting = ThemeSetting.LIGHT,
    ): DetailViewModel {
        val vm = DetailViewModel(id, t.ledger, accounts)
        compose.setContent {
            val formatting = Formatting(Locale.forLanguageTag("en-MY"), CurrencyCatalog.get("MYR"), false) { KL }
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = fontScale)) {
                if (theme == ThemeSetting.LIGHT) {
                    TestTheme {
                        DetailScreen(
                            vm = vm,
                            onBack = {},
                            onEdit = {},
                            onDeleted = {},
                            onDeleteFailed = {},
                            onBackToHome = {},
                            onMessage = { messages += it },
                        )
                    }
                } else {
                    FinanceTheme(theme) {
                        CompositionLocalProvider(LocalFormatting provides formatting) {
                            DetailScreen(
                                vm = vm,
                                onBack = {},
                                onEdit = {},
                                onDeleted = {},
                                onDeleteFailed = {},
                                onBackToHome = {},
                                onMessage = { messages += it },
                            )
                        }
                    }
                }
            }
        }
        return vm
    }

    /** For waits on a callback or a view model value: waitUntil alone does not always run the main looper. */
    private fun waitForCallback(condition: () -> Boolean) {
        compose.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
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

    private fun waitForAccountValue(expected: String) {
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("detail_assign_sheet")).fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodes(hasTestTag("detail_account_value") and hasText(expected)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun unassignedTransactionShowsUnassignedAndCanAssignChangeAndClear() {
        val (harbourId, coralId, retiredId, txId) = runBlocking {
            val h = addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", last4 = "1234", openingMinor = 100_000)
            val c = addAccount(
                "Coral Card",
                AccountType.CREDIT_CARD,
                "Palm Bank",
                last4 = "5678",
                openingMinor = 20_000,
                creditLimitMinor = 500_000,
            )
            val r = addAccount("Old Wallet", AccountType.E_WALLET, "Breeze Pay", openingMinor = 10_000)
            accounts.archive(r)
            val tx = t.add(TxType.EXPENSE, 2_500, LocalDate.of(2026, 12, 10), "Fresh Bread", LocalTime.of(9, 0))
            Quad(h, c, r, tx.id)
        }

        show(txId)
        waitForTag("detail_account_value")
        compose.onNodeWithTag("detail_account_value").assertTextEquals("Unassigned")
        compose.onNodeWithTag("detail_account_action").assertTextEquals("Assign")

        // Assign to Harbour Savings
        compose.onNodeWithTag("detail_account_action").performClick()
        waitForTag("detail_assign_option_$harbourId")
        assertTrue(compose.onAllNodes(hasTestTag("detail_assign_option_$retiredId")).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("detail_assign_option_$harbourId").performClick()

        waitForAccountValue("Harbour Savings · **** 1234")
        compose.onNodeWithTag("detail_account_action").assertTextEquals("Change")
        assertTrue(messages.isEmpty())
        assertTrue(compose.onAllNodes(hasTestTag("detail_not_counted_notice")).fetchSemanticsNodes().isEmpty())
        assertEquals(97_500L, runBlocking { accounts.observeAccount(harbourId).first()!!.balance.balanceMinor })

        // Change to Coral Card
        compose.onNodeWithTag("detail_account_action").performClick()
        waitForTag("detail_assign_option_$coralId")
        compose.onNodeWithTag("detail_assign_option_$coralId").performClick()

        waitForAccountValue("Coral Card · **** 5678")
        assertEquals(100_000L, runBlocking { accounts.observeAccount(harbourId).first()!!.balance.balanceMinor })
        assertEquals(22_500L, runBlocking { accounts.observeAccount(coralId).first()!!.balance.outstandingMinor })

        // Clear back to Unassigned
        compose.onNodeWithTag("detail_account_action").performClick()
        waitForTag("detail_assign_option_unassigned")
        compose.onNodeWithTag("detail_assign_option_unassigned").performClick()

        waitForAccountValue("Unassigned")
        compose.onNodeWithTag("detail_account_action").assertTextEquals("Assign")
        assertNull(runBlocking { t.ledger.byId(txId)!!.accountId })
        assertEquals(20_000L, runBlocking { accounts.observeAccount(coralId).first()!!.balance.outstandingMinor })
    }

    @Test fun assigningBeforeAnchorTransactionWarnsBalanceDidNotChangeAndShowsNotice() {
        val (harbourId, txId) = runBlocking {
            val h = addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", openingMinor = 100_000)
            val tx = t.add(TxType.EXPENSE, 1_500, LocalDate.of(2026, 12, 5), "Old Coffee", LocalTime.of(9, 0))
            h to tx.id
        }

        show(txId)
        waitForTag("detail_account_action")
        compose.onNodeWithTag("detail_account_action").performClick()
        waitForTag("detail_assign_option_$harbourId")
        compose.onNodeWithTag("detail_assign_option_$harbourId").performClick()

        compose.waitForIdle()
        waitForCallback { messages.isNotEmpty() }
        assertEquals("Account updated. Balance did not change.", messages.single())

        waitForTag("detail_not_counted_notice")
        compose.onNodeWithText("Dated before balance date — does not affect balance").assertIsDisplayed()
        assertEquals(100_000L, runBlocking { accounts.observeAccount(harbourId).first()!!.balance.balanceMinor })
    }

    @Test fun archivedCurrentAccountIsShownOnDetailAndCanBeCleared() {
        val (archivedId, txId) = runBlocking {
            val arch = addAccount("Old Wallet", AccountType.E_WALLET, "Breeze Pay", last4 = "4321", openingMinor = 30_000)
            val tx = t.ledger.addManual(
                t.draft(TxType.EXPENSE, 1_000, LocalDate.of(2026, 12, 9), "Corner Snack", LocalTime.of(11, 43))
                    .copy(accountId = arch),
                "MYR",
            ).second!!
            accounts.archive(arch)
            arch to tx.id
        }

        show(txId)
        waitForText("Old Wallet · **** 4321 (Archived)")
        compose.onNodeWithTag("detail_account_action").assertTextEquals("Change")

        compose.onNodeWithTag("detail_account_action").performClick()
        waitForTag("detail_assign_option_$archivedId")
        compose.onNodeWithTag("detail_assign_option_unassigned").performClick()

        waitForAccountValue("Unassigned")
        assertNull(runBlocking { t.ledger.byId(txId)!!.accountId })
    }

    @Test fun historyOnlyRowShowsNoticeAndAdjustmentHasNoAssignControl() {
        val (historyTxId, adjId) = runBlocking {
            val h = addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", last4 = "1234", openingMinor = 100_000)
            val tx = t.ledger.addManual(
                t.draft(TxType.EXPENSE, 2_500, LocalDate.of(2026, 12, 9), "Fresh Bread", LocalTime.of(11, 43))
                    .copy(accountId = h),
                "MYR",
            ).second!!
            val adjusted = accounts.adjustBalance(h, OpeningBalance(120_000)) as AdjustBalanceResult.Adjusted
            tx.id to adjusted.adjustmentId!!
        }

        show(historyTxId)
        waitForTag("detail_not_counted_notice")
        compose.onNodeWithText("History only — does not affect balance").assertIsDisplayed()
        assertEquals(true, runBlocking { t.ledger.byId(historyTxId)!!.historyOnly })
        assertEquals(true, runBlocking { t.ledger.byId(adjId)!!.isAdjustment })
    }

    @Test fun adjustmentRowShowsReadOnlyAccountWithoutAssignOrNotCountedNotice() {
        val adjId = runBlocking {
            val h = addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", last4 = "1234", openingMinor = 100_000)
            val adjusted = accounts.adjustBalance(h, OpeningBalance(125_000)) as AdjustBalanceResult.Adjusted
            adjusted.adjustmentId!!
        }

        show(adjId)
        waitForText("Harbour Savings · **** 1234")
        assertTrue(compose.onAllNodes(hasTestTag("detail_account_action")).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasTestTag("detail_not_counted_notice")).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasContentDescription("Edit")).fetchSemanticsNodes().isEmpty())
    }

    @Test fun assignErrorsReportArchivedAndMissingAccount() {
        val (archivedId, txId) = runBlocking {
            val arch = addAccount("Old Wallet", AccountType.E_WALLET, "Breeze Pay", openingMinor = 30_000)
            accounts.archive(arch)
            val tx = t.add(TxType.EXPENSE, 1_000, LocalDate.of(2026, 12, 10), "Corner Snack")
            arch to tx.id
        }

        val vm = show(txId)
        waitForText("Corner Snack")

        vm.assignAccount(archivedId)
        compose.waitForIdle()
        waitForCallback { messages.size == 1 }
        assertEquals("This account is archived.", messages[0])

        vm.assignAccount("missing-account")
        compose.waitForIdle()
        waitForCallback { messages.size == 2 }
        assertEquals("This account no longer exists.", messages[1])
    }

    @Test fun detailAccountRowStacksAtLargeFontSizeAndRendersInDarkTheme() {
        val txId = runBlocking {
            val h = addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", last4 = "1234", openingMinor = 100_000)
            t.ledger.addManual(
                t.draft(TxType.EXPENSE, 2_500, LocalDate.of(2026, 12, 10), "Fresh Bread", LocalTime.of(9, 0))
                    .copy(accountId = h),
                "MYR",
            ).second!!.id
        }

        show(txId, fontScale = 2f, theme = ThemeSetting.DARK)
        waitForText("Harbour Savings · **** 1234")

        val labelBounds = compose.onNodeWithText("Account", useUnmergedTree = true).getBoundsInRoot()
        val valueBounds = compose.onNodeWithTag("detail_account_value", useUnmergedTree = true).getBoundsInRoot()
        val actionBounds = compose.onNodeWithTag("detail_account_action", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("value should sit below label: label=$labelBounds value=$valueBounds", valueBounds.top >= labelBounds.bottom)
        assertTrue("action should sit below value: value=$valueBounds action=$actionBounds", actionBounds.top >= valueBounds.bottom)
    }

    @Test fun deletingTransactionOpenedFromAccountDetailReturnsToAccountDetail() {
        val container = AppContainer(
            context = ApplicationProvider.getApplicationContext(),
            time = FixedTimeSource.at(LocalDateTime.of(2026, 12, 9, 11, 43)),
            databaseName = null,
        ).apply { installedApps = InstalledApps { emptyList() } }
        val main = MainViewModel(container)
        try {
            val txId = runBlocking {
                val accId = (
                    container.accounts.add(
                        AccountForm("Harbour Savings", AccountType.SAVINGS, "River Bank"),
                        OpeningBalance(100_000),
                    ) as AccountSaveResult.Saved
                    ).accountId
                container.ledger.addManual(
                    t.draft(TxType.EXPENSE, 2_500, LocalDate.of(2026, 12, 9), "Fresh Bread", LocalTime.of(11, 43))
                        .copy(accountId = accId),
                    "MYR",
                ).second!!.id
            }

            compose.setContent { TestTheme { AppNavHost(container, main) } }
            compose.waitForIdle()
            waitForCallback { main.startup.value == StartupState.READY }

            compose.onNodeWithText("Accounts").performClick()
            waitForText("Harbour Savings")
            compose.onNodeWithText("Harbour Savings").performClick()

            compose.waitForIdle()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasContentDescription("Fresh Bread", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(hasContentDescription("Fresh Bread", substring = true)).performClick()

            waitForText("Typed by hand")
            compose.onNodeWithContentDescription("Delete").performClick()
            compose.onNode(hasText("Delete") and hasClickAction()).performClick()

            waitForText("No transactions on this account yet.")
            compose.onNodeWithTag("account_detail_summary").assertIsDisplayed()
            assertTrue(compose.onAllNodes(hasTestTag("home_list")).fetchSemanticsNodes().isEmpty())
            assertNull(runBlocking { container.ledger.byId(txId) })
        } finally {
            container.db.close()
        }
    }

    @Test fun deletingAdjustmentOpenedFromAccountDetailReturnsToAccountDetail() {
        val container = AppContainer(
            context = ApplicationProvider.getApplicationContext(),
            time = FixedTimeSource.at(LocalDateTime.of(2026, 12, 9, 11, 43)),
            databaseName = null,
        ).apply { installedApps = InstalledApps { emptyList() } }
        val main = MainViewModel(container)
        try {
            val adjId = runBlocking {
                val accId = (
                    container.accounts.add(
                        AccountForm("Harbour Savings", AccountType.SAVINGS, "River Bank"),
                        OpeningBalance(100_000),
                    ) as AccountSaveResult.Saved
                    ).accountId
                (container.accounts.adjustBalance(accId, OpeningBalance(125_000)) as AdjustBalanceResult.Adjusted).adjustmentId!!
            }

            compose.setContent { TestTheme { AppNavHost(container, main) } }
            compose.waitForIdle()
            waitForCallback { main.startup.value == StartupState.READY }

            compose.onNodeWithText("Accounts").performClick()
            waitForText("Harbour Savings")
            compose.onNodeWithText("Harbour Savings").performClick()

            compose.waitForIdle()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasContentDescription("Balance Adjustment", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(hasContentDescription("Balance Adjustment", substring = true)).performClick()

            waitForText("Created by Adjust Balance")
            compose.onNodeWithContentDescription("Delete").performClick()
            compose.onNode(hasText("Delete") and hasClickAction()).performClick()

            waitForText("No transactions on this account yet.")
            compose.onNodeWithTag("account_detail_summary").assertIsDisplayed()
            assertTrue(compose.onAllNodes(hasTestTag("home_list")).fetchSemanticsNodes().isEmpty())
            assertNull(runBlocking { container.ledger.byId(adjId) })
        } finally {
            container.db.close()
        }
    }

    @Test fun deletingTransactionOpenedFromHomeReturnsToHome() {
        val container = AppContainer(
            context = ApplicationProvider.getApplicationContext(),
            time = FixedTimeSource.at(LocalDateTime.of(2026, 12, 9, 11, 43)),
            databaseName = null,
        ).apply { installedApps = InstalledApps { emptyList() } }
        val main = MainViewModel(container)
        try {
            val txId = runBlocking {
                container.ledger.addManual(
                    t.draft(TxType.EXPENSE, 2_500, LocalDate.of(2026, 12, 9), "Fresh Bread", LocalTime.of(11, 43)),
                    "MYR",
                ).second!!.id
            }

            compose.setContent { TestTheme { AppNavHost(container, main) } }
            compose.waitForIdle()
            waitForCallback { main.startup.value == StartupState.READY }

            compose.waitForIdle()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasContentDescription("Fresh Bread", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(hasContentDescription("Fresh Bread", substring = true)).performClick()

            waitForText("Typed by hand")
            compose.onNodeWithContentDescription("Delete").performClick()
            compose.onNode(hasText("Delete") and hasClickAction()).performClick()

            waitForText("No transactions this month")
            compose.onNodeWithTag("home_list").assertIsDisplayed()
            assertTrue(compose.onAllNodes(hasTestTag("account_detail_summary")).fetchSemanticsNodes().isEmpty())
            assertNull(runBlocking { container.ledger.byId(txId) })
        } finally {
            container.db.close()
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
