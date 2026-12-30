package com.normans.financetracker.data

import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import androidx.room.withTransaction
import com.normans.financetracker.account.AccountAlias
import com.normans.financetracker.account.AccountBalance
import com.normans.financetracker.account.AccountBalances
import com.normans.financetracker.account.AccountFieldError
import com.normans.financetracker.account.AccountForm
import com.normans.financetracker.account.AccountRules
import com.normans.financetracker.account.AdjustError
import com.normans.financetracker.account.AdjustPlanResult
import com.normans.financetracker.account.AdjustmentPlan
import com.normans.financetracker.account.BalanceAdjustment
import com.normans.financetracker.account.BalanceMath
import com.normans.financetracker.account.BankProviders
import com.normans.financetracker.account.OpeningBalance
import com.normans.financetracker.core.time.Occurrence
import com.normans.financetracker.core.time.TimeSource
import com.normans.financetracker.data.db.AccountDao
import com.normans.financetracker.data.db.AccountEntity
import com.normans.financetracker.data.db.AccountMatcherEntity
import com.normans.financetracker.data.db.AppDatabase
import com.normans.financetracker.data.db.TransactionEntity
import com.normans.financetracker.data.db.TransactionListRow
import com.normans.financetracker.data.db.terms
import com.normans.financetracker.domain.AccountFamily
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.TxSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.UUID

/** An account and everything its card shows, computed (Requirements 66 to 70). agy does no arithmetic. */
data class AccountWithBalance(
    val account: AccountEntity,
    val balance: AccountBalance,
    /** `**** 1234`, or null when no digits are kept (Requirement 67.3). */
    val maskedNumber: String?,
)

/** An account in a picker (Requirement 72.1). Active accounts only. */
data class AccountOption(
    val id: String,
    val name: String,
    val type: AccountType,
    val provider: String,
    val maskedNumber: String?,
)

/**
 * One row of an account's transaction list. [countsInBalance] is false when the row is not after the
 * account's anchor, or is history only on this account's side: the row is shown but moves nothing
 * (Requirements 70.5 and 72.4).
 */
data class AccountTransactionRow(
    val row: TransactionListRow,
    val countsInBalance: Boolean,
)

sealed interface AccountSaveResult {
    data class Saved(val accountId: String) : AccountSaveResult

    /** Nothing was written. Every field error found, in a fixed order. */
    data class Invalid(val errors: List<AccountFieldError>) : AccountSaveResult
    data object NotFound : AccountSaveResult
    data object StorageFull : AccountSaveResult
    data object Failed : AccountSaveResult
}

sealed interface AssignResult {
    /** The row now uses the account. [countsInBalance] false means the balance did not change (Requirement 72.4). */
    data class Assigned(val countsInBalance: Boolean) : AssignResult

    /** The row is now Unassigned. */
    data object Cleared : AssignResult
    data object TransactionNotFound : AssignResult
    data object AccountNotFound : AssignResult

    /** An archived account cannot take a row, unless the row already uses it. */
    data object AccountArchived : AssignResult

    /** The account is already the row's transfer or loan-instalment destination. */
    data object SameAsDestination : AssignResult

    /** A Balance Adjustment entry is read-only (Requirement 71.5). */
    data object ReadOnly : AssignResult
    data object StorageFull : AssignResult
    data object Failed : AssignResult
}

/**
 * What Adjust Balance will do, shown before the person confirms (Requirement 71). [plan] has the
 * computed value, the entered value, the difference, and the entry that would be written.
 */
sealed interface AdjustPreviewResult {
    /**
     * [rowsBecomingHistoryOnly] is how many existing rows on this account's side would stop counting
     * (a row in the current minute or dated later, a statement row dated on or after today), so the
     * screen can say so.
     */
    data class Ready(val plan: AdjustmentPlan, val rowsBecomingHistoryOnly: Int) : AdjustPreviewResult
    data class Invalid(val error: AdjustError) : AdjustPreviewResult
    data object AccountNotFound : AdjustPreviewResult
}

sealed interface AdjustBalanceResult {
    /**
     * The account now shows [AdjustmentPlan.enteredMinor]. [plan] is what was applied, worked out inside the
     * database transaction (it can differ from the preview if a row arrived in between).
     * [adjustmentId] is the new entry, or null when the difference was zero.
     */
    data class Adjusted(
        val plan: AdjustmentPlan,
        val adjustmentId: String?,
        val rowsMadeHistoryOnly: Int,
    ) : AdjustBalanceResult

    /** Nothing was written. */
    data class Invalid(val error: AdjustError) : AdjustBalanceResult
    data object AccountNotFound : AdjustBalanceResult
    data object StorageFull : AdjustBalanceResult
    data object Failed : AdjustBalanceResult
}

/**
 * Everything the archive and delete dialogs need, read in one database transaction (Requirement 73).
 *
 * - [hasTransactions] decides the choices. False: offer Delete only. True: offer Archive (the default)
 *   and "Delete and unassign transactions". An archived account offers Restore as well.
 * - [amountMinor] is the current balance for an asset account and the outstanding amount for a debt
 *   account ([family] says which). [hasNonZeroAmount] is true when the dialog must show it and say it
 *   leaves the net worth totals (73.4).
 * - [transactionCount] is every row that names the account as source or destination, Balance Adjustment
 *   entries included. [unassignCount] is the ordinary rows "Delete and unassign" would clear.
 *   [adjustmentCount] is the Balance Adjustment entries it would delete. They add up to [transactionCount].
 */
data class AccountRemovalPreview(
    val accountId: String,
    val name: String,
    val type: AccountType,
    val family: AccountFamily,
    val archived: Boolean,
    val hasTransactions: Boolean,
    val transactionCount: Int,
    val unassignCount: Int,
    val adjustmentCount: Int,
    val amountMinor: Long,
    val hasNonZeroAmount: Boolean,
)

sealed interface RemovalPreviewResult {
    data class Ready(val preview: AccountRemovalPreview) : RemovalPreviewResult
    data object NotFound : RemovalPreviewResult
}

sealed interface ArchiveResult {
    data object Archived : ArchiveResult
    data object AlreadyArchived : ArchiveResult
    data object NotFound : ArchiveResult
    data object StorageFull : ArchiveResult
    data object Failed : ArchiveResult
}

sealed interface RestoreResult {
    data object Restored : RestoreResult
    data object AlreadyActive : RestoreResult
    data object NotFound : RestoreResult
    data object StorageFull : RestoreResult
    data object Failed : RestoreResult
}

sealed interface DeleteAccountResult {
    /** The account and its aliases are gone. It had no rows. */
    data object Deleted : DeleteAccountResult

    /** The account gained rows since the preview. Nothing was deleted. [count] is how many name it now. */
    data class HasTransactions(val count: Int) : DeleteAccountResult
    data object NotFound : DeleteAccountResult
    data object StorageFull : DeleteAccountResult
    data object Failed : DeleteAccountResult
}

sealed interface DeleteAndUnassignResult {
    /** [rowsUnassigned] ordinary rows were cleared, [adjustmentsDeleted] Balance Adjustment entries were deleted. */
    data class Deleted(val rowsUnassigned: Int, val adjustmentsDeleted: Int) : DeleteAndUnassignResult
    data object NotFound : DeleteAndUnassignResult
    data object StorageFull : DeleteAndUnassignResult
    data object Failed : DeleteAndUnassignResult
}

/** Accounts: the rules of Requirements 66 to 73. */
class AccountRepository(private val db: AppDatabase, private val time: TimeSource) {
    private val dao = db.accounts()
    private val txDao = db.transactions()

    /** Accounts with computed balances, oldest first. Archived ones only when [includeArchived]. */
    fun observeAccounts(includeArchived: Boolean = false): Flow<List<AccountWithBalance>> =
        combine(dao.observeAll(), dao.flows()) { accounts, flows ->
            val today = time.today()
            val byId = flows.associateBy { it.accountId }
            accounts.filter { includeArchived || !it.archived }
                .map { a -> withBalance(a, byId[a.id]?.toFlow(), today) }
        }

    /** One account (archived too), or null when it does not exist. */
    fun observeAccount(id: String): Flow<AccountWithBalance?> =
        combine(dao.observe(id), dao.flows()) { account, flows ->
            account?.let { withBalance(it, flows.firstOrNull { f -> f.accountId == id }?.toFlow(), time.today()) }
        }

    /** The account's transactions, newest first, as source or destination. Empty for an unknown id. */
    fun observeTransactions(accountId: String): Flow<List<AccountTransactionRow>> =
        combine(dao.observe(accountId), txDao.rowsOfAccount(accountId)) { account, rows ->
            if (account == null) emptyList() else rows.map { AccountTransactionRow(it, countsInBalance(account, it.tx)) }
        }

    /** Active accounts only, for the Account field and Save… (Requirement 72.1). */
    fun pickerAccounts(): Flow<List<AccountOption>> = dao.observeAll().map { list ->
        list.filter { !it.archived }
            .map { AccountOption(it.id, it.name, it.type, it.provider, AccountRules.maskedNumber(it.last4)) }
    }

    /** Whether the type may not change between asset, revolving, and loan: the account has transactions (66.6). */
    suspend fun isTypeFamilyLocked(accountId: String): Boolean = dao.transactionCount(accountId) > 0

    /**
     * Whether the account has no transactions but a stored balance that is not zero, so the type may
     * only change between asset and asset, or revolving and loan (66.6). False for an unknown account.
     */
    suspend fun isTypeSideLocked(accountId: String): Boolean {
        val account = dao.byId(accountId) ?: return false
        return account.anchorMinor != 0L && dao.transactionCount(accountId) == 0
    }

    /** Built-in banks and providers plus those already used, filtered by [query]. */
    suspend fun providerSuggestions(query: String = ""): List<String> = BankProviders.suggest(query, dao.providers())

    /** The account's aliases, apps first then keywords. */
    suspend fun aliases(accountId: String): List<AccountAlias> =
        dao.matchersOf(accountId).map { AccountAlias(it.kind, it.value) }

    /**
     * Adds an account and its aliases in one database transaction. The stated [opening] balance becomes
     * the anchor as of this minute ([AccountRules.anchorInstant]); no transaction is written (Requirement 66.4). [opening] is
     * required.
     */
    suspend fun add(form: AccountForm, opening: OpeningBalance?): AccountSaveResult {
        val clean = AccountRules.clean(form)
        val errors = AccountRules.validate(clean, opening, requireOpening = true)
        if (errors.isNotEmpty()) return AccountSaveResult.Invalid(errors)
        val now = time.now()
        val entity = AccountEntity(
            id = UUID.randomUUID().toString(),
            name = clean.name,
            type = clean.type,
            provider = clean.provider,
            last4 = clean.last4,
            anchorMinor = AccountRules.anchorMinor(clean, opening!!),
            balanceAsOf = AccountRules.anchorInstant(now),
            asOfDate = time.today(),
            creditLimitMinor = clean.creditLimitMinor,
            principalMinor = clean.principalMinor,
            statementDate = clean.statementDate,
            dueDay = clean.dueDay,
            createdAt = now,
            updatedAt = now,
        )
        val result = writeAtomically("account_add") {
            dao.insert(entity)
            clean.aliases.forEach { dao.insertMatcher(AccountMatcherEntity(entity.id, it.kind, it.value)) }
        }
        return result.toSave(entity.id)
    }

    /**
     * Edits an account and replaces its aliases with `form.aliases`, in one database transaction. The
     * anchor, `balance_as_of` and the archived flag never change here (Requirement 66.5). The type may
     * change as [AccountRules.allowedTypes] says (Requirement 66.6): with transactions, within the family
     * only, else the result is [AccountFieldError.TYPE_FAMILY_LOCKED]; with none and a stored balance that
     * is not zero, only between asset and asset, or revolving and loan, else
     * [AccountFieldError.TYPE_SIDE_LOCKED]; with none and a zero stored balance, any type. Nothing is
     * written on an error. When the family changes, the anchor keeps its number and takes the new
     * family's meaning. A name, provider or keyword with 8 or more digits in a run is refused
     * (Requirement 67.2).
     */
    suspend fun update(id: String, form: AccountForm): AccountSaveResult {
        val existing = dao.byId(id) ?: return AccountSaveResult.NotFound
        val clean = AccountRules.clean(form)
        val errors = AccountRules.validate(clean, opening = null, requireOpening = false)
        if (errors.isNotEmpty()) return AccountSaveResult.Invalid(errors)
        var lockedOrGone: AccountSaveResult? = null
        val result = writeAtomically("account_update") {
            val current = dao.byId(id)
            if (current == null) {
                lockedOrGone = AccountSaveResult.NotFound
                return@writeAtomically
            }
            val typeError = AccountRules.typeChangeError(
                current = current.type,
                target = clean.type,
                hasTransactions = dao.transactionCount(id) > 0,
                anchorMinor = current.anchorMinor,
            )
            if (typeError != null) {
                lockedOrGone = AccountSaveResult.Invalid(listOf(typeError))
                return@writeAtomically
            }
            val updated = current.copy(
                name = clean.name,
                type = clean.type,
                provider = clean.provider,
                last4 = clean.last4,
                creditLimitMinor = clean.creditLimitMinor,
                principalMinor = clean.principalMinor,
                statementDate = clean.statementDate,
                dueDay = clean.dueDay,
                updatedAt = time.now(),
            )
            if (dao.update(updated) != 1) throw SQLiteException("row missing")
            replaceMatchers(id, clean.aliases)
        }
        lockedOrGone?.let { return it }
        return result.toSave(existing.id)
    }

    /**
     * Replaces the account's aliases. Blanks and repeats are dropped. [WriteResult.Failed] for an unknown
     * account, or when a keyword has 8 or more digits in a run (Requirement 67.2); nothing is written then.
     */
    suspend fun saveAliases(accountId: String, aliases: List<AccountAlias>): WriteResult {
        val clean = AccountRules.cleanAliases(aliases)
        if (AccountRules.hasFullNumberKeyword(clean)) return WriteResult.Failed
        return writeAtomically("account_aliases") {
            val current = dao.byId(accountId) ?: throw SQLiteException("row missing")
            replaceMatchers(accountId, clean)
            if (dao.update(current.copy(updatedAt = time.now())) != 1) throw SQLiteException("row missing")
        }
    }

    /**
     * Assigns an existing transaction to an account, or clears it with a null [accountId] (Requirement
     * 72.2). A changed account starts with the history-only mark off. The same account as the row's
     * destination is refused. A Balance Adjustment entry is refused. [AssignResult.Assigned.countsInBalance]
     * tells the screen whether to say the balance did not change (Requirement 72.4).
     */
    suspend fun assignAccount(transactionId: String, accountId: String?): AssignResult {
        var outcome: AssignResult = AssignResult.Failed
        val written = writeAtomically("tx_assign") {
            val tx = txDao.byId(transactionId)
            if (tx == null) {
                outcome = AssignResult.TransactionNotFound
                return@writeAtomically
            }
            if (tx.isAdjustment) {
                outcome = AssignResult.ReadOnly
                return@writeAtomically
            }
            if (accountId == null) {
                if (tx.accountId != null) {
                    if (txDao.update(tx.copy(accountId = null, historyOnly = false, updatedAt = time.now())) != 1) {
                        throw SQLiteException("row missing")
                    }
                }
                outcome = AssignResult.Cleared
                return@writeAtomically
            }
            val account = dao.byId(accountId)
            if (account == null) {
                outcome = AssignResult.AccountNotFound
                return@writeAtomically
            }
            if (account.archived && tx.accountId != accountId) {
                outcome = AssignResult.AccountArchived
                return@writeAtomically
            }
            if (tx.transferAccountId == accountId) {
                outcome = AssignResult.SameAsDestination
                return@writeAtomically
            }
            val updated = if (tx.accountId == accountId) {
                tx
            } else {
                tx.copy(accountId = accountId, historyOnly = false, updatedAt = time.now())
                    .also { if (txDao.update(it) != 1) throw SQLiteException("row missing") }
            }
            outcome = AssignResult.Assigned(countsInBalance(account, updated))
        }
        return when (written) {
            WriteResult.Success -> outcome
            WriteResult.StorageFull -> AssignResult.StorageFull
            WriteResult.Failed -> AssignResult.Failed
        }
    }

    /**
     * Whether a transaction with this [occurrence] and [source] on [accountId] would be after the
     * account's anchor, so it changes the balance (Requirements 70.1 and 72.4). A screen calls this
     * before saving to warn that it will not. Null when the account does not exist. A statement import
     * compares by date, anything else by instant.
     */
    suspend fun isAfterAnchor(accountId: String, occurrence: Occurrence, source: TxSource = TxSource.MANUAL): Boolean? {
        val a = dao.byId(accountId) ?: return null
        return BalanceMath.isAfterAnchor(source == TxSource.IMPORT, occurrence.instant, occurrence.localDate, a.balanceAsOf, a.asOfDate)
    }

    /**
     * What Adjust Balance would do for [entry] right now, without writing (Requirement 71.1). [entry] is
     * the balance for an asset account, the outstanding amount for a loan, and for a credit card or BNPL
     * either the outstanding amount or, with `isAvailableCredit`, the available credit.
     */
    suspend fun previewAdjustment(accountId: String, entry: OpeningBalance): AdjustPreviewResult {
        val account = dao.byId(accountId) ?: return AdjustPreviewResult.AccountNotFound
        val planned = BalanceAdjustment.plan(account.terms(), dao.flowOf(accountId)?.toFlow(), entry, time.today())
        val plan = when (planned) {
            is AdjustPlanResult.Rejected -> return AdjustPreviewResult.Invalid(planned.error)
            is AdjustPlanResult.Ready -> planned.plan
        }
        val rows = dao.countCountingAgainst(accountId, AccountRules.anchorInstant(time.now()), time.today())
        return AdjustPreviewResult.Ready(plan, rows)
    }

    /**
     * Adjust Balance (Requirement 71), in one database transaction:
     *
     * 1. The anchor becomes the entered value, `balance_as_of` becomes [AccountRules.anchorInstant] of
     *    now, and `as_of_date` becomes today.
     * 2. When the entered value differs from the computed one, one "Balance Adjustment" entry is
     *    written: the difference, no category, `is_adjustment` true, dated at the new `balance_as_of`.
     *    Income when an asset balance goes up or a debt goes down, expense otherwise. Nothing is written
     *    when they are equal.
     * 3. Every other row on this account's side that would still count against the new anchor becomes
     *    history only on that side: a row dated in the current minute or later, and a statement row dated
     *    on or after today. The other account's side of a transfer is not touched.
     *
     * So the account shows the entered value right after. The computed value is read inside the
     * transaction. Archived accounts may be adjusted.
     */
    suspend fun adjustBalance(accountId: String, entry: OpeningBalance): AdjustBalanceResult {
        var outcome: AdjustBalanceResult = AdjustBalanceResult.Failed
        val written = writeAtomically("account_adjust") {
            val account = dao.byId(accountId)
            if (account == null) {
                outcome = AdjustBalanceResult.AccountNotFound
                return@writeAtomically
            }
            val today = time.today()
            val planned = BalanceAdjustment.plan(account.terms(), dao.flowOf(accountId)?.toFlow(), entry, today)
            val plan = when (planned) {
                is AdjustPlanResult.Rejected -> {
                    outcome = AdjustBalanceResult.Invalid(planned.error)
                    return@writeAtomically
                }
                is AdjustPlanResult.Ready -> planned.plan
            }
            val now = time.now()
            val anchorAt = AccountRules.anchorInstant(now)
            val at = anchorAt.atZone(time.zone())
            val rows = dao.countCountingAgainst(accountId, anchorAt, today)

            if (dao.update(
                    account.copy(anchorMinor = plan.enteredMinor, balanceAsOf = anchorAt, asOfDate = today, updatedAt = now),
                ) != 1
            ) {
                throw SQLiteException("row missing")
            }
            var adjustmentId: String? = null
            if (plan.adjustmentType != null) {
                val currency = db.settings().current()?.currencyCode ?: throw SQLiteException("settings missing")
                adjustmentId = UUID.randomUUID().toString()
                txDao.insert(
                    TransactionEntity(
                        id = adjustmentId,
                        type = plan.adjustmentType,
                        amountMinor = plan.adjustmentAmountMinor,
                        currencyCode = currency,
                        title = ADJUSTMENT_TITLE,
                        categoryId = null,
                        note = null,
                        occurredAt = anchorAt,
                        utcOffsetMinutes = at.offset.totalSeconds / 60,
                        localDate = at.toLocalDate(),
                        source = TxSource.MANUAL,
                        importBatchId = null,
                        sourceHash = null,
                        sourceApp = null,
                        notificationKey = null,
                        createdAt = now,
                        updatedAt = now,
                        accountId = accountId,
                        isAdjustment = true,
                    ),
                )
            }
            dao.markHistoryOnly(accountId, anchorAt, today, now)
            dao.markTransferHistoryOnly(accountId, anchorAt, today, now)
            outcome = AdjustBalanceResult.Adjusted(plan, adjustmentId, rows)
        }
        return when (written) {
            WriteResult.Success -> outcome
            WriteResult.StorageFull -> AdjustBalanceResult.StorageFull
            WriteResult.Failed -> AdjustBalanceResult.Failed
        }
    }

    /**
     * What the archive and delete dialogs need, without writing (Requirement 73). Works for an archived
     * account too. All figures come from one database transaction, so they agree with each other.
     */
    suspend fun previewRemoval(accountId: String): RemovalPreviewResult = db.withTransaction {
        val account = dao.byId(accountId) ?: return@withTransaction RemovalPreviewResult.NotFound
        val balance = AccountBalances.compute(account.terms(), dao.flowOf(accountId)?.toFlow(), time.today())
        val amount = balance.balanceMinor ?: balance.outstandingMinor ?: 0L
        val ordinary = dao.ordinaryRowCount(accountId)
        val adjustments = dao.adjustmentCount(accountId)
        RemovalPreviewResult.Ready(
            AccountRemovalPreview(
                accountId = account.id,
                name = account.name,
                type = account.type,
                family = account.type.family,
                archived = account.archived,
                hasTransactions = ordinary + adjustments > 0,
                transactionCount = ordinary + adjustments,
                unassignCount = ordinary,
                adjustmentCount = adjustments,
                amountMinor = amount,
                hasNonZeroAmount = amount != 0L,
            ),
        )
    }

    /**
     * Archives the account (Requirement 73.3). Its rows stay. It leaves [pickerAccounts] and
     * [observeAccounts] (unless asked for), and later matching and net worth. Archiving twice is
     * [ArchiveResult.AlreadyArchived], not an error.
     */
    suspend fun archive(accountId: String): ArchiveResult = setArchived(accountId, true).let {
        when (it) {
            StatusChange.Changed -> ArchiveResult.Archived
            StatusChange.Same -> ArchiveResult.AlreadyArchived
            StatusChange.Missing -> ArchiveResult.NotFound
            StatusChange.Full -> ArchiveResult.StorageFull
            StatusChange.Broke -> ArchiveResult.Failed
        }
    }

    /** Restores an archived account (Requirement 73.3). Its balance is computed as before. */
    suspend fun restore(accountId: String): RestoreResult = setArchived(accountId, false).let {
        when (it) {
            StatusChange.Changed -> RestoreResult.Restored
            StatusChange.Same -> RestoreResult.AlreadyActive
            StatusChange.Missing -> RestoreResult.NotFound
            StatusChange.Full -> RestoreResult.StorageFull
            StatusChange.Broke -> RestoreResult.Failed
        }
    }

    /**
     * Deletes an account that has no rows, with its aliases, in one database transaction (Requirement
     * 73.1). The check is made again inside the transaction: an account that gained a row since the
     * preview (a Balance Adjustment entry counts) is refused with [DeleteAccountResult.HasTransactions]
     * and nothing is deleted. The confirmation itself is the screen's job.
     */
    suspend fun deleteEmpty(accountId: String): DeleteAccountResult {
        var outcome: DeleteAccountResult = DeleteAccountResult.Failed
        val written = writeAtomically("account_delete") {
            if (dao.byId(accountId) == null) {
                outcome = DeleteAccountResult.NotFound
                return@writeAtomically
            }
            val rows = dao.ordinaryRowCount(accountId) + dao.adjustmentCount(accountId)
            if (rows > 0) {
                outcome = DeleteAccountResult.HasTransactions(rows)
                return@writeAtomically
            }
            dao.deleteMatchers(accountId)
            if (dao.delete(accountId) != 1) throw SQLiteException("row missing")
            outcome = DeleteAccountResult.Deleted
        }
        return when (written) {
            WriteResult.Success -> outcome
            WriteResult.StorageFull -> DeleteAccountResult.StorageFull
            WriteResult.Failed -> DeleteAccountResult.Failed
        }
    }

    /**
     * "Delete and unassign transactions" (Requirement 73.5), in one database transaction:
     *
     * 1. The account's Balance Adjustment entries are deleted.
     * 2. The account is cleared from both sides of every row (`account_id` and `transfer_account_id`),
     *    and that side's history-only mark is reset. Nothing else on a row changes except `updated_at`:
     *    type, amount, date, category and title stay, so monthly Income, Expenses and the cashflow
     *    balance do not move (Balance Adjustment entries were never in them).
     * 3. The account's aliases and the account are deleted.
     *
     * Recurring bills do not exist until slice 10. Task 10.x adds the pause here, in the same
     * transaction (Requirement 73.5).
     */
    suspend fun deleteAndUnassign(accountId: String): DeleteAndUnassignResult {
        var outcome: DeleteAndUnassignResult = DeleteAndUnassignResult.Failed
        val written = writeAtomically("account_delete_unassign") {
            if (dao.byId(accountId) == null) {
                outcome = DeleteAndUnassignResult.NotFound
                return@writeAtomically
            }
            val now = time.now()
            val ordinary = dao.ordinaryRowCount(accountId)
            val adjustments = dao.deleteAdjustments(accountId)
            dao.clearSource(accountId, now)
            dao.clearDestination(accountId, now)
            // TODO(slice 10, task 10.x): pause the account's recurring bills here, before the delete.
            dao.deleteMatchers(accountId)
            if (dao.delete(accountId) != 1) throw SQLiteException("row missing")
            outcome = DeleteAndUnassignResult.Deleted(ordinary, adjustments)
        }
        return when (written) {
            WriteResult.Success -> outcome
            WriteResult.StorageFull -> DeleteAndUnassignResult.StorageFull
            WriteResult.Failed -> DeleteAndUnassignResult.Failed
        }
    }

    private enum class StatusChange { Changed, Same, Missing, Full, Broke }

    private suspend fun setArchived(accountId: String, archived: Boolean): StatusChange {
        var outcome = StatusChange.Broke
        val written = writeAtomically(if (archived) "account_archive" else "account_restore") {
            val account = dao.byId(accountId)
            outcome = when {
                account == null -> StatusChange.Missing
                account.archived == archived -> StatusChange.Same
                else -> {
                    if (dao.setArchived(accountId, archived, time.now()) != 1) throw SQLiteException("row missing")
                    StatusChange.Changed
                }
            }
        }
        return when (written) {
            WriteResult.Success -> outcome
            WriteResult.StorageFull -> StatusChange.Full
            WriteResult.Failed -> StatusChange.Broke
        }
    }

    private fun withBalance(account: AccountEntity, flow: com.normans.financetracker.account.AccountFlow?, today: java.time.LocalDate) =
        AccountWithBalance(
            account = account,
            balance = AccountBalances.compute(account.terms(), flow, today),
            maskedNumber = AccountRules.maskedNumber(account.last4),
        )

    private suspend fun replaceMatchers(accountId: String, aliases: List<AccountAlias>) {
        dao.deleteMatchers(accountId)
        aliases.forEach { dao.insertMatcher(AccountMatcherEntity(accountId, it.kind, it.value)) }
    }

    /** Runs [block] in one database transaction; a full disk is reported as such (SQLite's rollback hides it). */
    private suspend fun writeAtomically(event: String, block: suspend () -> Unit): WriteResult {
        var full = false
        val result = runWrite(event) {
            db.withTransaction {
                try {
                    block()
                } catch (e: SQLiteFullException) {
                    full = true
                    throw e
                }
            }
        }
        return if (full) WriteResult.StorageFull else result
    }

    private fun WriteResult.toSave(id: String): AccountSaveResult = when (this) {
        WriteResult.Success -> AccountSaveResult.Saved(id)
        WriteResult.StorageFull -> AccountSaveResult.StorageFull
        WriteResult.Failed -> AccountSaveResult.Failed
    }

    companion object {
        /** Title of a Balance Adjustment entry (Requirement 71.3). */
        const val ADJUSTMENT_TITLE = "Balance Adjustment"
    }
}

/** Whether a row may take [accountId]: the account exists and is active, or the row already uses it. */
internal suspend fun AccountDao.canTake(accountId: String, current: String?): Boolean {
    val a = byId(accountId) ?: return false
    return !a.archived || accountId == current
}

/**
 * Whether a row on this account's side moves its balance: after the anchor, not history only, and not
 * a Balance Adjustment entry.
 */
internal fun countsInBalance(account: AccountEntity, tx: TransactionEntity): Boolean {
    if (tx.isAdjustment) return false
    val after = BalanceMath.isAfterAnchor(
        tx.source == TxSource.IMPORT, tx.occurredAt, tx.localDate, account.balanceAsOf, account.asOfDate,
    )
    val fromThis = tx.accountId == account.id && !tx.historyOnly
    val toThis = tx.transferAccountId == account.id && !tx.transferHistoryOnly
    return after && (fromThis || toThis)
}
