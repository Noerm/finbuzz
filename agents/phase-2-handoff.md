# Phase 2 handoff: Kiro to agy

The contract between the two agents. Kiro adds one section per slice. agy builds that slice's screens from it.

## Order and merging

1. **Screen plan (task 7.0).** agy works in its own git worktree on the branch `phase-2/screen-plan`, changing `UI.md` only. Kiro can build slice 7 at the same time.
2. **Kiro's part of a slice.** Kiro works on the branch `phase-2/slice-N` in this folder: every Kiro task of the slice except the checkpoint, plus the section below. It is merged into `main` once the checks pass and the person accepts it.
3. **Before any screen code for slice 7,** both are on `main`: the approved screen plan and Kiro's slice 7.
4. **agy's part.** agy starts `phase-2/slice-N-ui` from that `main`, so the screens are built on the real code. It is merged into `main` once the checks pass and the person accepts it.
5. **Checkpoint.** Kiro runs the slice checkpoint on `main`, then may start the next slice. Kiro does not start it earlier: task 8.1 edits `ui/`, and would collide with screens still being built.

Where a merge conflicts on two ticks in `tasks.md`, keep both.

## What every section must contain

A summary is not enough. "Call `getAccounts()`" does not tell agy what comes back. Copy declarations from the committed source, with every name and type as written.

- **Commit:** the hash the declarations were copied from.
- **Repository functions:** file path, then each signature with parameter names, types, defaults, `suspend`, and return type.
- **Models:** the full declaration of every type those functions take or return, with each property's name, type, and nullability.
- **Enums and sealed types:** every case, with its properties.
- **Errors:** which results each function can return, what causes each, and what the person should see.
- **Screen rules:** what the screen must enforce itself, with requirement numbers.
- **Not ready:** anything the spec asks of this slice that the code does not offer yet.

Balances, available credit, utilization, paid-off percent, net worth, and before-and-after figures are properties of Kiro's models. agy does no money arithmetic.

A change to a declared signature updates this file in the same commit.

agy uses only names that appear here or in the source. If one is missing or differs from the source, agy stops and asks the person.

## Section template

````markdown
## Slice N: <name>

Commit: <hash>

### <path to repository file>

```kotlin
// signatures, copied
```

### Models, enums, and sealed types

```kotlin
// declarations, copied
```

### Errors

| Function | Result | Cause | What the person sees |
|---|---|---|---|

### Screen rules

### Not ready
````


---

## Slice 7: accounts

Commit: 43a7d46

Branch `phase-2/slice-7`. Requirements 66 to 73. Declarations below are copied from the source at this commit. Where a KDoc comment carries a rule, it is kept.

### app/src/main/java/com/normans/financetracker/data/AccountRepository.kt

`AppContainer.accounts` is the instance. All functions are on `class AccountRepository(private val db: AppDatabase, private val time: TimeSource)`.

```kotlin
fun observeAccounts(includeArchived: Boolean = false): Flow<List<AccountWithBalance>>

fun observeAccount(id: String): Flow<AccountWithBalance?>

fun observeTransactions(accountId: String): Flow<List<AccountTransactionRow>>

fun pickerAccounts(): Flow<List<AccountOption>>

suspend fun isTypeFamilyLocked(accountId: String): Boolean

suspend fun isTypeSideLocked(accountId: String): Boolean

suspend fun providerSuggestions(query: String = ""): List<String>

suspend fun aliases(accountId: String): List<AccountAlias>

suspend fun add(form: AccountForm, opening: OpeningBalance?): AccountSaveResult

suspend fun update(id: String, form: AccountForm): AccountSaveResult

suspend fun saveAliases(accountId: String, aliases: List<AccountAlias>): WriteResult

suspend fun assignAccount(transactionId: String, accountId: String?): AssignResult

suspend fun isAfterAnchor(accountId: String, occurrence: Occurrence, source: TxSource = TxSource.MANUAL): Boolean?

suspend fun previewAdjustment(accountId: String, entry: OpeningBalance): AdjustPreviewResult

suspend fun adjustBalance(accountId: String, entry: OpeningBalance): AdjustBalanceResult

suspend fun previewRemoval(accountId: String): RemovalPreviewResult

suspend fun archive(accountId: String): ArchiveResult

suspend fun restore(accountId: String): RestoreResult

suspend fun deleteEmpty(accountId: String): DeleteAccountResult

suspend fun deleteAndUnassign(accountId: String): DeleteAndUnassignResult

companion object {
    /** Title of a Balance Adjustment entry (Requirement 71.3). */
    const val ADJUSTMENT_TITLE = "Balance Adjustment"
}
```

What each does, from the source comments:

- `observeAccounts`: accounts with computed balances, oldest first. Archived ones only when `includeArchived`.
- `observeAccount`: one account (archived too), or null when it does not exist.
- `observeTransactions`: the account's transactions, newest first, as source or destination. Empty for an unknown id. Balance Adjustment entries are in the list.
- `pickerAccounts`: active accounts only, for the Account field and Save… (Requirement 72.1).
- `isTypeFamilyLocked`: true when the account has transactions, so the type may only change within its family (66.6).
- `isTypeSideLocked`: true when the account has no transactions and a stored balance that is not zero, so the type may only change on the same side: asset to asset, or revolving and loan with each other (66.6). False for an unknown account. With no transactions and a zero stored balance, both are false and any type is allowed. The allowed list is `AccountRules.allowedTypes(current, hasTransactions, anchorMinor)`.
- `providerSuggestions`: built-in banks and providers plus those already used, filtered by `query`.
- `aliases`: the account's aliases, apps first then keywords.
- `add`: adds the account and its aliases in one database transaction. The stated `opening` balance becomes the anchor as of this minute (`AccountRules.anchorInstant`). No transaction is written (66.4). `opening` is required; null gives `BALANCE_MISSING`.
- `update`: edits the account and replaces its aliases with `form.aliases`, in one database transaction. The anchor, `balance_as_of` and the archived flag never change here (66.5). When the type would leave its family while the account has transactions, nothing is written and the result is `Invalid(listOf(AccountFieldError.TYPE_FAMILY_LOCKED))` (66.6). With no transactions and a stored balance that is not zero, a move between asset and revolving or loan gives `Invalid(listOf(AccountFieldError.TYPE_SIDE_LOCKED))`; asset to asset, and revolving and loan with each other, are allowed. With no transactions and a zero stored balance, any type is allowed. When the family changes, the anchor keeps its number and takes the new family's meaning. A name, provider or keyword with 8 or more digits in a run gives `NAME_HAS_FULL_NUMBER`, `PROVIDER_HAS_FULL_NUMBER` or `KEYWORD_HAS_FULL_NUMBER` (67.2; `add` gives them too).
- `saveAliases`: replaces the account's aliases. Blanks and repeats are dropped. `WriteResult.Failed` for an unknown account, or when a keyword has 8 or more digits in a run (67.2); nothing is written then.
- `assignAccount`: assigns an existing transaction to an account, or clears it with a null `accountId` (72.2). A changed account starts with the history-only mark off. The same account as the row's destination is refused. A Balance Adjustment entry is refused. `AssignResult.Assigned.countsInBalance` tells the screen whether to say the balance did not change (72.4).
- `isAfterAnchor`: whether a transaction with this `occurrence` and `source` on `accountId` would be after the account's anchor, so it changes the balance (70.1, 72.4). A screen calls this before saving to warn that it will not. Null when the account does not exist. A statement import compares by date, anything else by instant. It does not look at any history-only mark.
- `previewAdjustment`: what Adjust Balance would do for `entry` right now, without writing (71.1). `entry` is the balance for an asset account, the outstanding amount for a loan, and for a credit card or BNPL either the outstanding amount or, with `isAvailableCredit`, the available credit.
- `adjustBalance`: Adjust Balance (71), in one database transaction. The anchor becomes the entered value, `balance_as_of` becomes `AccountRules.anchorInstant` of now, `as_of_date` becomes today. When the entered value differs from the computed one, one "Balance Adjustment" entry is written (the difference, no category, `isAdjustment` true, dated at the new `balance_as_of`; income when an asset balance goes up or a debt goes down, expense otherwise). Every other row on this account's side that would still count against the new anchor becomes history only on that side. The other account's side of a transfer is not touched. The computed value is read inside the transaction. Archived accounts may be adjusted.
- `previewRemoval`: what the archive and delete dialogs need, without writing (73). Works for an archived account too. All figures come from one database transaction, so they agree with each other.
- `archive`: archives the account (73.3). Its rows stay. It leaves `pickerAccounts` and `observeAccounts` (unless asked for), and later matching and net worth. Archiving twice is `AlreadyArchived`, not an error.
- `restore`: restores an archived account (73.3). Its balance is computed as before.
- `deleteEmpty`: deletes an account that has no rows, with its aliases, in one database transaction (73.1). The check is made again inside the transaction: an account that gained a row since the preview (a Balance Adjustment entry counts) is refused with `HasTransactions` and nothing is deleted. The confirmation itself is the screen's job.
- `deleteAndUnassign`: "Delete and unassign transactions" (73.5), in one database transaction. The account's Balance Adjustment entries are deleted. The account is cleared from both sides of every row (`account_id` and `transfer_account_id`) and that side's history-only mark is reset. Nothing else on a row changes except `updated_at`, so monthly Income, Expenses and the cashflow balance do not move. The account's aliases and the account are deleted. Recurring bills do not exist until slice 10; task 10.x adds the pause here.

### app/src/main/java/com/normans/financetracker/data/LedgerRepository.kt

The account-related parts. `AppContainer.ledger` is the instance. The other functions of the class are unchanged from Phase 1.

```kotlin
data class TransactionDraft(
    val type: TxType,
    val amountMinor: Long,
    val title: String,
    val categoryId: String?,
    val note: String?,
    val occurrence: Occurrence,
    val accountId: String? = null,
)

fun balance(): Flow<Long>

fun monthTotals(month: YearMonth): Flow<MonthTotals>

fun monthList(month: YearMonth, filter: TxType?): Flow<List<TransactionListRow>>

fun detail(id: String): Flow<TransactionDetailRow?>

suspend fun byId(id: String): TransactionEntity?

suspend fun addManual(draft: TransactionDraft, currencyCode: String): Pair<WriteResult, TransactionEntity?>

suspend fun update(id: String, draft: TransactionDraft, includeAccount: Boolean = false): WriteResult

suspend fun delete(id: String): WriteResult
```

- `TransactionDraft.accountId` is the optional Account field (72.1): the source account, or for income the receiving one. Null means Unassigned.
- `addManual`: a `draft.accountId` that is not an active account writes nothing and returns `WriteResult.Failed` with a null row.
- `update`: the row's account is left alone unless `includeAccount` is true, so a caller that does not know about accounts cannot clear one by passing a draft with the default `accountId = null`. With `includeAccount` true, `draft.accountId` is written, and null clears it. A changed account must be active, must not be the row's destination, and starts with the history-only mark off; any of those refusals writes nothing and returns `WriteResult.Failed`. Keeping an archived account unchanged is allowed. A Balance Adjustment entry is refused the same way (71.5).
- `balance()`, `monthTotals()` and `monthList()` leave out Balance Adjustment entries as the queries state: `balance()` skips them; `monthTotals()` skips them in `incomeMinor` and `expenseMinor` but `rowCount` counts every row of the month; `monthList()` with a non-null `filter` skips them, with a null filter lists them.
- `delete`: no check for an adjustment entry. Deleting one changes no balance (71.5).

### app/src/main/java/com/normans/financetracker/data/ReviewRepository.kt

The account-related part. `AppContainer.reviews` is the instance.

```kotlin
suspend fun saveAsTransaction(
    itemId: String,
    draft: TransactionDraft,
    currencyCode: String,
): Pair<WriteResult, TransactionEntity?>
```

`draft.accountId` is written to the new `notification` row. An unknown or archived account fails the whole save: the item stays in place and the result is `WriteResult.Failed` with a null row. Unchanged and used by the screen already: `fun items(): Flow<List<ReviewItemEntity>>`, `fun count(): Flow<Int>`, `suspend fun byId(id: String): ReviewItemEntity?`, `suspend fun delete(id: String): WriteResult`.

### app/src/main/java/com/normans/financetracker/AppContainer.kt

```kotlin
/** Accounts, computed balances, aliases, and assignment (slice 7). */
val accounts = AccountRepository(db, time)
```

For the alias app picker, the existing property is used as is:

```kotlin
/** Launchable apps for Settings › Payment apps; tests replace this. */
var installedApps: InstalledApps = LauncherApps(context.applicationContext)
```

### Models, enums, and sealed types

Result and result-adjacent types in `data/AccountRepository.kt`:

```kotlin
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
```

`data/LedgerRepository.kt`:

```kotlin
/** Outcome of a database write. A failed write never leaves a partial change behind. */
sealed interface WriteResult {
    data object Success : WriteResult
    data object StorageFull : WriteResult
    data object Failed : WriteResult
}
```

`core/time/Time.kt`:

```kotlin
data class Occurrence(val instant: Instant, val utcOffsetMinutes: Int, val localDate: LocalDate) {
    /** The wall-clock time at entry, using the stored offset. */
    fun localDateTimeAtEntry(): LocalDateTime =
        LocalDateTime.ofInstant(instant, ZoneOffset.ofTotalSeconds(utcOffsetMinutes * 60))
}

/** Builds an [Occurrence] from a date and time picked in [zone]. DST gaps shift forward. */
fun occurrenceOf(date: LocalDate, time: LocalTime, zone: ZoneId): Occurrence
```

`account/AccountRules.kt` (form input, errors):

```kotlin
/** A notification alias: an installed app's package name or a keyword (Requirement 66.2). */
data class AccountAlias(val kind: MatcherKind, val value: String)

/**
 * What the add and edit form produces. Fields that do not apply to [type] are ignored, not rejected:
 * a credit limit on a savings account, a principal on a card, a statement date or due day on an asset
 * account. The repository clears them with [AccountRules.clean].
 */
data class AccountForm(
    val name: String,
    val type: AccountType,
    val provider: String,
    /** Exactly four digits, or null (Requirement 67). Blank text counts as null. */
    val last4: String? = null,
    /** Credit card and BNPL only. Required, above zero. */
    val creditLimitMinor: Long? = null,
    /** Loan only. Optional, above zero when set. */
    val principalMinor: Long? = null,
    /** Credit card, BNPL and loan. A date picked once; it repeats monthly (Requirement 68.5). */
    val statementDate: LocalDate? = null,
    /** Credit card, BNPL and loan. 1 to 31 (Requirement 68.4). */
    val dueDay: Int? = null,
    val aliases: List<AccountAlias> = emptyList(),
)

/**
 * The balance the person states when adding an account (Requirement 66.3, 68.1, 69.1). [minor] is the
 * balance for an asset account (zero or negative allowed) and the outstanding amount for a debt account.
 * When [isAvailableCredit] is true, [minor] is the available credit instead, and the type must be a
 * credit card or BNPL; the outstanding amount is then limit minus [minor]. Adjust Balance takes the same
 * value (Requirement 71.1).
 */
data class OpeningBalance(val minor: Long, val isAvailableCredit: Boolean = false)

/** One case per field error (Requirements 66 to 69). */
enum class AccountFieldError {
    NAME_BLANK,
    PROVIDER_BLANK,
    LAST4_NOT_FOUR_DIGITS,

    /** Add only: no balance, outstanding amount, or available credit was given. */
    BALANCE_MISSING,

    /** Credit card or BNPL: the limit is missing or not above zero. */
    CREDIT_LIMIT_INVALID,

    /** Loan: a principal was given but is not above zero. */
    PRINCIPAL_NOT_POSITIVE,
    DUE_DAY_OUT_OF_RANGE,

    /** The opening balance is available credit, but the type is not a credit card or BNPL. */
    AVAILABLE_CREDIT_NOT_FOR_TYPE,

    /** Edit only: the type would move between asset, revolving, and loan while the account has transactions (66.6). */
    TYPE_FAMILY_LOCKED,

    /** Edit only: no transactions, but a stored balance that is not zero, and the type would move between money you have (asset) and money you owe (revolving, loan) (66.6). */
    TYPE_SIDE_LOCKED,

    /** The name has 8 or more digits in a run (67.2). */
    NAME_HAS_FULL_NUMBER,

    /** The bank or provider has 8 or more digits in a run (67.2). */
    PROVIDER_HAS_FULL_NUMBER,

    /** A keyword alias has 8 or more digits in a run (67.2). */
    KEYWORD_HAS_FULL_NUMBER,
}
```

`account/BalanceAdjustment.kt`:

```kotlin
/** Why an Adjust Balance entry was refused. Nothing is written. */
enum class AdjustError {
    /** The entry is available credit, but the account is not a credit card or BNPL. */
    AVAILABLE_CREDIT_NOT_FOR_TYPE,

    /** The entry is available credit, but the account has no credit limit to count from. */
    CREDIT_LIMIT_MISSING,

    /** A figure would not fit in a `Long`. */
    AMOUNT_OUT_OF_RANGE,
}

/**
 * What Adjust Balance will do, or did. Every figure is in minor units. "Balance" means the balance of an
 * asset account, and "outstanding" the amount owed on a debt account; [family] says which one
 * [computedMinor], [enteredMinor] and [differenceMinor] are.
 */
data class AdjustmentPlan(
    val family: AccountFamily,
    /** What the account shows now. */
    val computedMinor: Long,
    /** What the person entered, as a balance or an outstanding amount (available credit is converted). */
    val enteredMinor: Long,
    /** [enteredMinor] − [computedMinor]. Zero means no adjustment entry is written. */
    val differenceMinor: Long,
    /** Type of the Balance Adjustment entry, or null when [differenceMinor] is zero. */
    val adjustmentType: TxType?,
    /** Amount of the Balance Adjustment entry, always positive; zero when there is none. */
    val adjustmentAmountMinor: Long,
    /** Credit card and BNPL only: the available credit now. */
    val computedAvailableCreditMinor: Long?,
    /** Credit card and BNPL only: the available credit after the adjustment. */
    val enteredAvailableCreditMinor: Long?,
)
```

`account/BalanceMath.kt`:

```kotlin
/**
 * Everything an account screen shows, already computed. Fields that do not apply to the family are null:
 * [balanceMinor] is set for an asset account only, [outstandingMinor] for a debt account only,
 * [creditLimitMinor], [availableCreditMinor] and [utilizationPercent] for credit card and BNPL only,
 * [paidOffPercent] for a loan with a principal only, [nextStatementDate] for a debt account with a
 * statement date only.
 */
data class AccountBalance(
    val family: AccountFamily,
    val balanceMinor: Long?,
    val outstandingMinor: Long?,
    val creditLimitMinor: Long?,
    /** Limit minus outstanding. Negative when over the limit. */
    val availableCreditMinor: Long?,
    /** Outstanding over limit, whole percent (half up), never below 0. Above 100 when over the limit. */
    val utilizationPercent: Int?,
    /** (principal − outstanding) ÷ principal, rounded down, limited to 0–100. */
    val paidOffPercent: Int?,
    val nextStatementDate: LocalDate?,
)
```

`data/db/Entities.kt`:

```kotlin
/** One ledger row (PRD §9). `amountMinor` is always positive; the sign comes from [type]. */
data class TransactionEntity(
    @PrimaryKey val id: String,
    val type: TxType,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "currency_code") val currencyCode: String,
    val title: String,
    @ColumnInfo(name = "category_id") val categoryId: String?,
    val note: String?,
    @ColumnInfo(name = "occurred_at") val occurredAt: Instant,
    @ColumnInfo(name = "utc_offset_min") val utcOffsetMinutes: Int,
    @ColumnInfo(name = "local_date") val localDate: LocalDate,
    val source: TxSource,
    @ColumnInfo(name = "import_batch_id") val importBatchId: String?,
    @ColumnInfo(name = "source_hash") val sourceHash: String?,
    @ColumnInfo(name = "source_app") val sourceApp: String?,
    @ColumnInfo(name = "notification_key") val notificationKey: String?,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant,
    /** Source account, or for income the receiving account. Null is Unassigned (Requirement 72). */
    @ColumnInfo(name = "account_id") val accountId: String? = null,
    /** Destination of a transfer or loan instalment. */
    @ColumnInfo(name = "transfer_account_id") val transferAccountId: String? = null,
    /** A Balance Adjustment entry (Requirement 71). */
    @ColumnInfo(name = "is_adjustment", defaultValue = "0") val isAdjustment: Boolean = false,
    /** The [accountId] side never changes a balance. */
    @ColumnInfo(name = "history_only", defaultValue = "0") val historyOnly: Boolean = false,
    /** The [transferAccountId] side never changes a balance. */
    @ColumnInfo(name = "transfer_history_only", defaultValue = "0") val transferHistoryOnly: Boolean = false,
)

/** A month-list row with its category joined in. */
data class TransactionListRow(
    @Embedded val tx: TransactionEntity,
    @ColumnInfo(name = "category_name") val categoryName: String?,
    @ColumnInfo(name = "category_key") val categoryKey: String?,
)

/** The detail screen's row: category plus the import batch it came from, if any. */
data class TransactionDetailRow(
    @Embedded val tx: TransactionEntity,
    @ColumnInfo(name = "category_name") val categoryName: String?,
    @ColumnInfo(name = "category_key") val categoryKey: String?,
    @ColumnInfo(name = "batch_file_name") val batchFileName: String?,
    @ColumnInfo(name = "batch_imported_at") val batchImportedAt: Instant?,
)

data class MonthTotals(
    @ColumnInfo(name = "row_count") val rowCount: Int,
    @ColumnInfo(name = "income_minor") val incomeMinor: Long,
    @ColumnInfo(name = "expense_minor") val expenseMinor: Long,
) {
    companion object {
        val EMPTY = MonthTotals(0, 0, 0)
    }
}

/**
 * A money account (Requirement 66). The balance is never stored: it is [anchorMinor] plus the
 * transactions after the anchor (Requirement 70). For an asset account [anchorMinor] is the balance;
 * for a debt account it is the outstanding amount. Only the last four digits of a number are kept
 * ([last4], Requirement 67). [balanceAsOf] is the instant the anchor was true; [asOfDate] is its
 * local date, which statement rows (no time of day) are compared against.
 */
data class AccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: AccountType,
    val provider: String,
    val last4: String? = null,
    @ColumnInfo(name = "anchor_minor") val anchorMinor: Long,
    @ColumnInfo(name = "balance_as_of") val balanceAsOf: Instant,
    @ColumnInfo(name = "as_of_date") val asOfDate: LocalDate,
    @ColumnInfo(name = "credit_limit_minor") val creditLimitMinor: Long? = null,
    @ColumnInfo(name = "principal_minor") val principalMinor: Long? = null,
    /** A date picked once; it repeats monthly on the same day of month (Requirement 68.5). */
    @ColumnInfo(name = "statement_date") val statementDate: LocalDate? = null,
    /** Day of month, 1 to 31 (Requirement 68.4). */
    @ColumnInfo(name = "due_day") val dueDay: Int? = null,
    @ColumnInfo(name = "reminder_days") val reminderDays: Int? = null,
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant,
)

@Entity(tableName = "review_items", indices = [Index("created_at"), Index("notification_key")])
data class ReviewItemEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "notification_key") val notificationKey: String,
    @ColumnInfo(name = "source_app") val sourceApp: String,
    @ColumnInfo(name = "posted_at") val postedAt: Instant,
    @ColumnInfo(name = "utc_offset_min") val utcOffsetMinutes: Int,
    val reason: ReviewReason,
    @ColumnInfo(name = "raw_text") val rawText: String,
    /** Every amount found, in minor units, comma-separated, for the Save… amount chips. */
    @ColumnInfo(name = "amounts_minor") val amountsMinor: String,
    @ColumnInfo(name = "guessed_type") val guessedType: TxType?,
    @ColumnInfo(name = "suggested_title") val suggestedTitle: String?,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
) {
    val amounts: List<Long> get() = amountsMinor.split(',').mapNotNull { it.toLongOrNull() }
}
```

`domain/Enums.kt`:

```kotlin
/** Stored values match PRD §9 (`income`, `expense`, …) so SQL can compare against literals. */
enum class TxType(val stored: String) {
    INCOME("income"),
    EXPENSE("expense");
}

enum class TxSource(val stored: String) {
    MANUAL("manual"),
    IMPORT("import"),
    NOTIFICATION("notification");
}

/** Why a notification went to Needs review instead of the ledger (UI.md §7 reason chips). */
enum class ReviewReason(val stored: String) {
    NO_AMOUNT("no_amount"),
    MULTIPLE_AMOUNTS("multiple_amounts"),
    DIRECTION_UNCLEAR("direction_unclear"),
    OTHER_CURRENCY("other_currency");
}

/** How an account's balance behaves (Requirement 66, Glossary). Asset money is held; debt money is owed. */
enum class AccountFamily { ASSET, REVOLVING, LOAN;

    val isDebt: Boolean get() = this != ASSET
}

/** The seven account types of Requirement 66.1. Stored values are stable, lower-case words. */
enum class AccountType(val stored: String, val family: AccountFamily) {
    SAVINGS("savings", AccountFamily.ASSET),
    CURRENT("current", AccountFamily.ASSET),
    CASH("cash", AccountFamily.ASSET),
    E_WALLET("e_wallet", AccountFamily.ASSET),
    CREDIT_CARD("credit_card", AccountFamily.REVOLVING),
    BNPL("bnpl", AccountFamily.REVOLVING),
    LOAN("loan", AccountFamily.LOAN);
}

/** What an account matcher row holds: an installed app's package name, or a keyword (Requirement 66.2). */
enum class MatcherKind(val stored: String) {
    APP("app"),
    KEYWORD("keyword");
}
```

(`companion object { fun from(stored: String) … }` of each enum is left out here; it is in the source.)

### Errors

`WriteResult.Failed` is a single case for several causes, so a screen cannot tell them apart. Use the generic save-failed message the Phase 1 form already has. `StorageFull` always means the phone is out of space: use the existing storage-full message.

| Function | Result | Cause | What the person sees |
|---|---|---|---|
| `add` | `Saved(accountId)` | Written. | Account list or detail of the new account. |
| `add` | `Invalid(errors)` | One or more of `NAME_BLANK`, `PROVIDER_BLANK`, `LAST4_NOT_FOUR_DIGITS`, `CREDIT_LIMIT_INVALID`, `PRINCIPAL_NOT_POSITIVE`, `DUE_DAY_OUT_OF_RANGE`, `BALANCE_MISSING`, `AVAILABLE_CREDIT_NOT_FOR_TYPE`. Nothing written. | A message on each field named. `BALANCE_MISSING` on the balance field, `CREDIT_LIMIT_INVALID` on the limit, `AVAILABLE_CREDIT_NOT_FOR_TYPE` on the balance mode switch. |
| `add`, `update` | `StorageFull` | Phone storage full. | Storage-full message. |
| `add`, `update` | `Failed` | Other database failure. | Save-failed message. |
| `update` | `Saved(accountId)` | Written. | Back to the account detail. |
| `update` | `Invalid(errors)` | As `add`, minus `BALANCE_MISSING` and `AVAILABLE_CREDIT_NOT_FOR_TYPE`; plus `TYPE_FAMILY_LOCKED` (also returned when the account gained rows after `isTypeFamilyLocked` was read) and `TYPE_SIDE_LOCKED`. | Field messages. `TYPE_FAMILY_LOCKED`: on the type field, "type cannot change between asset, credit and loan while the account has transactions" (66.6). `TYPE_SIDE_LOCKED`: on the type field, "To switch between money you have and money you owe, delete this account and add it again." (66.6). |
| `update` | `NotFound` | Account deleted meanwhile. | Account no longer exists; go back to the list. |
| `saveAliases` | `WriteResult.Success` | Written. | Nothing. |
| `saveAliases` | `WriteResult.Failed` | Unknown account, a keyword with 8 or more digits in a run, or other database failure. | Save-failed message. |
| `saveAliases` | `WriteResult.StorageFull` | Storage full. | Storage-full message. |
| `assignAccount` | `Assigned(countsInBalance = true)` | Row now uses the account and moves its balance. | Nothing extra. |
| `assignAccount` | `Assigned(countsInBalance = false)` | Row is dated at or before the anchor, or history only. | Say the balance did not change (72.4). |
| `assignAccount` | `Cleared` | Account removed from the row. | Row shows "Unassigned". |
| `assignAccount` | `TransactionNotFound` | Row deleted meanwhile. | Row no longer exists; go back. |
| `assignAccount` | `AccountNotFound` | Account deleted meanwhile. | Account no longer exists; refresh the picker. |
| `assignAccount` | `AccountArchived` | Account archived meanwhile, and the row does not already use it. | Account is archived; refresh the picker. |
| `assignAccount` | `SameAsDestination` | Account is already the row's destination. Only reachable once transfers exist (slice 8). | Choose a different account. |
| `assignAccount` | `ReadOnly` | The row is a Balance Adjustment entry. The screen must not offer assign, so this is a safety net. | Save-failed message. |
| `assignAccount` | `StorageFull`, `Failed` | As above. | Storage-full or save-failed message. |
| `isAfterAnchor` | `true` | The row will change the balance. | Nothing. |
| `isAfterAnchor` | `false` | The row will not change the balance. | Say so before or on saving (72.4). |
| `isAfterAnchor` | `null` | Account does not exist. | Treat as an unavailable account. |
| `previewAdjustment` | `Ready(plan, rowsBecomingHistoryOnly)` | Computed. | Show computed, entered, difference, and, when `rowsBecomingHistoryOnly > 0`, that many rows stop counting. |
| `previewAdjustment`, `adjustBalance` | `Invalid(AVAILABLE_CREDIT_NOT_FOR_TYPE)` | Available credit entered for a type that is not a credit card or BNPL. | Message on the entry. The screen should not offer the switch for other types. |
| `previewAdjustment`, `adjustBalance` | `Invalid(CREDIT_LIMIT_MISSING)` | Available credit entered, but the account has no credit limit. | "Set a credit limit first" and offer Edit. |
| `previewAdjustment`, `adjustBalance` | `Invalid(AMOUNT_OUT_OF_RANGE)` | A figure would not fit in a `Long`. | "That amount is too large." |
| `previewAdjustment`, `adjustBalance` | `AccountNotFound` | Account deleted meanwhile. | Account no longer exists. |
| `adjustBalance` | `Adjusted(plan, adjustmentId, rowsMadeHistoryOnly)` | Written. `adjustmentId` is null when `plan.differenceMinor` is zero. | Account shows the entered value. |
| `adjustBalance` | `StorageFull`, `Failed` | As above. | Storage-full or save-failed message. |
| `previewRemoval` | `Ready(preview)` | Read. | Dialog choices from `hasTransactions`; balance from `amountMinor`. |
| `previewRemoval` | `NotFound` | Account deleted meanwhile. | Account no longer exists. |
| `archive` | `Archived` | Done. | Back to the list; account gone from it. |
| `archive` | `AlreadyArchived` | Archived meanwhile. | Treat as done. |
| `restore` | `Restored`, `AlreadyActive` | Done, or restored meanwhile. | Treat as done. |
| `archive`, `restore` | `NotFound` | Account deleted meanwhile. | Account no longer exists. |
| `archive`, `restore` | `StorageFull`, `Failed` | As above. | Storage-full or save-failed message. |
| `deleteEmpty` | `Deleted` | Done. | Back to the list. |
| `deleteEmpty` | `HasTransactions(count)` | The account gained rows since the preview. Nothing deleted. | Re-run `previewRemoval` and show the Archive and "Delete and unassign" choices. |
| `deleteEmpty`, `deleteAndUnassign` | `NotFound` | Account deleted meanwhile. | Account no longer exists. |
| `deleteEmpty`, `deleteAndUnassign` | `StorageFull`, `Failed` | As above. | Storage-full or save-failed message. |
| `deleteAndUnassign` | `Deleted(rowsUnassigned, adjustmentsDeleted)` | Done. | Back to the list; may say how many transactions are now Unassigned. |
| `LedgerRepository.addManual` | `(Failed, null)` | `draft.accountId` is unknown or archived, or another database failure. | Save-failed message. |
| `LedgerRepository.update` | `Failed` | Row missing; row is a Balance Adjustment entry; changed account is unknown, archived, or the row's destination; or another database failure. | Save-failed message. |
| `LedgerRepository.update`, `addManual`, `delete`, `ReviewRepository.saveAsTransaction` | `StorageFull` | Storage full. | Storage-full message. |
| `ReviewRepository.saveAsTransaction` | `(Failed, null)` | Item gone, `draft.accountId` unknown or archived, or another database failure. The item stays. | Save-failed message. |
| `LedgerRepository.delete` | `Failed` | Row missing, or another database failure. | The existing delete-failed message. |

### Screen rules

The form and the repositories enforce everything in the Errors table. These are what the screen itself must do.

**Edit form (72.1, 72.2).**
- The Account field lists `pickerAccounts()` only, plus "Unassigned" (null). It is optional.
- The edit form calls `ledger.update(editId, draft, includeAccount = true)`. Without `includeAccount = true` the account field is ignored and a change is silently lost. Fill `TransactionDraft.accountId` from the field, loaded from `TransactionEntity.accountId` when editing.
- When the row's current account is archived, it is not in `pickerAccounts()`. Show it as the selected value anyway (look it up with `observeAccounts(includeArchived = true)`) and keep it selectable as "unchanged". Keeping it is allowed; choosing another one drops it from the choices.
- The Add form and Save… from Needs review pass `accountId` in the draft to `addManual` and `saveAsTransaction`. They need no extra flag.
- Neither list row type (`TransactionListRow`, `TransactionDetailRow`) carries the account's name. Resolve it from `observeAccounts(includeArchived = true)` by `tx.accountId`. This is a lookup, not arithmetic.

**Adjustment row (71.4, 71.5).**
- A row with `tx.isAdjustment == true` is read-only: no Edit button, no assign or change-account control, no "Set category" button, no way to open the edit form.
- It may be deleted. Deleting it changes no balance and no monthly total. The confirmation must not say the balance or totals will update.
- Show it as "Balance Adjustment" (`AccountRepository.ADJUSTMENT_TITLE`), with no category, not coloured or signed as income or expense, and not read aloud as one. Its `type` is `INCOME` or `EXPENSE` in storage only so that the plan's direction is recorded.
- It is not an ordinary row that fails to count: `AccountTransactionRow.countsInBalance` is false for it by design. Do not show the "does not change the balance" note (72.4) on it.

**Adjust Balance (71).**
- Call `previewAdjustment` while the person types or before confirming. Show `plan.computedMinor`, `plan.enteredMinor`, `plan.differenceMinor`. For a credit card or BNPL, `computedAvailableCreditMinor` and `enteredAvailableCreditMinor` are set; show them when the person entered available credit.
- Say how many rows become history only when `rowsBecomingHistoryOnly > 0` (71.6).
- When `plan.differenceMinor == 0L`, say that no entry will be written.
- The result of `adjustBalance` may differ from the preview (`plan` in `Adjusted`). Show the applied one.
- Adjusting is allowed on an archived account.

**Utilization bar (68.3).** `AccountBalance.utilizationPercent` is never below 0 but can be above 100 when over the limit. Draw the bar with the value limited to 0 to 100, and print the real percent in the text ("Used: {outstanding} / {limit} ({percent}%)"). `availableCreditMinor` can be negative; show it as is. Show the bar for a credit card or BNPL only (`creditLimitMinor != null`). Show "Paid off {percent}%" for a loan only when `paidOffPercent != null`; it is already limited to 0 to 100. A loan shows no credit limit or available credit (69.2). `nextStatementDate` is null when no statement date is set.

**Balance before archive or delete (73.4).**
- Call `previewRemoval` when the person opens the dialog. When `hasNonZeroAmount`, show `amountMinor` (a balance for `family == ASSET`, an outstanding amount for a debt) and say it leaves the net worth totals. Show it for Archive, Delete, and "Delete and unassign".
- `hasTransactions == false`: offer Delete only, after confirmation (73.1). `true`: offer Archive as the default, and "Delete and unassign transactions" (73.2). An archived account (`archived == true`) offers Restore as well.
- For "Delete and unassign", say how many ordinary transactions become Unassigned (`unassignCount`) and how many Balance Adjustment entries are deleted (`adjustmentCount`).
- When `deleteEmpty` returns `HasTransactions`, go back to the choices with a new preview.

**Assigned or entered row that does not change the balance (72.4).**
- After `assignAccount` returns `Assigned(countsInBalance = false)`, say the balance did not change.
- Before saving a new or edited row with an account, call `isAfterAnchor(accountId, occurrence, source)` (`source` is `TxSource.MANUAL` for the Add form, the row's own source on edit and on Save…, which is `NOTIFICATION`). When it returns `false`, warn the person before or as they save. This is a warning only; the save is still allowed.
- On the account's transaction list, a row with `countsInBalance == false` is shown as not counted (for example muted, with a short note). History-only rows after Adjust Balance appear the same way.

**Account form (66 to 69).**
- Type picker: on edit, offer `AccountRules.allowedTypes(current, hasTransactions, anchorMinor)`. That is the same family when `isTypeFamilyLocked(id)` is true; the same side (asset, or revolving and loan) when `isTypeSideLocked(id)` is true; every type otherwise. When limited, show "To switch between money you have and money you owe, delete this account and add it again." (66.6).
- Provider field: `providerSuggestions(query)`; any typed text is allowed, except 8 or more digits in a run (`AccountRules.hasFullNumber`; same for the name and keywords; show "Don't enter a full account or card number. Use Last 4 digits." on the field and refuse a bad keyword when it is added; app aliases are not checked) (67.2).
- Currency change (66.7): `CurrencyPickerViewModel(settings, ledger, accounts)` asks for confirmation when there are ledger rows or any account, archived ones included. With rows, the example amount is the ledger balance as before. With only accounts, it is the balance (or outstanding amount) of the first account, oldest first, whose amount is not zero.
- Last 4 digits: show as `maskedNumber` (`**** 1234`). Never ask for or keep more digits (67.2).
- Credit limit only for `REVOLVING`, principal only for `LOAN`, statement date and due day for debt families. Opening balance is required on add (`BALANCE_MISSING`); a credit card or BNPL may enter outstanding or available credit with `OpeningBalance.isAvailableCredit`. The edit form has no balance field (66.5).
- Statement date: a date picker. The chosen date repeats monthly (68.5); do not show it as a one-off. The due day is a number 1 to 31.
- Amounts in `AccountForm`, `OpeningBalance` and the Adjust Balance entry are minor units; use the existing amount input.

**Existing `ui/` files the Account field touches** (checked at this commit):
- `ui/form/TransactionFormViewModel.kt`: `FormFields` has no account; add it. `init` loads the row with `ledger.byId(editId)`, so read `tx.accountId` there. `loadReviewItem` creates `FormFields` for Save…. `save()` builds `TransactionDraft(...)` without `accountId`, and calls `ledger.update(editId, draft)` without `includeAccount`. Both change. The saved state keys (`KEY_TYPE`, `KEY_AMOUNT`, …) need one for the account.
- `ui/form/TransactionForm.kt`: the field itself, and `FormCallbacks` (an `onAccount`).
- `ui/form/FormScreens.kt`: `rememberCallbacks` builds `FormCallbacks`; `AddScreen`, `EditScreen`, `SaveFromNotificationScreen` all use it. The account list must reach the form.
- `ui/detail/Detail.kt`: `DetailViewModel(id, ledger)` has no `AccountRepository`; assign, change, clear, and the account line go here.
- `ui/navigation/AppNavHost.kt`: builds `DetailViewModel(id, container.ledger)` (about line 197) and the form view model (about line 334), so `container.accounts` must be passed to both.
- `res/values/strings.xml`: new strings.

**Where an adjustment row is shown wrongly today** (checked at this commit; every one needs a fix, because `TxType` has only `INCOME` and `EXPENSE` and a Balance Adjustment entry is stored as one of them):
- `ui/components/Components.kt`, `TransactionRow`: shows an adjustment as income or expense. The trailing `MoneyText(tx.amountMinor, tx.type)` colours and signs it. The spoken label picks `R.string.row_spoken_income` or `R.string.row_spoken_expense` from `tx.type`. The category icon is the "no category" one. It must be neutral, with a "Balance Adjustment" label.
- `ui/components/Formatting.kt`, `MoneyText` and `Formatting.signed`: take only a `TxType`, so every caller shows `+` or `−` and a colour. Give the adjustment its own call.
- `ui/home/HomeScreen.kt` (the list uses `TransactionRow`) and `ui/home/HomeViewModel.kt`: the unfiltered month list includes adjustment rows (`monthList` with a null filter); that is correct (Requirement 76.2). The totals and the balance in `HomeUiState` already leave them out. `totals.rowCount` counts them, so a month with only an adjustment is not "empty". That is intended; do not "fix" it.
- `ui/detail/Detail.kt`:
  - Top bar: the Edit icon button and the Delete icon button show for every row. Hide Edit for an adjustment.
  - `DetailContent`: the amount (`MoneyText(tx.amountMinor, tx.type, …)`) and the type chip (`R.string.form_type_income` or `R.string.form_type_expense`) show an adjustment as income or expense.
  - `DetailContent`: with no category the row shows "No category" and a "Set" button (`R.string.detail_set_category`) that calls `onEdit`. An adjustment has no category and must not have the button.
  - The delete confirmation uses `R.string.detail_delete_body`, "Your balance and %1$s totals will update." This is wrong for an adjustment: deleting it changes no balance and no total (71.4, 71.5). Use different text for it.
  - `sourceText`: an adjustment has `source = MANUAL`, so it says "typed". Show that it is an adjustment instead.
- `ui/form/TransactionFormViewModel.kt` `init`: `ledger.byId(editId)` loads any row, including an adjustment, into the edit form. Saving then returns `WriteResult.Failed`. No route should open the form for an adjustment (`EditRoute` is reached from `Detail.kt` and from the "Set" button above).
- `ui/settings/SettingsViewModels.kt` (`CurrencyPickerViewModel.pick`): `ledger.hasAny()` is true when the only rows are adjustment entries, so changing the currency then shows the "existing rows" warning. This is correct: those rows hold amounts in the old currency. `ledger.latestAmount()` already skips adjustments.
- Not affected: `ui/statement/` (the duplicate check and `entriesBetween` skip adjustments), `ui/capture/` (never lists ledger rows).

### Not ready

- No Transfer type: `TxType` has `INCOME` and `EXPENSE` only. Transfers, loan instalments, "Convert to Transfer", and `SameAsDestination` in practice come in slice 8 (task 8.1 onward). `LineKind.TRANSFER` exists in `account/BalanceMath.kt` only.
- No net worth figures, and no Home headline for accounts (slice 8, tasks 8.3a and 8.3b). `LedgerRepository.balance()` is still the cashflow balance.
- No Unassigned filter, Unassigned counts, or "assign from Needs review" list (slice 9, task 9.6a). `assignAccount` and `TransactionDraft.accountId` exist, but nothing lists the rows that have no account.
- No count of accounts as a flow. "At least one account exists" (75.1) can be read from `observeAccounts()`.
- The `reminder_days` column exists on `AccountEntity` with no repository function. Reminders come in slice 10.
- `deleteAndUnassign` does not pause recurring bills yet (73.5). Recurring bills do not exist until slice 10; task 10.x adds the pause in the same transaction.
- No import into an account, and no automatic assignment from capture or matching (slices 8 and 9). A captured or imported row has `accountId = null` until the person assigns it.
- `TransactionListRow` and `TransactionDetailRow` have no account name or account fields beyond `tx.accountId` and `tx.transferAccountId`.
- The commit hash was recorded as given, 43a7d46. The declarations were copied from the files in the working folder; no command could be run to compare them with that commit.
