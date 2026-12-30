# Product Requirements Document: Finance Tracker

| | |
|---|---|
| Product | Finance Tracker |
| Document | PRD v1.2 |
| Status | Phase 1 complete (2026-12-11). Later phases are added as new sections in §14. |
| Platform | Android. iOS is named below but not built. |
| Data | On-device only. No account, no server, no network required. |

## 1. Summary

Finance Tracker is a personal budget app that shows the current balance and this period’s spending on the first screen, with the month’s income and expenses listed underneath. When a selected payment app posts a notification, the budget app reads it on the phone and registers the transaction. The person can also type a transaction by hand, or import a bank statement so past rows are registered after review. Currency and personal preferences live in settings. Notification text is parsed on the device. Every record stays in a database on the phone, and Finance Tracker itself works with no internet connection.

## 2. Problem

People lose track of money because transactions are split across cash, cards, and bank files, and many budget apps require an account or a network connection before they will show a balance. This product gives one local place to see what is left, what came in, and what went out, without sending financial data anywhere.

## 3. Goals

1. Open the app and immediately see balance, total expenses, and total income for the selected month.
2. See that month’s income and expenses as a single chronological list under the summary.
3. When a selected payment app posts a payment notification, capture it on the phone and register the income or expense immediately, including while Finance Tracker is in the background.
4. Import a bank statement on the device and turn its rows into income and expense records after the person confirms them.
5. Let the person set display name preferences and the currency used for entry and display.
6. Run fully offline. Uninstalling the app or clearing its storage is the only way the app itself deletes the database.

## 4. Non-goals (Phase 1)

These were out of scope for Phase 1. `docs/ROADMAP.md` lists which could be taken up in a later phase.


- Cloud backup, sync across phones, or any user account.
- Connecting to a bank’s live API or open-banking feed.
- Reading SMS messages. Live capture uses payment-app notifications only.
- Uploading notification text, or sending it to any server for parsing.
- Multi-user or shared household budgets.
- Budgets, savings goals, bills, or recurring schedules.
- Automatic currency conversion using live exchange rates.
- Investment, debt, or net-worth tracking beyond the cash balance of recorded transactions.
- Receipt photo scanning.

A person-controlled export of a file onto the phone may be considered later. v1 does not upload that file anywhere.

## 5. Who it is for

One person tracking their own money on their own phone. They may mix cash and card spending, download statements as files, and want the app to work in airplane mode, on a metro, or with no data plan.

## 6. Product principles

- **Local first.** The database file never leaves the app sandbox except by a future explicit export the person starts.
- **Offline always.** No feature may wait on the network. There is no sign-in.
- **Confirm before writing imports.** A statement never silently creates records. The person reviews parsed rows and then saves the ones they accept.
- **Notifications register themselves.** A payment notification with a clear amount is written straight into the ledger. Parsing stays on the phone. The person can edit or delete the row afterward.
- **The first screen is the product.** Balance and the month’s activity are visible without opening another tab.
- **Money is exact.** Amounts are stored as integer minor units (cents, sen, pence), never as floating-point numbers.

## 7. Experience

The app has three areas, reached from a bottom navigation bar:

| Area | Purpose |
|---|---|
| Home | Balance, monthly expense and income totals, and the month’s transaction list |
| Add | Type a transaction by hand, or start a statement import |
| Settings | Profile, currency, and which payment apps may be captured |

Home is the screen shown every time the app launches.

```text
┌─────────────────────────────┐
│  December 2026          ‹ › │
│                             │
│  Balance          1,240.50  │
│  Income             800.00  │
│  Expenses           559.50  │
│                             │
│  This month                 │
│  ─────────────────────────  │
│  Grocery        −42.10  exp │
│  Salary        +800.00  inc │
│  Transit         −3.20  exp │
│                             │
├──────────┬─────────┬────────┤
│   Home   │   Add   │Settings│
└──────────┴─────────┴────────┘
```

Empty month: the summary shows zero balance impact for that month (income 0, expenses 0, balance carried from all time still shown — see below) and the list shows “No transactions this month” plus a button to add one.

## 8. Functional requirements

### 8.1 Home — balance and monthly activity

**Balance definition.** Balance is the sum of all income minus the sum of all expenses stored on the device, across every month. It is the running total, not only the visible month.

**Month summary.** Income is the sum of income transactions whose date falls in the selected month. Expenses are the sum of expense transactions in that month. Both sit directly under the balance.

**Month control.** The person moves to the previous or next month. The default month is the phone’s current calendar month. Future months are allowed and show an empty list until a transaction is dated there.

**List.** Under the summary, transactions for the selected month appear newest first. Each row shows:

- Title (payee or description)
- Date
- Category, when set
- Amount with a sign: `+` for income, `−` for expense
- The currency symbol from settings

**Actions on a row.** Tap a row to view it. From the detail screen the person can edit or delete it. Delete asks for confirmation. Edit and delete recalculate balance and the month totals immediately.

**Filter.** The list can show All, Income only, or Expenses only. The summary totals stay the full month figures even when the list is filtered, so the header never disagrees with the stored month.

**Acceptance**

- Given transactions in several months, Home opens on the current month and shows all-time balance plus that month’s income and expenses.
- Changing month updates the list and the month totals and leaves the all-time balance unchanged.
- Adding, editing, or deleting a transaction updates the header and the list without leaving the app or reloading from a server.
- A month with no rows shows the empty state and does not hide the balance.

### 8.2 Live capture from payment notifications

Live capture means a notification posted by a payment app becomes a ledger row without the person opening Finance Tracker. The payment app is the one that talks to the bank or wallet. Finance Tracker only reads the notification the phone already delivered, parses it locally, and stores the result. It does not call a bank API, and it does not read SMS.

**Platform.** This works on Android through the system notification listener, after the person turns that access on and chooses which apps to watch. iOS does not let an app read another app’s notifications, so on iOS the same transactions are typed by hand or imported from a statement. The rest of this section describes the Android behavior.

**Setup**

- Settings explains that capture reads payment notifications on this phone and keeps them in the local database.
- A control opens the system screen where notification access is granted. Until that access is on, nothing is captured.
- A list shows installed apps. The person selects the payment and banking apps to watch. Nothing is watched until at least one app is selected.
- Capture can be switched off without uninstalling. Existing rows stay.

**What gets registered.** For each new notification from a selected app, the app reads the title and body on device and looks for:

- One money amount
- Direction: money out (paid, sent, spent, deducted, successful payment) or money in (received, refund, credited, incoming)
- A title: merchant or counterparty name when the text contains one, otherwise the payment app’s name
- The time the notification was posted

When one amount and a direction are found, the app writes the transaction immediately and updates the balance. The Home list shows that row with the payment app’s name as the source. Category stays empty until the person sets one.

**When it does not auto-register.** If the text has no amount, more than one amount, or no direction, the notification goes to a local Needs review list. Those items do not change the balance. From that list the person can save a corrected transaction or dismiss the item. Raw notification text for a dismissed or saved item is deleted. Review items older than 30 days are deleted without being written to the ledger.

**Limits added after Phase 1 closed.** Only RM amounts are read, and they are saved directly only when the currency is MYR. A failed, requested, pending or offered payment goes to Needs review. A message that mentions a TAC, OTP or other security code is ignored and never stored, as are approval prompts and promotions with no amount. Requirements 7 and 38 in `.kiro/specs/finance-tracker/requirements.md` carry the acceptance lines.

**Duplicates.** Payment apps often update the same notification. The same notification key, or the same app plus the same amount plus the same title within two minutes, updates the existing row instead of adding another one.

**Missed notifications.** The listener only sees notifications posted while access is on and the listener is allowed to run. It does not pull history from the payment app. A payment with no notification, or a notification posted while capture was off, is entered by hand or picked up later from a statement import.

**Manual entry still exists** for cash and for anything capture missed.

| Field | Required | Notes |
|---|---|---|
| Type | Yes | Income or Expense. Default Expense. |
| Amount | Yes | Greater than zero. Decimal separator follows the currency. |
| Title | Yes | Short payee or description. |
| Date and time | Yes | Defaults to now. The person can change it. |
| Category | No | Chosen from the built-in list. |
| Note | No | Free text, stored only on device. |

Entry points: the Add tab, and the empty-state button on Home.

**Built-in categories (v1 can rename and hide).**

Expenses: Food, Transport, Groceries, Housing, Utilities, Health, Entertainment, Shopping, Education, Other.

Income: Salary, Freelance, Gift, Refund, Interest, Other.

**Save behavior.** Save writes one transaction to the local database and returns to Home on that month, with the new row visible. Cancel discards the draft.

**Validation.** Amount must be a positive number. Empty title is rejected. The error is inline; nothing is written.

**Acceptance**

- With capture on and one payment app selected, a notification that says a payment of 12.50 succeeded creates one expense for that amount while Finance Tracker is in the background. Opening Home shows the new balance.
- A second delivery of the same notification does not create a second row.
- A notification with no amount appears under Needs review and leaves the balance unchanged.
- Turning capture off stops new rows. Rows already saved remain.
- Airplane mode does not stop capture of a notification the phone has already posted, and it does not stop manual entry.
- On iOS, Settings does not offer notification capture. Manual entry and statement import still work.

### 8.3 Bank statement import

The person picks a statement file from the phone. Parsing and duplicate detection run on the device. Nothing is uploaded.

**Supported files in v1**

- CSV with a header row
- PDF bank statements that contain a text layer (not a photo or scan)

OFX/QFX is out of scope for v1.

**CSV expectations.** The importer looks for columns it can map to date, description, and amount. Common header names are recognized (for example Date, Description, Narration, Amount, Debit, Credit, Withdrawal, Deposit). If debit and credit are separate columns, a debit becomes an expense and a credit becomes income. If there is a single signed amount column, a negative value becomes an expense and a positive value becomes income. When the mapping is ambiguous, the person assigns columns on a mapping screen before preview.

**PDF expectations.** The app extracts text on device and looks for rows that contain a date and an amount. Rows it cannot parse are skipped and counted. A scanned PDF with no text layer fails with a clear message: the file has no readable text, and the person should export a CSV from the bank or enter transactions by hand.

**Preview.** Before anything is saved, the person sees a list of proposed transactions:

- Date, title, type, amount
- A warning when a row looks like a duplicate of one already stored (same date, same absolute amount, and similar title)
- Checkboxes, all selected except suspected duplicates, which start unchecked

The person can edit a row’s type, title, or category, uncheck rows, and then confirm. Only checked rows are written. Cancelling writes nothing.

**Result.** After confirm, Home shows the months that received new rows. A short summary states how many were saved, how many were skipped as duplicates, and how many PDF lines could not be read.

**Idempotency.** Importing the same file twice must not double-count. The second import marks previously saved rows as duplicates and leaves them unchecked.

**Acceptance**

- A CSV with debit and credit columns produces the right income and expense types after confirm.
- Unchecked rows are absent from the database.
- The same file imported again adds zero new rows if every row is still a duplicate.
- The import completes with the phone offline.
- A PDF with no text layer does not create records and explains why.

**Any-bank PDF import (added in Phase 1, slice 6).** Statements from any bank, savings account or credit card, are read as tables from the position of each word on the page, not by bank-specific code. The Maybank readers stay as shortcuts. Money in or out comes from separate debit and credit columns, signs, DR or CR markers, or the change in the running balance. When the app can't tell, it asks on Match columns and remembers the answer for that bank's next statement. The Preview shows whether the rows match the totals the statement prints, and never blocks saving. CSV rules above are unchanged. Requirements 60–65 in `.kiro/specs/finance-tracker/requirements.md` carry the acceptance lines.

### 8.4 Settings — user and currency

Settings are stored in the same local database. There is no profile server.

**User settings**

| Setting | Behavior |
|---|---|
| Display name | Optional. Shown on Home as a greeting (“Alex”). Blank shows “Your money” or the app name only. |
| Start of week | Stored for later calendar use. Does not change the monthly list in v1. |
| Theme | System, light, or dark. Applies immediately. |
| Capture payments | Android only. Off until notification access is granted. On means new notifications from selected apps are parsed and registered. |
| Payment apps | Android only. The installed apps whose notifications may be captured. Empty until the person selects them. |

No email, password, photo, or phone number. The app must not ask for them.

**Currency settings**

| Setting | Behavior |
|---|---|
| Currency | One active currency for the whole ledger. Picker lists common ISO currencies with symbol, code, and decimal places (USD $, EUR €, GBP £, MYR RM, SGD S$, JPY ¥, and the rest of ISO 4217). |
| Symbol position | Before or after the amount, with a sensible default per currency (RM 10.00, 10,00 €). |
| Decimal places | Taken from the currency (2 for MYR, 0 for JPY). The amount keypad and statement parser respect this. |

**Changing currency when transactions already exist.** Amounts are not converted. The app explains that numbers stay as entered and only the symbol and formatting change, and asks the person to confirm. This matches the offline rule: the app will not fetch an exchange rate.

**Changing currency when the ledger is empty.** The choice applies immediately with no warning.

**Formatting examples**

- MYR, 2 decimals: `RM 1,240.50`
- EUR, 2 decimals, symbol after: `1.240,50 €` when the phone locale uses that grouping; if locale and currency disagree, currency decimal places win and grouping follows the phone locale.
- JPY, 0 decimals: `¥ 1,240`

**Acceptance**

- Setting a display name shows it on the next visit to Home.
- Choosing JPY hides the decimal part on entry and on every amount already stored (minor units still stored correctly: 1 yen = 1 minor unit).
- Theme changes without restart.
- Settings survive a force-quit.
- No settings screen offers sign-in, sync, or backup-to-cloud.
- With capture on, a selected app’s payment notification still registers after Finance Tracker has been swiped away, as long as the system has not blocked the listener.

### 8.5 Local database and offline behavior

**Storage.** One embedded database on the phone (SQLite or the platform equivalent, such as Room on Android or SwiftData/SQLite on iOS). Files the person imports may be read temporarily and are not kept after the import finishes, except the transactions created from them.

**No network permission required.** The app must be usable with networking disabled. It must not contain analytics, crash reporters that phone home, or update checks that block launch. If a store listing later adds a crash reporter, it is outside this PRD and must stay optional and off by default.

**What is stored**

- Transactions
- Categories (built-in seed plus any rename or hide flag)
- Settings (display name, theme, currency code, symbol position)
- Import batch metadata: file name, imported-at time, and a hash of each saved source row so duplicates can be detected. The original statement file is not retained.
- Notification capture settings, and a short-lived review queue for notifications that could not be parsed. Raw notification text is deleted once the item is saved or dismissed.

**Lifecycle**

- First launch creates the database and seeds categories and a default currency from the phone locale (MYR if the region cannot be mapped).
- Later launches read only from disk.
- The operating system may evict caches; it must not be required for the ledger. The database lives in app-private storage.
- Uninstall deletes the database with the app. The empty state after reinstall is expected. The PRD does not add cloud recovery.

**Clock.** Transaction dates use the date and time the person set, stored in UTC plus the offset at entry, and displayed in the phone’s current timezone. Month grouping uses the local calendar date.

**Acceptance**

- Enable airplane mode, add a transaction, import a CSV already on the phone, change currency, kill the app, reopen it: those changes are present.
- A payment notification posted while the radio is off still becomes a local transaction if the phone delivered the notification and capture is on.
- No log or screen indicates a failed request to a server during those steps.
- Inspecting app network traffic during those steps shows no connections made by Finance Tracker.

## 9. Data model

### Transaction

| Field | Type | Notes |
|---|---|---|
| id | UUID | Generated on device |
| type | income \| expense | |
| amount_minor | integer | Always positive. Sign comes from type. |
| currency_code | string | Currency in force when the row was saved. Display uses the current settings currency code for the symbol; the numeric amount is not converted. |
| title | string | |
| category_id | UUID, nullable | |
| note | string, nullable | |
| occurred_at | datetime | |
| source | manual \| import \| notification | |
| import_batch_id | UUID, nullable | |
| source_hash | string, nullable | Duplicate detection for imported rows and for notification deliveries |
| source_app | string, nullable | Payment app name for notification rows |
| notification_key | string, nullable | System key of the notification, so an update does not create a second row |
| created_at | datetime | |
| updated_at | datetime | |

### Category

| Field | Type |
|---|---|
| id | UUID |
| name | string |
| kind | income \| expense |
| sort_order | integer |
| hidden | boolean |

### Settings (single row)

| Field | Type |
|---|---|
| display_name | string, nullable |
| theme | system \| light \| dark |
| currency_code | string |
| symbol_after | boolean |
| week_start | monday \| sunday |
| capture_enabled | boolean | Android. Default false. |
| capture_app_ids | list of strings | Android package names the person selected. |

### Import batch

| Field | Type |
|---|---|
| id | UUID |
| file_name | string |
| imported_at | datetime |
| rows_saved | integer |
| rows_skipped | integer |

## 10. Duplicate detection

Two imported rows match when all of the following are true:

- The calendar date is the same.
- The absolute amount in minor units is the same.
- The normalized title is the same or one contains the other when both titles are at least 8 characters. Normalization is trim, collapse whitespace, and case-fold.

Manual transactions and notification transactions are included in this comparison so a statement does not recreate something already registered. The person can still check the row and save it if the match is wrong (two genuine identical purchases on the same day).

A notification matches an existing notification row when the notification key is the same, or when the payment app, absolute amount, and normalized title match a row from the last two minutes. The new delivery updates that row’s time if the notification was edited, and does not insert a second transaction.

## 11. Privacy

- Financial data stays on the phone.
- The statement file is read for parsing and then dropped.
- The app does not request contacts, location, camera, microphone, or SMS access.
- The only storage permission needed is the system file picker for a statement the person chooses, which does not grant broad file access.
- Notification access is requested only for live capture, only on Android, and only after the person turns capture on. The listener reads notifications from the apps the person selected.
- Notification text is parsed in memory. It is stored only while an item sits in Needs review. It is not logged and not uploaded.
- Debug logs must not print amounts, titles, notification text, or statement text.

## 12. Edge cases

| Case | Required behavior |
|---|---|
| Amount is 0 or negative in the manual form | Block save |
| Very large amount (more than 12 digits in minor units) | Block save |
| Statement row with an unparseable date | Leave it out of the preview and count it as unreadable |
| Statement row with zero amount | Drop it |
| Two currencies inside one CSV | v1 assigns every row the active currency and shows a banner: amounts were not converted |
| Delete the only transaction | Balance returns to 0 and the month list shows the empty state |
| Device date changes | Month grouping follows the stored local date of each transaction, not “today” rewritten |
| Low storage while saving | Show an error and leave the previous database intact |
| Corrupt database on launch | Show an error. Leave the damaged file in place and do not replace it with a new empty ledger. |
| Notification has no amount | Needs review. Balance unchanged. |
| Notification has two amounts | Needs review. Balance unchanged. |
| Same payment notification updated by the payment app | Update the existing row. Do not add a second expense. |
| Notification from an app that was not selected | Ignore it. |
| Notification access revoked in system settings | Stop capture. Keep rows already saved. Settings shows that access is off. |
| Listener was not running when the payment happened | That payment is absent until the person adds it or imports a statement. |

## 13. Non-functional requirements

- Cold start to a visible Home summary in under 2 seconds on a mid-range phone with 5,000 transactions.
- Month switching feels immediate for that same size (list virtualized).
- Import preview for a 500-row CSV appears in under 5 seconds on device.
- All interactive controls have accessible names and support the system font size.
- Amounts meet contrast requirements in light and dark theme.
- The ledger write is transactional: a failed import confirm rolls back the whole batch.

## 14. Phases and release slices

The product is built in phases. Each phase is a set of release slices that is usable on its own, has its own spec folder, and is tagged in git. Phase pages are in `docs/phases/`, and `docs/ROADMAP.md` lists what could come next. Slice numbers and requirement numbers keep counting upward across phases, so a reference like "Requirement 52" never changes meaning.

### Phase 1: offline ledger, notification capture, statement import (complete, tag `phase-1`)

Spec: `.kiro/specs/finance-tracker/` (Requirements 1–65). Page: `docs/phases/phase-1.md`.

1. **Local ledger and Home.** Database, manual add, month list, balance, edit, delete.
2. **Settings.** Display name, theme, currency formatting.
3. **Notification capture.** Android listener, selected payment apps, auto-register, Needs review, duplicate updates.
4. **CSV import.** Mapping, preview, duplicate hints, confirm.
5. **PDF import.** Text-layer statements only, same preview and confirm path.
6. **Any-bank statement import.** Table reader for any bank's PDF, direction rules, Match columns for PDFs, remembered layouts, totals check (added 2026-12-11).

Each slice is still offline. Slice 1 is already a usable budget tracker.

### Phase 2: money accounts, transfers, matching, and recurring bills (planned)

Spec: `.kiro/specs/phase-2-money-accounts/` (Requirements 66–96, slices 7–10). Page: `docs/phases/phase-2.md`. The database goes from version 3 to 6, one migration per slice. Everything stays offline and in whole minor units. Where this section and a Phase 1 rule differ, the changes listed on the phase page win.

**Behaviour**

- **Accounts (slice 7).** The person adds accounts of seven types: Savings, Current, Cash, E-wallet, Credit card, BNPL, and Loan. Only the last four digits of a number are kept. A balance is never stored. It is the stated balance (the anchor) plus the transactions after it. Adjust Balance resets the anchor and records the difference as a Balance Adjustment entry that counts in no total. A transaction can be assigned to an account, and existing transactions stay Unassigned. An account with history is archived, or deleted with its transactions unassigned.
- **Transfers and net worth (slice 8).** A Transfer moves money between accounts and counts as neither income nor spending. A repayment into a loan counts as spending. Once an account exists, Home leads with Net Balance, Total Liquid Cash, and Total Debt. Statement import goes into a chosen account, rows before the stated balance are history only, and the Preview shows the balance before and after.
- **Matching (slice 9).** A captured notification is matched to an account by the last four digits and their direction, then by name, provider, or alias. A match that fails is saved as Unassigned, never guessed. Own-account transfers are recorded as transfers, and two opposite notifications of the same amount within 15 minutes are merged or suggested as a transfer. Needs review stays as in Phase 1.
- **Recurring bills (slice 10).** Bills repeat on a schedule, in Auto-Log or Manual Confirm mode, and match the payment when it arrives instead of doubling it. Reminders and the daily work use WorkManager and no exact alarms. The only permissions added are `POST_NOTIFICATIONS`, `WAKE_LOCK`, and `RECEIVE_BOOT_COMPLETED`.

**Acceptance lines**

- With no account added, every Phase 1 figure and capture result is unchanged after the upgrade.
- An account's balance equals its anchor plus the money in and out after the anchor, and editing, reassigning, or deleting a transaction changes it at once.
- Right after Adjust Balance, the account shows the value that was entered.
- A transfer never changes monthly Income or Expenses. A Balance Adjustment never changes Income, Expenses, or the cashflow balance.
- No full account or card number is stored, shown, or logged.
- A clear notification lands on the right account, or on none. It never lands on a guessed one.
- Running the daily work twice writes each bill cycle once.
- Each database version has a migration, an exported schema, and a test that older rows survive.
- The manifest has no `INTERNET`, `ACCESS_NETWORK_STATE`, or `FOREGROUND_SERVICE` permission.

### Phase 3 and later

Not planned. Candidates and what each needs are in `docs/ROADMAP.md`. To start one, follow `docs/README.md` ("Starting a new phase"), then add a section here named "Phase N" with the new behaviour and acceptance lines. Do not edit the text of earlier phases above to add new work.

## 15. Open questions

Status at the end of Phase 1 is in brackets. New phases add their own questions in their phase page.

1. Should Home’s “balance” stay all-time, or should the header show only the selected month’s net (income − expenses) and move all-time balance to a smaller line? This PRD chooses all-time balance as the primary number because that matches “overall balance,” with the month totals directly underneath. [Decided: all-time balance, as built.]
2. Is a single currency enough for v1? This PRD says yes. [Decided: one currency; changing it keeps stored numbers.]
3. Should the person be able to add their own categories in v1, or only rename the built-in ones? This PRD allows rename and hide, and leaves new categories as a small follow-up if the built-in list is not enough. [Rename and hide built; own categories are a Phase 2 candidate.]
4. Which PDF layouts from the person’s actual banks must the first parser support? That needs sample statements before build, kept out of the repository if they contain real account data. [Maybank savings and credit card are built; slice 6 reads other banks' tables, but only invented statements have been tested. Open.]
5. Which payment apps are in the first parser set? Each app’s notification wording is different. v1 should ship parsers for the apps the person actually uses, tested with sample notification text that has amounts and names replaced. [Maybank only. Open for other apps.]

## 16. Success criteria for v1 (Phase 1)

Each line is covered by automated tests, listed in the spec's `tasks.md` checkpoints. Notification capture has been run on the test emulator, not over a long period on a real phone.

- A new install works with the network off from the first launch through adding transactions, importing a CSV, and changing currency.
- Home always shows all-time balance, the selected month’s income, the selected month’s expenses, and that month’s list.
- On Android, a clear payment notification from a selected app becomes one ledger row without opening Finance Tracker, and the balance includes it on the next visit to Home.
- Statement rows, typed rows, and notification rows share the same list. The detail screen shows whether the row was typed, imported, or captured from a payment app.
- No financial record is written to any server, because there is no server.
