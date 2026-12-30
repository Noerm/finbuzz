# Design Document: Phase 2, money accounts

Builds on the Phase 1 design in `../finance-tracker/design.md`. Same stack, manual dependency injection, offline rule, and `Long` minor units. Requirements are in `requirements.md`.

## New code

| Package | Holds |
|---|---|
| `domain` | `AccountType` (with its family: asset, revolving, loan), `TxType.TRANSFER` |
| `data` | `AccountRepository`, `RecurringRepository`; changes to ledger, import, and review repositories |
| `account` | Pure Kotlin: balance math, net worth, transfer pairing |
| `notification` | `AccountRefParser` (digits and direction), `AccountMatcher` (tiers 1–3) |
| `recurring` | Pure Kotlin schedule and bill matching; `DailyWorker`; reminder notifications |
| `ui/accounts`, `ui/bills` | New screens |

Balance math, matching, pairing, and schedules have no Android imports, so they are plain JVM tests.

## Data model

| Version | Slice | Change |
|---|---|---|
| 3 → 4 | 7 | `accounts`, `account_matchers`; account columns on `transactions` |
| 4 → 5 | 9 | Capture columns on `transactions` |
| 5 → 6 | 10 | `recurring_bills`, `bill_occurrences`, the duplicate flag |

Slice 8 needs no schema change. Each step is an `AutoMigration`, except that seeding the Subscriptions and Insurance categories in 5 → 6 needs an `AutoMigrationSpec` with `onPostMigrate`.

**`accounts`**: `id`, `name`, `type`, `provider`, `last4?`, `anchor_minor`, `balance_as_of`, `as_of_date`, `credit_limit_minor?`, `principal_minor?`, `statement_date?`, `due_day?`, `reminder_days?`, `archived`, `created_at`, `updated_at`.

`anchor_minor` is the balance for asset accounts and the outstanding amount for debt accounts.

**`account_matchers`**: `account_id`, `kind` (`app` or `keyword`), `value`. Unique on all three.

**New `transactions` columns**

| Column | Version | Meaning |
|---|---|---|
| `account_id?` | 4 | Source, or for income the receiving account |
| `transfer_account_id?` | 4 | Destination of a transfer or loan instalment |
| `is_adjustment` | 4 | Balance Adjustment |
| `history_only` | 4 | The `account_id` side does not change a balance |
| `transfer_history_only` | 4 | The destination side does not change a balance |
| `source_package?` | 5 | Capturing app, for linking |
| `transfer_notification_key?` | 5 | Second identity of a merged transfer |
| `transfer_hint` | 5 | The notification held a transfer keyword |
| `suggested_pair_id?` | 5 | Merge suggestion |
| `no_pairing` | 5 | Split by hand or dismissed |
| `possible_duplicate_of?` | 6 | Flag for the person to settle |

Both history columns are separate because the two sides of a transfer have different anchors. No foreign keys are added to `transactions`, which keeps the migration to added columns; repositories keep the references valid.

`transaction.notification_key` lookups must also check `transfer_notification_key`.

**`recurring_bills`**: `id`, `title`, `variable`, `amount_minor`, `unit`, `every`, `anchor_day`, `next_due`, `end_date?`, `cycles_left?`, `account_id`, `loan_account_id?`, `category_id`, `auto_log`, `reminder_days?`, `paused`.

**`bill_occurrences`**: `bill_id`, `due_date`, `status` (`due`, `logged`, `paid`, `skipped`), `transaction_id?`. Unique on `bill_id` and `due_date`, which makes the daily work safe to repeat.

## Balance math

```
in  = Σ amount where (account_id = A and type = income and not history_only)
                  or (transfer_account_id = A and not transfer_history_only)
out = Σ amount where account_id = A and type in (expense, transfer) and not history_only

only rows after the anchor:
      (source != import and occurred_at > A.balance_as_of)
   or (source = import and local_date >= A.as_of_date)

asset: balance     = anchor + in − out
debt:  outstanding = anchor + out − in
```

One aggregate query returns every account's `in` and `out`, observed as a `Flow`. Net worth is computed from that list.

The Phase 1 balance query becomes: income minus expenses, `is_adjustment = 0`, transfers ignored. Today it treats anything that is not income as an expense, so **every use of `TxType` must be checked when `TRANSFER` is added**: queries, row signs and colours, the form, filters, import hashing, and category kinds.

Statement rows are stored at 00:00, so they are compared by date: one dated on the anchor date counts.

Adjust Balance writes the new anchor, the adjustment row, and the history-only marks in one `withTransaction`.

- **The anchor time is `AccountRules.anchorInstant(now)`**: the start of the current minute, less one millisecond. The transaction form and Save… from Needs review keep times to the minute, so a row typed in the same minute as the anchor is stamped at the start of that minute. An anchor kept to the second would leave that row out. Adding an account and Adjust Balance use the same function, so both behave the same. `as_of_date` is today's date, as for a new account.
- **The adjustment row** is the difference between the entered and computed value, dated exactly at the new `balance_as_of`, with no category and `is_adjustment = 1`. It is not an import, so the strict `>` leaves it out of the balance. The queries and `BalanceMath` also skip `is_adjustment` rows outright, so a row dated after the anchor (a clock set back) still cannot move a balance, and deleting it changes none.
- **Right after Adjust Balance the account shows the entered value in every case.** Any row already on the account that would still count against the new anchor becomes history only, on that account's side only, in the same transaction: a manual or captured row dated in the current minute or later, and a statement row dated on or after the new `as_of_date`. A row on the account's side is `account_id` (`history_only`) or `transfer_account_id` (`transfer_history_only`); the other side of a transfer is not touched. Without this, a row that was already counted, such as one dated tomorrow, would add to the entered value and the account would not show what the person typed. The preview reports how many rows this affects.
- **Adjustment rows count in no monthly Income or Expenses, cashflow balance, category breakdown, or insight.** Queries over `transactions` filter `is_adjustment = 0`: the Phase 1 balance, the monthly income and expense sums, an Income or Expenses list filter, the newest-amount example, and the stored rows a statement import or a capture compares against, so an adjustment is never taken for a duplicate. `row_count` of a month still counts every row, so a month holding only an adjustment is not shown as empty. Every new total in slices 8 to 10 must do the same.

## Matching (slice 9)

`CaptureProcessor` keeps its Phase 1 order: selected app, parse, currency, repeat check. Matching sits between parse and write, and only for a clear outcome.

1. **Candidates:** active accounts with this package as an `app` matcher, else all active.
2. **References:** `AccountRefParser` returns each four-digit reference as source, destination, or plain. The governing words are the preposition before the digits, allowing `your`, `own`, `card`, `account`, `a/c`, `no.`, `ending`, and `in` between. `charged to` is tested before `to`. A plain reference is the account of the transaction.
3. **Tier 1**, then **tier 2**, then unassigned (Requirements 83–85).
4. **Bills** (slice 10): try to link to an open cycle.
5. **Transfers:** attach to an existing transfer (87.2), else pair (88), else insert.

The provider rule for "your own account ending" now returns a transfer. Rules still match on text only, and no package name is written into code.

The raw text is read for keywords and references and then dropped. Only `transfer_hint` is kept.

## Statement import (slice 8)

The Preview gains a target account picker at the top. Changing it re-runs planning: duplicates (Requirement 81), history-only defaults, repayment tags, and the before and after balance. Source hashes are computed from the parsed rows before any tag, so tagging never changes them.

Statement rows have no time of day, so they are not auto-paired. A transfer between two banks imported from both statements is caught by Requirement 81.3 once one side is a transfer; otherwise the person uses Convert to Transfer, which offers the merge.

## Recurring work (slice 10)

`androidx.work:work-runtime` 2.12.0, the latest stable release on the androidx page when this was written. One unique daily periodic request, plus a run at app start. The worker checks `DatabaseHealth`, creates the cycles that are due, writes Auto-Log rows, and posts reminders. Auto-Log rows are stored at 00:00 on the due date; a linked notification replaces that time, so a bill due on the day an account was added still reaches its balance once paid.

## Permissions and manifest

WorkManager's own manifest asks for `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, and `FOREGROUND_SERVICE` (read from the androidx-main source; confirm against the merged manifest of the released library). The diff this phase allows:

| Permission | Today | Phase 2 | Why |
|---|---|---|---|
| `POST_NOTIFICATIONS` | absent | allowed | Reminders (Android 13+) |
| `WAKE_LOCK` | absent | allowed | WorkManager keeps the CPU on while a job runs |
| `RECEIVE_BOOT_COMPLETED` | absent | allowed | Jobs survive a restart |
| `ACCESS_NETWORK_STATE` | removed | stays removed | No network constraints are used |
| `FOREGROUND_SERVICE` | absent | removed with `tools:node="remove"` | No expedited or foreground work |
| `INTERNET` | removed | stays removed | Offline rule |

Change the allowlist in `app/build.gradle.kts` and in `InstalledPermissionsTest` in the same commit.

**Risk to check first in slice 10:** WorkManager 2.12.0's notes record a fixed crash involving network-constraint callbacks without `ACCESS_NETWORK_STATE`. The app uses no constraints, but the first task runs a job on the emulator, before and after a reboot, with the permission stripped. If it crashes, stop and ask: the choice is then allowing that permission or using `AlarmManager` with inexact alarms.

## Screens

| Screen | Change |
|---|---|
| Home | Net Balance headline with Liquid and Debt once an account exists; Unassigned filter; upcoming bills card; suggestion and duplicate banners |
| Accounts (new) | List by asset and debt, detail with transactions, form, Adjust Balance, archive |
| Transaction form and detail | Account field, Transfer type, Convert and Split |
| Import preview | Target account, History only, repayment tags, balance before and after |
| Bills (new) | Upcoming list, form, skip, mark paid |
| Bottom bar | Gains an Accounts tab: Home, Accounts, Add, Settings |

Bills open from the Home card and from Settings.

## Testing

- JVM: balance math for each account family and both anchor edges, including a statement row dated on the anchor date before and after Adjust Balance; matching with a table of invented notifications, including own-account transfers; pairing windows at 15:00 and 15:01; schedule month ends and leap years; monthly commitment rounding.
- Room: each migration keeps rows; Adjust Balance and merges are atomic; running the worker twice writes once.
- Robolectric UI: each new screen, and Home with zero and one account.
- Device: the permission test, a WorkManager run before and after reboot, one end-to-end capture to a balance.

All test data is invented.
