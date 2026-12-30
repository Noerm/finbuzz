package com.normans.financetracker.ui.form

import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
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
import com.normans.financetracker.core.money.CurrencyCatalog
import com.normans.financetracker.data.AccountRepository
import com.normans.financetracker.data.AccountSaveResult
import com.normans.financetracker.data.CategoryRepository
import com.normans.financetracker.data.ReviewRepository
import com.normans.financetracker.data.SettingsRepository
import com.normans.financetracker.data.TestDb
import com.normans.financetracker.data.db.ReviewItemEntity
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.ReviewReason
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.ui.KL
import com.normans.financetracker.ui.TestTheme
import com.normans.financetracker.ui.components.Formatting
import com.normans.financetracker.ui.components.LocalFormatting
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
class TransactionFormAccountTest {
    @get:Rule val compose = createComposeRule()
    private val t = TestDb()
    private val accounts = AccountRepository(t.db, t.time)
    private val settings = SettingsRepository(t.db)
    private val categories = CategoryRepository(t.db)
    private val reviews = ReviewRepository(t.db, t.time)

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

    /**
     * For waits on a callback rather than the screen. The save resumes on the main looper after a
     * database thread finishes, and waitUntil alone does not always run it.
     */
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

    @Test fun addFormListsActiveAccountsOnlyAndSavesSelectedAccount() {
        val (harbourId, coralId, retiredId) = runBlocking {
            val h = addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", last4 = "1234", openingMinor = 100_000)
            val c = addAccount(
                "Coral Card",
                AccountType.CREDIT_CARD,
                "Palm Bank",
                last4 = "5678",
                openingMinor = 20_000,
                creditLimitMinor = 500_000,
            )
            val r = addAccount("Retired Wallet", AccountType.E_WALLET, "Breeze Pay", openingMinor = 5_000)
            accounts.archive(r)
            Triple(h, c, r)
        }

        val vm = TransactionFormViewModel(null, SavedStateHandle(), t.ledger, settings, categories, t.time, accounts = accounts)
        var saved: TransactionEntity? = null
        var savedUnchanged = false
        compose.setContent {
            TestTheme {
                AddScreen(
                    vm = vm,
                    prefillDate = null,
                    onPrefillConsumed = {},
                    onSaved = { saved = it },
                    onSavedBalanceUnchanged = { savedUnchanged = true },
                    onSaveFailed = {},
                    onLeave = {},
                )
            }
        }

        waitForTag("form_account")
        compose.onNodeWithTag("form_account").performScrollTo().assertTextContains("Unassigned")
        compose.onNodeWithTag("form_account").performClick()

        waitForTag("form_account_option_$harbourId")
        compose.onNodeWithTag("form_account_option_unassigned").assertIsDisplayed()
        compose.onNodeWithText("Harbour Savings · **** 1234").assertIsDisplayed()
        compose.onNodeWithText("Coral Card · **** 5678").assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasTestTag("form_account_option_$retiredId")).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasText("Retired Wallet", substring = true)).fetchSemanticsNodes().isEmpty())

        compose.onNodeWithTag("form_account_option_$harbourId").performClick()
        compose.onNodeWithTag("form_account").assertTextContains("Harbour Savings · **** 1234")
        assertTrue(compose.onAllNodes(hasTestTag("form_before_anchor_notice")).fetchSemanticsNodes().isEmpty())

        compose.onNodeWithTag("form_amount").performScrollTo().performTextInput("25.00")
        compose.onNodeWithTag("form_title").performScrollTo().performTextInput("Fresh Bread")
        compose.onNodeWithTag("form_save").performScrollTo().performClick()

        compose.waitForIdle()
        waitForCallback { saved != null }
        assertEquals(harbourId, saved!!.accountId)
        assertEquals(false, savedUnchanged)
        assertEquals(97_500L, runBlocking { accounts.observeAccount(harbourId).first()!!.balance.balanceMinor })
    }

    @Test fun addFormBeforeAnchorWarnsStillAllowsSaveAndLeavesBalanceUnchanged() {
        val harbourId = runBlocking {
            addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", openingMinor = 100_000)
        }

        val vm = TransactionFormViewModel(null, SavedStateHandle(), t.ledger, settings, categories, t.time, accounts = accounts)
        var savedNormally = false
        var savedUnchanged: TransactionEntity? = null
        compose.setContent {
            TestTheme {
                AddScreen(
                    vm = vm,
                    prefillDate = LocalDate.of(2026, 12, 5),
                    onPrefillConsumed = {},
                    onSaved = { savedNormally = true },
                    onSavedBalanceUnchanged = { savedUnchanged = it },
                    onSaveFailed = {},
                    onLeave = {},
                )
            }
        }

        waitForTag("form_account")
        compose.onNodeWithTag("form_account").performScrollTo().performClick()
        waitForTag("form_account_option_$harbourId")
        compose.onNodeWithTag("form_account_option_$harbourId").performClick()

        waitForTag("form_before_anchor_notice")
        compose.onNodeWithTag("form_before_anchor_notice").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(
            "Dated before Harbour Savings's balance date (9 Dec, 11:43). Saving won't change its balance.",
        ).assertIsDisplayed()

        compose.onNodeWithTag("form_amount").performScrollTo().performTextInput("15.00")
        compose.onNodeWithTag("form_title").performScrollTo().performTextInput("Old Coffee")
        compose.onNodeWithTag("form_save").performScrollTo().performClick()

        compose.waitForIdle()
        waitForCallback { savedUnchanged != null }
        assertEquals(false, savedNormally)
        assertEquals(harbourId, savedUnchanged!!.accountId)
        assertEquals(100_000L, runBlocking { accounts.observeAccount(harbourId).first()!!.balance.balanceMinor })
    }

    @Test fun editFormLoadsExistingAccountAndPersistsChangeWithIncludeAccountTrue() {
        val (harbourId, cashId, txId) = runBlocking {
            val h = addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", last4 = "1234", openingMinor = 100_000)
            val c = addAccount("Pocket Cash", AccountType.CASH, "Cash", openingMinor = 50_000)
            val tx = t.ledger.addManual(
                t.draft(TxType.EXPENSE, 2_500, LocalDate.of(2026, 12, 9), "Fresh Bread", LocalTime.of(11, 43))
                    .copy(accountId = h),
                "MYR",
            ).second!!
            Triple(h, c, tx.id)
        }

        val vm = TransactionFormViewModel(txId, SavedStateHandle(), t.ledger, settings, categories, t.time, accounts = accounts)
        var done = false
        compose.setContent {
            TestTheme {
                EditScreen(
                    vm = vm,
                    onDone = { done = true },
                    onSaveFailed = {},
                    onBack = {},
                )
            }
        }

        waitForText("Harbour Savings · **** 1234")
        compose.onNodeWithTag("form_account").performScrollTo().performClick()
        waitForTag("form_account_option_$cashId")
        compose.onNodeWithTag("form_account_option_$cashId").performClick()
        compose.onNodeWithTag("form_save").performScrollTo().performClick()

        compose.waitForIdle()
        waitForCallback { done }
        assertEquals(cashId, runBlocking { t.ledger.byId(txId)!!.accountId })
        assertEquals(100_000L, runBlocking { accounts.observeAccount(harbourId).first()!!.balance.balanceMinor })
        assertEquals(47_500L, runBlocking { accounts.observeAccount(cashId).first()!!.balance.balanceMinor })
    }

    @Test fun editFormCanClearAccountToUnassigned() {
        val (harbourId, txId) = runBlocking {
            val h = addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", openingMinor = 100_000)
            val tx = t.ledger.addManual(
                t.draft(TxType.EXPENSE, 2_500, LocalDate.of(2026, 12, 9), "Fresh Bread", LocalTime.of(11, 43))
                    .copy(accountId = h),
                "MYR",
            ).second!!
            h to tx.id
        }

        val vm = TransactionFormViewModel(txId, SavedStateHandle(), t.ledger, settings, categories, t.time, accounts = accounts)
        var done = false
        compose.setContent {
            TestTheme {
                EditScreen(vm = vm, onDone = { done = true }, onSaveFailed = {}, onBack = {})
            }
        }

        waitForText("Harbour Savings")
        compose.onNodeWithTag("form_account").performScrollTo().performClick()
        waitForTag("form_account_option_unassigned")
        compose.onNodeWithTag("form_account_option_unassigned").performClick()
        compose.onNodeWithTag("form_save").performScrollTo().performClick()

        compose.waitForIdle()
        waitForCallback { done }
        assertNull(runBlocking { t.ledger.byId(txId)!!.accountId })
        assertEquals(100_000L, runBlocking { accounts.observeAccount(harbourId).first()!!.balance.balanceMinor })
    }

    @Test fun editFormShowsArchivedCurrentAccountAndAllowsKeepingUnchanged() {
        val (archivedId, txId) = runBlocking {
            addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", openingMinor = 100_000)
            val arch = addAccount("Old Wallet", AccountType.E_WALLET, "Breeze Pay", last4 = "4321", openingMinor = 30_000)
            val tx = t.ledger.addManual(
                t.draft(TxType.EXPENSE, 1_000, LocalDate.of(2026, 12, 9), "Corner Snack", LocalTime.of(11, 43))
                    .copy(accountId = arch),
                "MYR",
            ).second!!
            accounts.archive(arch)
            arch to tx.id
        }

        val vm = TransactionFormViewModel(txId, SavedStateHandle(), t.ledger, settings, categories, t.time, accounts = accounts)
        var done = false
        compose.setContent {
            TestTheme {
                EditScreen(vm = vm, onDone = { done = true }, onSaveFailed = {}, onBack = {})
            }
        }

        waitForText("Old Wallet · **** 4321 (Archived)")
        compose.onNodeWithTag("form_title").performScrollTo().performTextClearance()
        compose.onNodeWithTag("form_title").performTextInput("Updated Snack")
        compose.onNodeWithTag("form_save").performScrollTo().performClick()

        compose.waitForIdle()
        waitForCallback { done }
        val updated = runBlocking { t.ledger.byId(txId)!! }
        assertEquals("Updated Snack", updated.title)
        assertEquals(archivedId, updated.accountId)
    }

    @Test fun editFormDropsArchivedAccountOnceAnotherIsChosen() {
        val (harbourId, archivedId, txId) = runBlocking {
            val h = addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", openingMinor = 100_000)
            val arch = addAccount("Old Wallet", AccountType.E_WALLET, "Breeze Pay", last4 = "4321", openingMinor = 30_000)
            val tx = t.ledger.addManual(
                t.draft(TxType.EXPENSE, 1_000, LocalDate.of(2026, 12, 9), "Corner Snack", LocalTime.of(11, 43))
                    .copy(accountId = arch),
                "MYR",
            ).second!!
            accounts.archive(arch)
            Triple(h, arch, tx.id)
        }

        val vm = TransactionFormViewModel(txId, SavedStateHandle(), t.ledger, settings, categories, t.time, accounts = accounts)
        var done = false
        compose.setContent {
            TestTheme {
                EditScreen(vm = vm, onDone = { done = true }, onSaveFailed = {}, onBack = {})
            }
        }

        waitForText("Old Wallet · **** 4321 (Archived)")
        compose.onNodeWithTag("form_account").performScrollTo().performClick()
        waitForTag("form_account_option_$archivedId")
        compose.onNodeWithTag("form_account_option_$harbourId").performClick()

        // Re-opening the dropdown confirms the archived account is dropped once changed.
        compose.onNodeWithTag("form_account").performClick()
        waitForTag("form_account_option_$harbourId")
        assertTrue(compose.onAllNodes(hasTestTag("form_account_option_$archivedId")).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("form_account_option_$harbourId").performClick()

        compose.onNodeWithTag("form_save").performScrollTo().performClick()
        compose.waitForIdle()
        waitForCallback { done }
        assertEquals(harbourId, runBlocking { t.ledger.byId(txId)!!.accountId })
    }

    @Test fun saveFromNeedsReviewListsActiveAccountsWritesNotificationRowAndWarnsBeforeAnchor() {
        val (harbourId, archivedId, reviewId) = runBlocking {
            val h = addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", last4 = "1234", openingMinor = 100_000)
            val arch = addAccount("Old Wallet", AccountType.E_WALLET, "Breeze Pay", openingMinor = 20_000)
            accounts.archive(arch)
            val postedAt = LocalDateTime.of(2026, 12, 8, 14, 0).atZone(KL).toInstant()
            val item = ReviewItemEntity(
                id = "rev-1",
                notificationKey = "notif-1",
                sourceApp = "Breeze Pay",
                postedAt = postedAt,
                utcOffsetMinutes = 480,
                reason = ReviewReason.MULTIPLE_AMOUNTS,
                rawText = "Paid RM 12.50 at Corner Cafe. Balance RM 88.10",
                amountsMinor = "1250,8810",
                guessedType = TxType.EXPENSE,
                suggestedTitle = "Corner Cafe",
                createdAt = postedAt,
            )
            t.db.reviewItems().insert(item)
            Triple(h, arch, item.id)
        }

        val vm = TransactionFormViewModel(
            editId = null,
            handle = SavedStateHandle(),
            ledger = t.ledger,
            settings = settings,
            categories = categories,
            time = t.time,
            reviewItemId = reviewId,
            reviews = reviews,
            accounts = accounts,
        )
        var savedUnchanged: TransactionEntity? = null
        compose.setContent {
            TestTheme {
                SaveFromNotificationScreen(
                    vm = vm,
                    onSaved = {},
                    onSavedBalanceUnchanged = { savedUnchanged = it },
                    onSaveFailed = {},
                    onBack = {},
                )
            }
        }

        waitForTag("amount_chip_1250")
        compose.onNodeWithTag("amount_chip_1250").performClick()

        compose.onNodeWithTag("form_account").performScrollTo().performClick()
        waitForTag("form_account_option_$harbourId")
        assertTrue(compose.onAllNodes(hasTestTag("form_account_option_$archivedId")).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("form_account_option_$harbourId").performClick()

        waitForTag("form_before_anchor_notice")
        compose.onNodeWithTag("form_before_anchor_notice").performScrollTo().assertIsDisplayed()

        compose.onNodeWithTag("form_save").performScrollTo().performClick()
        compose.waitForIdle()
        waitForCallback { savedUnchanged != null }

        assertEquals(TxSource.NOTIFICATION, savedUnchanged!!.source)
        assertEquals(harbourId, savedUnchanged!!.accountId)
        assertNull(runBlocking { reviews.byId(reviewId) })
        assertEquals(100_000L, runBlocking { accounts.observeAccount(harbourId).first()!!.balance.balanceMinor })
    }

    @Test fun accountSelectionSurvivesSavedStateAndFormRendersAtLargeFontAndDarkTheme() {
        val harbourId = runBlocking {
            addAccount("Harbour Savings", AccountType.SAVINGS, "River Bank", last4 = "1234", openingMinor = 100_000)
        }
        val handle = SavedStateHandle()
        val firstVm = TransactionFormViewModel(null, handle, t.ledger, settings, categories, t.time, accounts = accounts)
        firstVm.setAccount(harbourId)

        val restoredVm = TransactionFormViewModel(null, handle, t.ledger, settings, categories, t.time, accounts = accounts)
        assertEquals(harbourId, restoredVm.state.value.fields.accountId)

        compose.setContent {
            val formatting = Formatting(Locale.forLanguageTag("en-MY"), CurrencyCatalog.get("MYR"), false) { KL }
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 2f)) {
                FinanceTheme(ThemeSetting.DARK) {
                    CompositionLocalProvider(LocalFormatting provides formatting) {
                        AddScreen(
                            vm = restoredVm,
                            prefillDate = null,
                            onPrefillConsumed = {},
                            onSaved = {},
                            onSaveFailed = {},
                            onLeave = {},
                        )
                    }
                }
            }
        }

        waitForText("Harbour Savings · **** 1234")
        compose.onNodeWithTag("form_account").performScrollTo().assertIsDisplayed()
    }
}
