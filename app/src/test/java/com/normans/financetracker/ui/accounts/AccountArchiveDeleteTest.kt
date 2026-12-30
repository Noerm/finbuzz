package com.normans.financetracker.ui.accounts

import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.normans.financetracker.AppContainer
import com.normans.financetracker.account.AccountAlias
import com.normans.financetracker.account.AccountForm
import com.normans.financetracker.account.OpeningBalance
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.core.time.FixedTimeSource
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountSaveResult
import com.normans.financetracker.data.AdjustBalanceResult
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.MatcherKind
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.KL
import com.normans.financetracker.ui.MainViewModel
import com.normans.financetracker.ui.NBSP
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import java.time.YearMonth
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AccountArchiveDeleteTest {
    @get:Rule val compose = createComposeRule()
    private val t = TestDb()
    private val accounts = AccountRepository(t.db, t.time)
    private val emptyApps = InstalledApps { emptyList() }
    private val messages = mutableListOf<String>()
    private var returnedToAccounts = false

    @After fun close() = t.close()

    private suspend fun addAccount(
        name: String,
        type: AccountType = AccountType.SAVINGS,
        provider: String = "River Bank",
        last4: String? = null,
        openingMinor: Long = 100_000,
        creditLimitMinor: Long? = null,
        aliases: List<AccountAlias> = emptyList(),
    ): String = (
        accounts.add(
            AccountForm(
                name = name,
                type = type,
                provider = provider,
                last4 = last4,
                creditLimitMinor = creditLimitMinor,
                aliases = aliases,
            ),
            OpeningBalance(openingMinor),
        ) as AccountSaveResult.Saved
        ).accountId

    private fun showDetail(
        id: String,
        fontScale: Float = 1f,
        theme: ThemeSetting = ThemeSetting.LIGHT,
    ): AccountDetailViewModel {
        val vm = AccountDetailViewModel(id, accounts, emptyApps)
        compose.setContent {
            val formatting = Formatting(Locale.forLanguageTag("en-MY"), CurrencyCatalog.get("MYR"), false) { KL }
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = fontScale)) {
                if (theme == ThemeSetting.LIGHT) {
                    TestTheme {
                        AccountDetailScreen(
                            vm = vm,
                            onBack = {},
                            onEdit = {},
                            onOpenTransaction = {},
                            onBackToAccounts = { returnedToAccounts = true },
                            onMessage = { messages += it },
                        )
                    }
                } else {
                    FinanceTheme(theme) {
                        CompositionLocalProvider(LocalFormatting provides formatting) {
                            AccountDetailScreen(
                                vm = vm,
                                onBack = {},
                                onEdit = {},
                                onOpenTransaction = {},
                                onBackToAccounts = { returnedToAccounts = true },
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
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForText(text: String) {
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun deleteEmptyAccountWithNonZeroAssetBalanceWarnsAndDeletes() {
        val id = runBlocking {
            addAccount(
                name = "Harbour Savings",
                type = AccountType.SAVINGS,
                provider = "River Bank",
                openingMinor = 100_000,
                aliases = listOf(AccountAlias(MatcherKind.KEYWORD, "HRB")),
            )
        }

        showDetail(id)
        waitForText("Harbour Savings")

        compose.onNodeWithTag("account_detail_menu").performClick()
        waitForTag("account_menu_delete")
        compose.onNodeWithTag("account_menu_delete").performClick()

        waitForTag("account_delete_empty_dialog")
        compose.onNodeWithText("Delete Harbour Savings?").assertIsDisplayed()
        compose.onNodeWithTag("removal_balance_notice").assertTextContains(
            "Its balance of RM${NBSP}1,000.00 will be removed from your net worth totals.",
        )

        compose.onNodeWithTag("removal_confirm_delete").performClick()
        waitForCallback { returnedToAccounts && messages.isNotEmpty() }

        assertEquals("Account deleted", messages.single())
        assertNull(runBlocking { accounts.observeAccount(id).first() })
        assertTrue(runBlocking { accounts.aliases(id).isEmpty() })
    }

    @Test fun deleteEmptyAccountWithZeroBalanceOmitsBalanceNotice() {
        val id = runBlocking {
            addAccount(
                name = "Pebble Cash",
                type = AccountType.CASH,
                provider = "Cash",
                openingMinor = 0L,
            )
        }

        showDetail(id)
        waitForText("Pebble Cash")

        compose.onNodeWithTag("account_detail_menu").performClick()
        waitForTag("account_menu_delete")
        compose.onNodeWithTag("account_menu_delete").performClick()

        waitForTag("account_delete_empty_dialog")
        compose.onNodeWithText("Delete Pebble Cash?").assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasTestTag("removal_balance_notice")).fetchSemanticsNodes().isEmpty())
    }

    @Test fun deleteEmptyAccountWithNonZeroDebtShowsOutstandingWarning() {
        val id = runBlocking {
            addAccount(
                name = "Coral Card",
                type = AccountType.CREDIT_CARD,
                provider = "Palm Bank",
                openingMinor = 120_000,
                creditLimitMinor = 500_000,
            )
        }

        showDetail(id)
        waitForText("Coral Card")

        compose.onNodeWithTag("account_detail_menu").performClick()
        waitForTag("account_menu_delete")
        compose.onNodeWithTag("account_menu_delete").performClick()

        waitForTag("account_delete_empty_dialog")
        compose.onNodeWithTag("removal_balance_notice").assertTextContains(
            "Its outstanding amount of RM${NBSP}1,200.00 will be removed from your net worth totals.",
        )
    }

    @Test fun deleteEmptyTransitionsToRetireChoicesWhenAccountGainsTransaction() {
        val id = runBlocking {
            addAccount(
                name = "Harbour Savings",
                type = AccountType.SAVINGS,
                provider = "River Bank",
                openingMinor = 100_000,
            )
        }

        showDetail(id)
        waitForText("Harbour Savings")

        compose.onNodeWithTag("account_detail_menu").performClick()
        waitForTag("account_menu_delete")
        compose.onNodeWithTag("account_menu_delete").performClick()
        waitForTag("account_delete_empty_dialog")

        // A transaction arrives after previewRemoval ran.
        runBlocking {
            t.ledger.addManual(
                t.draft(TxType.EXPENSE, 2_500, LocalDate.of(2026, 12, 9), "Fresh Bread", LocalTime.of(11, 43))
                    .copy(accountId = id),
                "MYR",
            )
        }

        compose.onNodeWithTag("removal_confirm_delete").performClick()
        waitForTag("account_retire_dialog")

        compose.onNodeWithText("Retire Harbour Savings?").assertIsDisplayed()
        compose.onNodeWithTag("removal_balance_notice").assertTextContains(
            "Current balance: RM${NBSP}975.00. Archiving or deleting removes it from your net worth totals.",
        )
        compose.onNodeWithTag("removal_choose_archive").assertIsDisplayed()
        compose.onNodeWithTag("removal_choose_delete_unassign").assertIsDisplayed()
        assertNotNull(runBlocking { accounts.observeAccount(id).first() })
    }

    @Test fun retireDialogAndDeleteUnassignShowsExactCountsNoBillsTextAndKeepsTotals() {
        val (accId, tx1Id, tx2Id, adjId) = runBlocking {
            val id = addAccount(
                name = "Harbour Savings",
                type = AccountType.SAVINGS,
                provider = "River Bank",
                openingMinor = 100_000,
                aliases = listOf(AccountAlias(MatcherKind.KEYWORD, "HRB")),
            )
            val tx1 = t.ledger.addManual(
                t.draft(TxType.EXPENSE, 2_500, LocalDate.of(2026, 12, 9), "Fresh Bread", LocalTime.of(11, 43))
                    .copy(accountId = id),
                "MYR",
            ).second!!
            val tx2 = t.ledger.addManual(
                t.draft(TxType.EXPENSE, 1_500, LocalDate.of(2026, 12, 9), "Bus Fare", LocalTime.of(11, 43))
                    .copy(accountId = id),
                "MYR",
            ).second!!
            val adj = (accounts.adjustBalance(id, OpeningBalance(120_000)) as AdjustBalanceResult.Adjusted).adjustmentId!!
            Quad(id, tx1.id, tx2.id, adj)
        }

        showDetail(accId)
        waitForText("Harbour Savings")

        compose.onNodeWithTag("account_detail_menu").performClick()
        waitForTag("account_menu_delete")
        compose.onNodeWithTag("account_menu_delete").performClick()

        waitForTag("account_retire_dialog")
        compose.onNodeWithText("Retire Harbour Savings?").assertIsDisplayed()
        compose.onNodeWithTag("removal_balance_notice").assertTextContains(
            "Current balance: RM${NBSP}1,200.00. Archiving or deleting removes it from your net worth totals.",
        )
        compose.onNodeWithText("Archive (recommended) keeps your 3 transactions", substring = true).assertIsDisplayed()

        // Choose "Delete and unassign transactions" -> second confirmation
        compose.onNodeWithTag("removal_choose_delete_unassign").performClick()
        waitForTag("account_delete_unassign_dialog")

        compose.onNodeWithTag("removal_balance_notice").assertTextContains(
            "Current balance: RM${NBSP}1,200.00. Deleting removes it from your net worth totals.",
        )
        compose.onNodeWithTag("removal_unassign_breakdown").assertTextContains(
            "2 transactions will become Unassigned. 1 Balance Adjustment entry and this account's aliases will be deleted. This can't be undone.",
        )
        // Recurring bills do not exist until slice 10, so the dialog must not mention them.
        assertTrue(compose.onAllNodes(hasText("bill", substring = true, ignoreCase = true)).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("paused", substring = true, ignoreCase = true)).fetchSemanticsNodes().isEmpty())

        compose.onNodeWithTag("removal_confirm_delete_unassign").performClick()
        waitForCallback { returnedToAccounts && messages.isNotEmpty() }

        assertEquals("Account deleted. 2 transactions are now Unassigned.", messages.single())
        runBlocking {
            assertNull(accounts.observeAccount(accId).first())
            val firstTx = t.ledger.byId(tx1Id)!!
            val secondTx = t.ledger.byId(tx2Id)!!
            assertNull(firstTx.accountId)
            assertFalse(firstTx.historyOnly)
            assertNull(secondTx.accountId)
            assertFalse(secondTx.historyOnly)
            assertNull(t.ledger.byId(adjId))
            val totals = t.ledger.monthTotals(YearMonth.of(2026, 12)).first()
            assertEquals(0L, totals.incomeMinor)
            assertEquals(4_000L, totals.expenseMinor)
        }
    }

    @Test fun archiveFromOverflowMenuShowsDebtWarningAndKeepsTransactions() {
        val (accId, txId) = runBlocking {
            val id = addAccount(
                name = "Cedar Loan",
                type = AccountType.LOAN,
                provider = "Oak Finance",
                openingMinor = 500_000,
            )
            val tx = t.ledger.addManual(
                t.draft(TxType.EXPENSE, 50_000, LocalDate.of(2026, 12, 9), "Loan Fee", LocalTime.of(11, 43))
                    .copy(accountId = id),
                "MYR",
            ).second!!
            id to tx.id
        }

        showDetail(accId)
        waitForText("Cedar Loan")

        compose.onNodeWithTag("account_detail_menu").performClick()
        waitForTag("account_menu_archive")
        compose.onNodeWithTag("account_menu_archive").performClick()

        waitForTag("account_archive_dialog")
        compose.onNodeWithText("Archive Cedar Loan?").assertIsDisplayed()
        compose.onNodeWithTag("removal_balance_notice").assertTextContains(
            "Current outstanding: RM${NBSP}5,500.00. Archiving removes it from your net worth totals.",
        )

        compose.onNodeWithTag("removal_confirm_archive").performClick()
        waitForCallback { returnedToAccounts && messages.isNotEmpty() }

        assertEquals("Account archived", messages.single())
        runBlocking {
            assertTrue(accounts.observeAccount(accId).first()!!.account.archived)
            assertEquals(accId, t.ledger.byId(txId)!!.accountId)
            assertTrue(accounts.pickerAccounts().first().none { it.id == accId })
        }
    }

    @Test fun archivedDetailShowsBannerHidesAdjustBalanceAndRestoresViaBanner() {
        val id = runBlocking {
            val accId = addAccount(
                name = "Old Wallet",
                type = AccountType.E_WALLET,
                provider = "Breeze Pay",
                openingMinor = 20_000,
            )
            t.ledger.addManual(
                t.draft(TxType.EXPENSE, 1_500, LocalDate.of(2026, 12, 9), "Corner Tea", LocalTime.of(11, 43))
                    .copy(accountId = accId),
                "MYR",
            )
            accounts.archive(accId)
            accId
        }

        showDetail(id)
        waitForTag("account_archived_banner")

        compose.onNodeWithText(
            "This account is archived. It is excluded from net worth, pickers, and matching.",
        ).assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasTestTag("account_detail_adjust")).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription("Corner Tea", substring = true).assertIsDisplayed()

        compose.onNodeWithTag("account_detail_restore").performClick()
        waitForCallback { messages.contains("Account restored") }
        waitForTag("account_detail_adjust")

        assertTrue(compose.onAllNodes(hasTestTag("account_archived_banner")).fetchSemanticsNodes().isEmpty())
        assertFalse(runBlocking { accounts.observeAccount(id).first()!!.account.archived })
    }

    @Test fun archivedAccountMenuShowsRestoreAndDeleteGoesDirectlyToDeleteAndUnassign() {
        val id = runBlocking {
            val accId = addAccount(
                name = "Old Wallet",
                type = AccountType.E_WALLET,
                provider = "Breeze Pay",
                openingMinor = 20_000,
            )
            accounts.adjustBalance(accId, OpeningBalance(30_000))
            accounts.archive(accId)
            accId
        }

        showDetail(id)
        waitForTag("account_archived_banner")

        compose.onNodeWithTag("account_detail_menu").performClick()
        waitForTag("account_menu_restore")
        compose.onNodeWithTag("account_menu_restore").assertIsDisplayed()
        compose.onNodeWithTag("account_menu_delete").assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasTestTag("account_menu_archive")).fetchSemanticsNodes().isEmpty())

        compose.onNodeWithTag("account_menu_delete").performClick()
        waitForTag("account_delete_unassign_dialog")
        compose.onNodeWithTag("removal_unassign_breakdown").assertTextContains(
            "1 Balance Adjustment entry and this account's aliases will be deleted. This can't be undone.",
        )

        compose.onNodeWithTag("removal_confirm_delete_unassign").performClick()
        waitForCallback { returnedToAccounts && messages.isNotEmpty() }

        assertEquals("Account deleted", messages.single())
        assertNull(runBlocking { accounts.observeAccount(id).first() })
    }

    @Test fun accountsTabCollapsibleArchivedSectionAllArchivedStateAndQuickRestore() {
        val (activeId, archivedId) = runBlocking {
            val a = addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", last4 = "1234", openingMinor = 100_000)
            val b = addAccount("Old Wallet", AccountType.E_WALLET, "Breeze Pay", openingMinor = 25_000)
            accounts.archive(b)
            a to b
        }

        val vm = AccountsViewModel(accounts)
        val events = mutableListOf<AccountsEvent>()
        var openedId: String? = null
        compose.setContent {
            val state by vm.state.collectAsStateWithLifecycle()
            LaunchedEffect(vm) {
                vm.events.collect { events += it }
            }
            TestTheme {
                AccountsScreen(
                    state = state,
                    onAddAccount = {},
                    onOpenAccount = { openedId = it },
                    onRetry = vm::retry,
                    onRestoreAccount = vm::restore,
                )
            }
        }

        waitForText("Harbour Savings")
        compose.onNodeWithTag("accounts_list").performScrollToNode(hasTestTag("accounts_archived_toggle"))
        compose.onNodeWithText("Archived (1)").assertIsDisplayed()
        // Collapsed by default
        assertTrue(compose.onAllNodes(hasTestTag("account_card_$archivedId")).fetchSemanticsNodes().isEmpty())

        // Expand archived section -> shows muted card with Archived badge & Restore button, card still opens detail
        compose.onNodeWithTag("accounts_archived_toggle").performClick()
        waitForTag("account_card_$archivedId")
        compose.onNodeWithText("Old Wallet").assertIsDisplayed()
        compose.onNodeWithText("Archived").assertIsDisplayed()
        compose.onNodeWithTag("account_restore_$archivedId").assertIsDisplayed()

        compose.onNodeWithTag("account_card_$archivedId").performClick()
        assertEquals(archivedId, openedId)

        // Archive the remaining active account -> all-accounts-archived empty state appears
        runBlocking { accounts.archive(activeId) }
        waitForTag("accounts_all_archived")
        compose.onNodeWithText("All your accounts are archived.").assertIsDisplayed()
        compose.onNodeWithText("Archived (2)").assertIsDisplayed()

        // Restore Old Wallet directly from the Archived card
        compose.onNodeWithTag("accounts_list").performScrollToNode(hasTestTag("account_restore_$archivedId"))
        compose.onNodeWithTag("account_restore_$archivedId").performClick()
        waitForCallback { events.contains(AccountsEvent.Restored) }
        waitForText("ASSETS")

        assertTrue(compose.onAllNodes(hasTestTag("accounts_all_archived")).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Archived (1)").assertIsDisplayed()
        assertFalse(runBlocking { accounts.observeAccount(archivedId).first()!!.account.archived })
    }

    @Test fun endToEndArchiveAndRestoreThroughAppNavHost() {
        val container = AppContainer(
            context = ApplicationProvider.getApplicationContext(),
            time = FixedTimeSource.at(LocalDateTime.of(2026, 12, 9, 11, 43)),
            databaseName = null,
        ).apply { installedApps = InstalledApps { emptyList() } }
        val main = MainViewModel(container)
        try {
            val accId = runBlocking {
                (
                    container.accounts.add(
                        AccountForm("Harbour Savings", AccountType.SAVINGS, "River Bank"),
                        OpeningBalance(100_000),
                    ) as AccountSaveResult.Saved
                    ).accountId
            }

            compose.setContent { TestTheme { AppNavHost(container, main) } }
            compose.waitForIdle()
            waitForCallback { main.startup.value == StartupState.READY }

            compose.onNodeWithText("Accounts").performClick()
            waitForText("Harbour Savings")
            compose.onNodeWithTag("account_card_$accId").performClick()

            waitForTag("account_detail_menu")
            compose.onNodeWithTag("account_detail_menu").performClick()
            waitForTag("account_menu_archive")
            compose.onNodeWithTag("account_menu_archive").performClick()
            waitForTag("account_archive_dialog")
            compose.onNodeWithTag("removal_confirm_archive").performClick()

            // Back on Accounts tab with all-archived state + collapsible Archived (1)
            waitForTag("accounts_all_archived")
            compose.onNodeWithText("All your accounts are archived.").assertIsDisplayed()
            compose.onNodeWithTag("accounts_archived_toggle").performClick()
            waitForTag("account_card_$accId")
            compose.onNodeWithTag("account_card_$accId").performClick()

            // Archived detail hides Adjust Balance and restores live
            waitForTag("account_archived_banner")
            assertTrue(compose.onAllNodes(hasTestTag("account_detail_adjust")).fetchSemanticsNodes().isEmpty())
            compose.onNodeWithTag("account_detail_restore").performClick()
            waitForTag("account_detail_adjust")
            assertTrue(compose.onAllNodes(hasTestTag("account_archived_banner")).fetchSemanticsNodes().isEmpty())
        } finally {
            container.db.close()
        }
    }

    @Test fun retireDialogRendersInDarkThemeAtLargeFontSize() {
        val id = runBlocking {
            val accId = addAccount(
                name = "Harbour Savings",
                type = AccountType.SAVINGS,
                provider = "River Bank",
                openingMinor = 100_000,
            )
            t.ledger.addManual(
                t.draft(TxType.EXPENSE, 2_500, LocalDate.of(2026, 12, 9), "Fresh Bread", LocalTime.of(11, 43))
                    .copy(accountId = accId),
                "MYR",
            )
            accId
        }

        showDetail(id, fontScale = 2f, theme = ThemeSetting.DARK)
        waitForText("Harbour Savings")

        compose.onNodeWithTag("account_detail_menu").performClick()
        waitForTag("account_menu_delete")
        compose.onNodeWithTag("account_menu_delete").performClick()

        waitForTag("account_retire_dialog")
        compose.onNodeWithTag("removal_choose_archive").assertIsDisplayed()
        compose.onNodeWithTag("removal_choose_delete_unassign").assertIsDisplayed()
        compose.onNodeWithTag("removal_cancel").assertIsDisplayed()
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
