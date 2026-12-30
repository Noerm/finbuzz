# Requirements Document

## Introduction

Finance Tracker is a single-person, offline Android budget app. Home shows the all-time balance, the selected month's income and expenses, and that month's transactions. People add transactions by hand or import a bank statement (CSV, or PDF with a text layer) after reviewing it. Payment-notification capture is specified here but built later from `agents/claude-code.md`.

Sources, in order of authority: `PRD.md` v1.1, `UI.md` (approved 2026-12-09; the §9 open questions keep their drafted defaults), and `agents/kiro.md`.

Decisions from the spec review on 2026-12-09 are folded in: password-protected PDFs get a password prompt (Requirement 58); Maybank savings statements, from the sample you shared, get a dedicated PDF layout (Requirement 52); the App follows the phone's clock only, with time-zone travel out of scope (Requirement 32); the file picker keeps the UI.md file types. The review on 2026-12-11 settled two slice 3 points: Maybank's notification wording is the first parser set (Requirement 59), and a captured notification is identified by its key plus its created time, so an app that reuses one notification ID for every payment still gets one row per payment (Requirements 6 and 37). Also on 2026-12-11, the person asked for PDF statements from any bank, savings account or credit card, to import without bank-specific code; that is slice 6 (Requirements 60–65).

How this document is organised:

- **Requirements 1–40** map one-to-one to the PRD acceptance rules (§8.1–§8.5) and the §12 edge cases, as `agents/kiro.md` asks.
- **Requirements 41–57** cover PRD and UI.md rules that have no acceptance line of their own (filter, form, detail, categories, formatting, import mapping and preview, duplicates, privacy, performance, accessibility). Without them, tasks for those rules would trace to nothing.
- **Requirements 58 and 59** come from the spec reviews (password-protected PDFs; Maybank notifications first).
- **Requirements 60–65** come from the request on 2026-12-11 to import any bank's savings or credit card statements (slice 6).
- Requirements for slice 3 (notification capture) are written in full so the slice 3 tests can be checked against them. They are implemented later from `agents/claude-code.md`.

## Glossary

- **App**: the Finance Tracker Android application.
- **Ledger**: the transactions stored in the App's on-device database.
- **Home**: the first screen: greeting, month switcher, summary, filter, and month list.
- **Summary**: the Home card with Balance, Income, and Expenses.
- **Balance**: the sum of all income minus the sum of all expenses in the Ledger, across every month.
- **Income / Expenses**: the sums of income / expense transactions whose local date falls in the selected month.
- **Minor units**: the integer count of the currency's smallest unit (sen, cents, whole yen). 1 yen = 1 minor unit.
- **Local date**: the calendar date of a transaction at the UTC offset stored when it was entered.
- **Active currency**: the one currency set in Settings for the whole Ledger.
- **Importer**: the component that reads a statement file, parses it, checks duplicates, and saves confirmed rows.
- **Preview**: the import screen where the person reviews proposed rows before anything is saved.
- **Possible duplicate**: a proposed import row that matches a stored transaction under Requirement 53.
- **Capture service**: the Android notification listener built in slice 3.
- **Needs review**: the local queue of notifications that had no single clear amount or no direction (slice 3).
- **Created time**: the timestamp the payment app sets on a notification (Android `Notification.when`), shown next to it in the notification shade.
- **Post time**: when Android received the latest version of a notification (`StatusBarNotification.postTime`). It changes every time the app updates the notification.
- **Bank-specific reader**: a PDF reader written for one bank's layout: Maybank savings (Requirement 52.2) and Maybank credit card (Requirement 52.8).
- **Table reader**: the reader that rebuilds any statement's transaction table from the position of each word on the page (slice 6).
- **Stored layout**: the person's column choices for one statement heading, kept on the phone and reused for later files with the same heading.

## Phase

All of Requirements 1–65 belong to Phase 1 (see `docs/phases/phase-1.md`). New phases get their own spec folder and continue the numbering from 66.

## Traceability

| Req | Source | Slice |
|---|---|---|
| 1–4 | PRD §8.1 acceptance 1–4 | 1 |
| 5–8 | PRD §8.2 acceptance 1–4 | 3 |
| 9 | PRD §8.2 acceptance 5 | 3 (capture), 1 (manual entry) |
| 10 | PRD §8.2 acceptance 6 (iOS) | Not built: Android-only project |
| 11–14 | PRD §8.3 acceptance 1–4 | 4 (14 also 5) |
| 15 | PRD §8.3 acceptance 5 | 5 |
| 16–20 | PRD §8.4 acceptance 1–5 | 2 |
| 21 | PRD §8.4 acceptance 6 | 3 |
| 22 | PRD §8.5 acceptance 1 | 1, 2, 4 (verified after 4) |
| 23 | PRD §8.5 acceptance 2 | 3 |
| 24–25 | PRD §8.5 acceptance 3–4 | 1 (verified after 4) |
| 26–27 | PRD §12: amount 0 or negative; more than 12 digits | 1 |
| 28–30 | PRD §12: unparseable date; zero amount; two currencies in one CSV | 4 (28–29 also 5) |
| 31–34 | PRD §12: delete only transaction; device date changes; low storage; corrupt database | 1 (33 also 2, 4) |
| 35–40 | PRD §12: the six notification rows | 3 |
| 41 | PRD §8.1 List, Filter; UI.md §3 | 1 |
| 42 | PRD §8.2 manual entry, save, validation; UI.md §5 | 1 |
| 43 | PRD §8.1 row actions, §16; UI.md §4 | 1 |
| 44 | PRD §8.2 categories, §15 Q3; kiro.md; UI.md §6.3 | 1 (seed), 2 (rename, hide) |
| 45 | PRD §6, §8.4 formatting; kiro.md; UI.md §1 | 1, 2 |
| 46 | PRD §8.4 currency change; kiro.md; UI.md §6.1, §9 | 2 |
| 47 | PRD §8.5 lifecycle; kiro.md; UI.md §2 | 1 |
| 48 | PRD §8.3 supported files; UI.md §5.1 | 4, 5 |
| 49 | PRD §8.3 CSV expectations; UI.md §5.2 | 4 |
| 50 | PRD §8.3 preview; UI.md §5.3 | 4 |
| 51 | PRD §8.3 result; UI.md §5.4 | 4 |
| 52 | PRD §8.3 PDF expectations; kiro.md slice 5; Maybank savings sample (review 2026-12-09); Maybank credit card statement (reported 2026-12-11) | 5 |
| 53 | PRD §10, §8.5 (source row hash); kiro.md | 4 |
| 54 | PRD §13 (transactional write); kiro.md slice 4 | 4 |
| 55 | PRD §6, §8.5, §11; kiro.md manifest rule | 1, 4, 5 |
| 56 | PRD §13 performance | 1, 4 |
| 57 | PRD §13 accessibility and contrast; UI.md §1 | 1, 2, 4 |
| 58 | Spec review decision 2026-12-09 (password-protected PDFs) | 5 |
| 59 | PRD §15 Q5, answered in the review on 2026-12-11 (Maybank first) | 3 |
| 60–65 | Request on 2026-12-11: import any bank's savings or credit card statement; PRD §8.3 | 6 |

PRD §16 success criteria are covered by Requirements 1, 5, 22, 25, 41.3, 43.2, and 47.3.

## Requirements

### Requirement 1: Home opens on the current month

Source: PRD §8.1 acceptance 1. Slice 1.

**User Story:** As the person tracking my money, I want Home to open on this month with my all-time balance and this month's totals, so that I see where I stand as soon as the App opens.

#### Acceptance Criteria

1. WHEN the App launches, THE App SHALL show Home with the phone's current calendar month selected.
2. THE Summary SHALL show Balance as the sum of all income minus the sum of all expenses in the Ledger, across every month.
3. THE Summary SHALL show Income and Expenses for the selected month only, counting transactions by their local date.
4. WHILE the Ledger holds transactions in several months, THE Summary SHALL include every month in Balance and only the selected month in Income and Expenses.
5. THE App SHALL compute Balance, Income, and Expenses in integer minor units, with no floating-point arithmetic.

### Requirement 2: Changing month keeps the balance

Source: PRD §8.1 acceptance 2. Slice 1.

**User Story:** As the person, I want to move between months without my balance changing, so that the headline number always means the same thing.

#### Acceptance Criteria

1. WHEN the person taps the previous or next arrow, THE Home SHALL select the adjacent month and show that month's list, Income, and Expenses.
2. WHEN the selected month changes, THE Summary SHALL show the same Balance as before the change.
3. THE month switcher SHALL keep both arrows enabled, so future months can be selected.
4. WHILE the selected month is not the current month, THE month switcher SHALL show a Today button that selects the current month.

### Requirement 3: Add, edit, and delete update Home in place

Source: PRD §8.1 acceptance 3. Slice 1.

**User Story:** As the person, I want Home to reflect every change I make straight away, so that the numbers are never stale.

#### Acceptance Criteria

1. WHEN a transaction is saved from Add, THE App SHALL write one row, show Home on the transaction's month, scroll to the new row, briefly highlight it, and show the snackbar "Saved".
2. WHEN a transaction is edited and saved, THE Summary and list SHALL show the edited values the next time Home is visible, with no manual reload.
3. WHEN a transaction is deleted, THE Summary and list SHALL drop it.
4. THE Home SHALL observe the database for the Summary and list, so no change waits on a server or a manual refresh.

### Requirement 4: Empty month keeps the balance visible

Source: PRD §8.1 acceptance 4. Slice 1.

**User Story:** As the person, I want an empty month to still show my balance, so that I never lose sight of the total.

#### Acceptance Criteria

1. WHEN the selected month has no transactions, THE Summary SHALL still show the all-time Balance, with Income and Expenses at zero in the active currency format (for example `+RM 0.00` and `−RM 0.00`).
2. WHEN the selected month has no transactions, THE list SHALL show "No transactions this month" and an Add transaction button.
3. WHEN the person taps Add transaction in that state, THE App SHALL open Add with the date inside the selected month: now for the current month, otherwise the 1st of the selected month at the current time of day.
4. WHEN the Ledger is empty, THE Summary SHALL show a Balance of zero together with the empty-month state.

### Requirement 5: A captured payment registers in the background

Source: PRD §8.2 acceptance 1. Slice 3, implemented from `agents/claude-code.md`.

**User Story:** As the person, I want a payment notification from a selected app to become an expense on its own, so that I don't have to type wallet payments.

#### Acceptance Criteria

1. WHILE capture is on, notification access is granted, and at least one app is selected, WHEN a selected app posts a notification saying a payment of 12.50 succeeded, THE Capture service SHALL write one expense of 1250 minor units with source `notification`, even while the App is in the background.
2. THE Capture service SHALL title the row with the merchant or counterparty when the text has one, otherwise with the payment app's name, date it at the notification's post time, and leave the category empty.
3. WHEN the person opens Home after the capture, THE Balance SHALL include the new expense.

### Requirement 6: A repeated delivery does not add a row

Source: PRD §8.2 acceptance 2; PRD §10 as changed in the review on 2026-12-11 (identity is the key plus the created time). Slice 3.

**User Story:** As the person, I want a notification delivered twice to count once, so that my expenses are not doubled.

#### Acceptance Criteria

1. WHEN a notification with the same notification key and the same created time as a captured row is delivered again, THE Capture service SHALL update that row and SHALL NOT insert another.
    A row saved from Needs review is a captured row: a second delivery SHALL NOT queue it again unless it says the payment failed. A clear delivery SHALL remove any Needs review item with the same identity.
2. WHEN a notification from the same app with the same absolute amount and the same normalized title arrives within two minutes of a captured row, THE Capture service SHALL update that row instead of inserting another.
3. WHEN a notification has the same notification key as a captured row but a different created time, THE Capture service SHALL treat it as a different payment, unless criterion 2 matches it.

### Requirement 7: A notification with no amount goes to Needs review

Source: PRD §8.2 acceptance 3. Slice 3.

**User Story:** As the person, I want unclear notifications held for me to check, so that guesses never change my balance.

#### Acceptance Criteria

1. WHEN a selected app posts a notification with no money amount, THE Capture service SHALL add a Needs review item and SHALL NOT write a transaction.
2. THE Balance SHALL be unchanged by any Needs review item.
3. WHEN the person saves a corrected transaction from a Needs review item, THE App SHALL write it with source `notification` and delete the item and its raw text.
4. WHEN the person dismisses a Needs review item, THE App SHALL delete the item and its raw text.
5. THE App SHALL delete Needs review items older than 30 days without writing them to the Ledger.
6. WHEN a notification has no matching provider rule and says the money has not moved (failed, declined, not paid, requested, still to come, or an offer), THE Capture service SHALL add a Needs review item and SHALL NOT write a transaction.
7. WHILE the currency setting is not MYR, WHEN a notification holds an RM amount, THE Capture service SHALL add a Needs review item with no amount filled in and SHALL NOT write a transaction.
8. WHEN a notification holds no RM amount and no direction word, and is an approval prompt or a promotion, THE Capture service SHALL ignore it and SHALL NOT store its text. This is the exception to criterion 1.
9. WHEN a notification asks for approval, or says someone "sent you" money, and no provider rule matches, THE Capture service SHALL add a Needs review item and SHALL NOT write a transaction.
10. WHEN a notification says "You've received RM {amount} from {name}", THE Capture service SHALL write an income titled with the name, even if the title says "Sent".
11. WHEN a notification mentions a security code (TAC, OTP, one-time password, verification, security or authorisation code), THE Capture service SHALL ignore it, whatever else it says: no transaction, no Needs review item, and no stored or logged text. THE App SHALL delete any Needs review item that already holds such text. This overrides every other criterion and provider rule.

### Requirement 8: Turning capture off stops new rows

Source: PRD §8.2 acceptance 4. Slice 3.

**User Story:** As the person, I want to pause capture without losing what it already saved.

#### Acceptance Criteria

1. WHILE capture is off, THE Capture service SHALL NOT write rows or Needs review items for new notifications.
2. WHEN capture is turned off, THE Ledger SHALL keep every row already captured.

### Requirement 9: Airplane mode stops neither capture nor manual entry

Source: PRD §8.2 acceptance 5. Criterion 1 is slice 3; criterion 2 is slice 1.

**User Story:** As the person, I want the App to work the same with the radio off.

#### Acceptance Criteria

1. WHILE airplane mode is on and capture is on, WHEN the phone delivers a selected app's payment notification, THE Capture service SHALL register it as it would online.
2. WHILE airplane mode is on, THE App SHALL accept manual entry and save it to the Ledger.

### Requirement 10: iOS offers no capture

Source: PRD §8.2 acceptance 6. Not built: this project is Android-only (`agents/kiro.md`: "This is a new Android app"). Recorded for traceability; there is no iOS build to verify.

**User Story:** As an iPhone user, I want manual entry and statement import without a capture option that cannot work.

#### Acceptance Criteria

1. WHERE the App is built for iOS, THE Settings SHALL NOT offer notification capture, and manual entry and statement import SHALL still work.

### Requirement 11: A debit/credit CSV produces the right types

Source: PRD §8.3 acceptance 1. Slice 4.

**User Story:** As the person, I want money out recorded as expenses and money in as income, so that an import does not corrupt my totals.

#### Acceptance Criteria

1. WHEN a CSV is mapped with separate debit and credit columns, THE Importer SHALL make a row with a non-zero debit an expense and a row with a non-zero credit income, using the absolute value.
2. WHEN the person confirms the Preview, THE Ledger SHALL store each saved row with the type shown in the Preview.
3. IF a row has non-zero values in both the debit and the credit column, THEN THE Importer SHALL leave it out of the Preview and count it as unreadable.

### Requirement 12: Unchecked rows are never saved

Source: PRD §8.3 acceptance 2. Slice 4.

**User Story:** As the person, I want only the rows I accept to be saved.

#### Acceptance Criteria

1. THE Importer SHALL write nothing to the Ledger until the person confirms the Preview.
2. WHEN the person confirms, THE Importer SHALL write only the rows that are checked.
3. THE Ledger SHALL contain no row for any Preview row that was unchecked at confirm time.
4. WHEN the person discards the import, THE Importer SHALL write nothing.

### Requirement 13: Importing the same file twice adds zero rows

Source: PRD §8.3 acceptance 3. Slice 4.

**User Story:** As the person, I want re-importing a statement to be harmless, so that I never double-count.

#### Acceptance Criteria

1. WHEN every row of a file matches a transaction still in the Ledger, THE Preview SHALL mark every row as a possible duplicate and leave every row unchecked.
2. WHILE no row is checked, THE Preview SHALL keep Save disabled, so the import adds zero rows.
3. THE Importer SHALL still recognise a previously imported row whose title was edited in the earlier Preview, by its source-row hash (Requirement 53.4).
4. WHEN every row is a possible duplicate, THE Preview SHALL show the banner "Everything in this file is already in your ledger."

### Requirement 14: Import works offline

Source: PRD §8.3 acceptance 4. Slices 4 and 5.

**User Story:** As the person, I want to import a statement with no connection.

#### Acceptance Criteria

1. THE Importer SHALL read, parse, check duplicates, and save entirely on the device.
2. WHILE the phone has no network connection, THE CSV and PDF imports SHALL complete exactly as they would online.

### Requirement 15: A PDF with no text layer explains itself

Source: PRD §8.3 acceptance 5. Slice 5.

**User Story:** As the person, I want a clear reason when a scanned statement can't be read, so that I know what to do instead.

#### Acceptance Criteria

1. IF the picked PDF has no text layer, THEN THE Importer SHALL create no records.
2. IF the picked PDF has no text layer, THEN THE App SHALL show "This file has no readable text. It looks like a scan or photo. Export a CSV from your bank, or enter transactions by hand." with Choose another file and Enter by hand buttons.

### Requirement 16: The display name appears on Home

Source: PRD §8.4 acceptance 1. Slice 2.

**User Story:** As the person, I want Home to greet me by the name I choose.

#### Acceptance Criteria

1. WHEN the person sets a display name, THE Home SHALL show it as the greeting on the next visit.
2. THE App SHALL trim the display name before showing it.
3. IF the trimmed display name is blank, THEN THE Home SHALL show "Your money".

### Requirement 17: JPY shows no decimal part

Source: PRD §8.4 acceptance 2. Slice 2 (formatter in slice 1).

**User Story:** As a person using yen, I want amounts without decimals, so that they read the way yen is written.

#### Acceptance Criteria

1. WHILE JPY is the active currency, THE App SHALL show every amount, including amounts already stored, with no decimal part (for example `¥ 1,240`).
2. WHILE JPY is the active currency, THE amount field SHALL NOT accept a decimal separator.
3. THE Ledger SHALL store yen amounts as whole yen in minor units (1 yen = 1 minor unit).
4. WHEN the active currency changes, THE Ledger SHALL keep every stored `amount_minor` unchanged (UI.md §9, option (a)), so `RM 1,240.50` (124050 minor units) shows as `¥ 124,050` after a switch to JPY.

### Requirement 18: Theme changes without a restart

Source: PRD §8.4 acceptance 3. Slice 2.

**User Story:** As the person, I want a theme change to apply at once.

#### Acceptance Criteria

1. THE Settings SHALL offer the themes System, Light, and Dark.
2. WHEN the person picks a theme, THE App SHALL apply it to every screen immediately, without restarting the App.
3. WHILE System is selected, THE App SHALL follow the phone's dark-theme setting.

### Requirement 19: Settings survive a force-quit

Source: PRD §8.4 acceptance 4. Slice 2.

**User Story:** As the person, I want my settings kept, however the App is closed.

#### Acceptance Criteria

1. WHEN the person changes a setting, THE App SHALL save it to the local database at once, with no Save button.
2. WHEN the App is force-quit and reopened, THE Settings SHALL show the last saved display name, start of week, theme, currency, and symbol position.
3. IF a setting fails to save, THEN THE Settings SHALL show "Couldn't save this setting." and return the control to its previous value.
4. THE Settings SHALL store Start of week (Monday or Sunday) for later calendar use, and Start of week SHALL NOT change the month list in v1.

### Requirement 20: No sign-in, sync, or cloud backup

Source: PRD §8.4 acceptance 5. Slice 2.

**User Story:** As the person, I want a budget app that never asks me for an account.

#### Acceptance Criteria

1. THE Settings SHALL NOT offer sign-in, sync, or backup to the cloud.
2. THE App SHALL NOT ask for an email address, password, photo, or phone number.

### Requirement 21: Capture continues after the App is swiped away

Source: PRD §8.4 acceptance 6. Slice 3.

**User Story:** As the person, I want capture to keep working when the App isn't open.

#### Acceptance Criteria

1. WHILE capture is on and the system has not blocked the listener, WHEN a selected app posts a payment notification after the App was swiped away, THE Capture service SHALL register it.

### Requirement 22: Offline changes persist across a kill

Source: PRD §8.5 acceptance 1. Slices 1, 2, and 4; verified end to end after slice 4.

**User Story:** As the person, I want everything I do offline to still be there after the App is killed.

#### Acceptance Criteria

1. WHILE airplane mode is on, WHEN the person adds a transaction, imports a CSV already on the phone, changes the currency, kills the App, and reopens it, THE App SHALL show the added transaction, the imported rows, and the new currency.
2. THE App SHALL need no network connection at any point, first launch included.

### Requirement 23: A notification posted with the radio off is captured

Source: PRD §8.5 acceptance 2. Slice 3.

**User Story:** As the person, I want payments made in airplane mode captured once the phone shows the notification.

#### Acceptance Criteria

1. WHILE the radio is off and capture is on, WHEN the phone delivers a selected app's payment notification, THE Capture service SHALL write a local transaction.

### Requirement 24: No failed-request messages

Source: PRD §8.5 acceptance 3. Slice 1; verified after slice 4.

**User Story:** As the person, I want an App that never tries to reach a server.

#### Acceptance Criteria

1. THE App SHALL contain no code that makes network requests, so no screen or log reports a failed server request during the steps in Requirement 22.
2. THE App SHALL include no analytics, no crash reporter that sends data, and no update check.

### Requirement 25: No network connections

Source: PRD §8.5 acceptance 4. Slice 1; verified after slice 4.

**User Story:** As the person, I want proof that my financial data cannot leave the phone.

#### Acceptance Criteria

1. THE App's merged manifest SHALL NOT request the `INTERNET` or `ACCESS_NETWORK_STATE` permission.
2. THE build SHALL fail if any dependency adds a forbidden permission to the merged manifest.
3. WHEN the App's network traffic is inspected during the steps in Requirement 22, THE inspection SHALL show no connections made by the App.

### Requirement 26: Amount of zero or less is blocked

Source: PRD §12, "Amount is 0 or negative in the manual form". Slice 1.

**User Story:** As the person, I want the form to stop me saving an empty or zero amount.

#### Acceptance Criteria

1. IF the amount is empty or zero when the person taps Save, THEN THE form SHALL write nothing and show "Enter an amount greater than 0" under the field.
2. THE amount field SHALL NOT accept a minus sign, so a negative amount cannot be entered.

### Requirement 27: An amount over 12 digits is blocked

Source: PRD §12, "Very large amount (more than 12 digits in minor units)". Slice 1.

**User Story:** As the person, I want a mistyped huge amount caught before it wrecks my balance.

#### Acceptance Criteria

1. IF the amount is more than 999,999,999,999 minor units when the person taps Save, THEN THE form SHALL write nothing and show "Amount is too large".

### Requirement 28: A statement row with an unparseable date is counted, not shown

Source: PRD §12, "Statement row with an unparseable date". Slices 4 and 5.

**User Story:** As the person, I want rows the App can't date kept out of my ledger, but counted so I know.

#### Acceptance Criteria

1. IF a statement row's date cannot be parsed, THEN THE Importer SHALL leave the row out of the Preview and add one to the unreadable count.
2. THE Preview SHALL show the unreadable count (for example "3 lines unreadable") and SHALL NOT list unreadable rows.

### Requirement 29: A statement row with a zero amount is dropped

Source: PRD §12, "Statement row with zero amount". Slices 4 and 5.

**User Story:** As the person, I want zero-amount lines such as balance carried forward ignored.

#### Acceptance Criteria

1. IF a statement row's amount is zero, including a row whose debit and credit cells are both empty, THEN THE Importer SHALL drop it: it SHALL NOT appear in the Preview, be saved, or be counted as unreadable.

### Requirement 30: Two currencies in one CSV

Source: PRD §12, "Two currencies inside one CSV". Slice 4.

**User Story:** As the person, I want to be told when a file mixes currencies, because the App will not convert them.

#### Acceptance Criteria

1. IF a CSV holds amounts in more than one currency, THEN THE Importer SHALL assign every row the active currency without converting any amount.
2. IF a CSV holds amounts in more than one currency, THEN THE Preview SHALL show "This file has more than one currency. Amounts were not converted; all rows use {symbol}." with the active currency's symbol.

### Requirement 31: Deleting the only transaction

Source: PRD §12, "Delete the only transaction". Slice 1.

**User Story:** As the person, I want the App to return to a clean zero state when I delete my last transaction.

#### Acceptance Criteria

1. WHEN the person deletes the only transaction in the Ledger, THE Summary SHALL show a Balance of zero and THE list SHALL show the empty-month state.

### Requirement 32: A device date change does not move transactions

Source: PRD §12, "Device date changes", and PRD §8.5 Clock; review decision 2026-12-09: follow the phone's clock only, time-zone travel is out of scope. Slice 1.

**User Story:** As the person, I want each transaction to stay in its month, whatever happens to the phone's clock.

#### Acceptance Criteria

1. THE Ledger SHALL store each transaction's time as a UTC instant plus the UTC offset at entry, and SHALL store the local date derived from them.
2. THE Home SHALL group transactions into months by their stored local date.
3. WHEN the phone's date or time changes, THE Ledger SHALL NOT change any stored date, and each transaction SHALL stay in the month of its stored local date.
4. THE App SHALL take the current time and time zone from the phone's clock and SHALL display transaction times in that zone.
5. WHEN the App launches after the phone's date changed, THE Home SHALL open on the month of the new current date.

### Requirement 33: Low storage while saving

Source: PRD §12, "Low storage while saving". Slice 1 (transactions), 2 (settings), 4 (imports).

**User Story:** As the person, I want a failed save to leave my data exactly as it was.

#### Acceptance Criteria

1. IF a transaction save fails because storage is full, THEN THE App SHALL show "Couldn't save. Your phone is out of storage. Nothing was changed." and leave the database as it was before the save.
2. IF a transaction save fails, THEN THE form SHALL keep the draft on screen so the person can retry.
3. IF an import save fails, THEN THE Importer SHALL leave the database as it was before the save and keep the Preview rows and selection (Requirement 54).
4. IF a settings save fails, THEN THE App SHALL leave the stored setting unchanged (Requirement 19.3).

### Requirement 34: A corrupt database is left in place

Source: PRD §12, "Corrupt database on launch". Slice 1.

**User Story:** As the person, I want a damaged data file kept, not silently replaced with an empty ledger.

#### Acceptance Criteria

1. IF the database cannot be opened or fails its integrity check at launch, THEN THE App SHALL show a full-screen blocking error with "Finance Tracker can't open its data.", "Your data file was left untouched. Reinstalling the app will delete it.", and one button, Close app.
2. IF the database is corrupt, THEN THE App SHALL NOT delete, rename, overwrite, or replace the database file.
3. THE corrupt-database screen SHALL NOT offer a "Start fresh" action.
4. IF reading the Ledger fails after a successful launch, THEN THE Home SHALL replace the Summary with "Couldn't load your transactions." and a Try again button, and the bottom navigation SHALL keep working.

### Requirement 35: Notification with no amount

Source: PRD §12, "Notification has no amount". Slice 3.

**User Story:** As the person, I want a notification without an amount held for review.

#### Acceptance Criteria

1. WHEN a selected app's notification contains no amount, THE Capture service SHALL add a Needs review item with the reason "No amount found" and SHALL leave the Balance unchanged.

### Requirement 36: Notification with two amounts

Source: PRD §12, "Notification has two amounts". Slice 3.

**User Story:** As the person, I want a notification with several amounts held so I can pick the right one.

#### Acceptance Criteria

1. WHEN a selected app's notification contains more than one amount, THE Capture service SHALL add a Needs review item with the reason "{n} amounts found" and SHALL leave the Balance unchanged.
2. WHEN the person taps Save… on that item, THE form SHALL offer each amount found as a chip above the amount field.

### Requirement 37: A notification updated by the payment app

Source: PRD §12, "Same payment notification updated by the payment app". Slice 3.

**User Story:** As the person, I want a payment app's edit to its own notification to update the row, not add a second expense.

#### Acceptance Criteria

1. WHEN a payment app updates a notification that already produced a row and keeps its key and created time, THE Capture service SHALL update that row (including its time when the notification was edited) and SHALL NOT add a second transaction.

### Requirement 38: Notification from an app that was not selected

Source: PRD §12, "Notification from an app that was not selected". Slice 3.

**User Story:** As the person, I want only the apps I chose to be read.

#### Acceptance Criteria

1. WHEN an app that is not selected posts a notification, THE Capture service SHALL ignore it: no transaction, no Needs review item, and no stored text.
2. THE Capture service SHALL NOT read the title or text of a notification unless capture is on and its app is selected.
3. WHEN the person taps Allow access or Turn on again, THE App SHALL explain Android's warning and what the App reads, and SHALL open the system settings only after Continue.

### Requirement 39: Notification access revoked

Source: PRD §12, "Notification access revoked in system settings". Slice 3.

**User Story:** As the person, I want to see that capture stopped when I revoke access, and keep what was saved.

#### Acceptance Criteria

1. WHEN notification access is revoked in system settings, THE Capture service SHALL stop writing rows, and THE Ledger SHALL keep every row already saved.
2. WHILE access is revoked, THE Settings SHALL show "Notification access is off, so capture has stopped. Saved transactions are kept." with a Turn on again button, and the Capture switch SHALL show off.

### Requirement 40: Listener not running when the payment happened

Source: PRD §12, "Listener was not running when the payment happened". Slice 3.

**User Story:** As the person, I want to understand that missed notifications are not recovered.

#### Acceptance Criteria

1. THE Capture service SHALL NOT backfill notifications posted while it was not running.
2. THE person SHALL be able to add a missed payment by hand or by importing a statement, with Requirement 53 flagging any row that was already registered.

### Requirement 41: Month list and filter

Source: PRD §8.1 List and Filter; UI.md §3. Slice 1.

**User Story:** As the person, I want the month's transactions in one list I can narrow to income or expenses.

#### Acceptance Criteria

1. THE list SHALL show the selected month's transactions newest first by date and time.
2. Each row SHALL show the title, the date, the category when set, and the amount with `+` for income or `−` for expense and the active currency symbol.
3. Each row SHALL mark imported and captured rows with a small source glyph, and captured rows SHALL show "via {app}"; typed rows SHALL have no glyph.
4. THE Home SHALL offer the filters All, Income, and Expenses, and a filter SHALL change only the list.
5. WHILE a filter is active, THE Summary SHALL keep showing the full month's Income and Expenses.
6. IF the month has rows but none match the filter, THEN THE list SHALL show "No income this month" or "No expenses this month" with a Show all button.
7. WHEN the person taps a row, THE App SHALL open its Transaction detail.

### Requirement 42: Manual entry form

Source: PRD §8.2 manual entry, save behavior, and validation; UI.md §5. Slice 1.

**User Story:** As the person, I want a quick form for cash and anything else the App didn't pick up.

#### Acceptance Criteria

1. THE form SHALL have Type (Expense or Income, default Expense), Amount (required), Title (required), Date and time (required, default now), Category (optional), and Note (optional).
2. THE Add tab and the Home empty-state button SHALL open the form.
3. IF the trimmed title is empty when the person taps Save, THEN THE form SHALL write nothing and show "Enter a title".
4. THE category chips SHALL show only visible categories whose kind matches the type, and WHEN the type changes, THE form SHALL clear a category that no longer matches.
5. WHEN the person taps Cancel or Back with any field filled, THE form SHALL ask "Discard this transaction?"; on confirmation, or when nothing was filled, THE form SHALL clear the draft and show Home.
6. THE Edit form SHALL be the same form titled "Edit transaction", prefilled, with the same validation; WHEN Edit is saved, THE App SHALL return to the detail screen and show "Saved".
7. WHEN a transaction is edited, THE App SHALL NOT change its source.

### Requirement 43: Transaction detail, delete, and origin

Source: PRD §8.1 row actions; PRD §16; UI.md §4. Slice 1.

**User Story:** As the person, I want to see where each transaction came from and correct or remove it.

#### Acceptance Criteria

1. THE detail screen SHALL show the amount, type, title, date and time, category, note, and source.
2. THE detail screen SHALL show the origin as "Typed by hand", "Imported from statement · {file name} · imported {date}", or "Captured from {app} notification · posted {date, time}".
3. WHEN the person taps Delete, THE App SHALL ask "Delete this transaction? Your balance and {month} totals will update." with Cancel and Delete.
4. WHEN the person confirms Delete, THE App SHALL remove the row, show Home on that transaction's month, and show "Transaction deleted".
5. IF the transaction no longer exists, THEN THE detail screen SHALL show "This transaction no longer exists." with a Back to Home button.
6. IF a delete fails, THEN THE App SHALL show "Couldn't delete. Nothing was changed." and stay on the detail screen.
7. WHEN the category is empty, THE detail screen SHALL show "No category" with a Set link to Edit; WHEN the note is empty, THE detail screen SHALL hide the Note row.

### Requirement 44: Categories are seeded and can be renamed or hidden

Source: PRD §8.2 built-in categories; PRD §15 Q3; `agents/kiro.md`; UI.md §6.3. Slice 1 (seed) and slice 2 (screen).

**User Story:** As the person, I want sensible categories from the start and the ability to adjust their names and visibility.

#### Acceptance Criteria

1. WHEN the database is created, THE App SHALL seed the expense categories Food, Transport, Groceries, Housing, Utilities, Health, Entertainment, Shopping, Education, Other, and the income categories Salary, Freelance, Gift, Refund, Interest, Other, in that order.
2. THE Categories screen (Settings › Manage categories) SHALL let the person rename a category and switch its Visible flag, on Expense and Income tabs.
3. IF a rename leaves the name empty, THEN THE Categories screen SHALL show "Name can't be empty" and keep the old name.
4. WHEN a category is hidden, THE form SHALL stop offering it for new choices, rows that already use it SHALL keep it, and editing such a row SHALL keep it selected.
5. THE App SHALL NOT offer creating new categories in v1.

### Requirement 45: Money is exact and formatted by currency

Source: PRD §6 and §8.4; `agents/kiro.md`; UI.md §1 MoneyText. Slices 1 and 2.

**User Story:** As the person, I want amounts stored exactly and shown the way my currency is written.

#### Acceptance Criteria

1. THE Ledger SHALL store every amount as a positive `Long` count of minor units, with the sign coming from the type, and THE App SHALL use no `Float` or `Double` to store, parse, sum, or format amounts.
2. THE App SHALL format amounts with the active currency's symbol, the chosen symbol position, and the currency's decimal places, with digit grouping and the decimal separator following the phone locale.
3. THE App SHALL prefix income with `+`, expenses with `−` (U+2212), and the Balance with `−` only when it is negative.
4. THE formatter SHALL produce `RM 1,240.50` (MYR, English locale), `1.240,50 €` (EUR with symbol after, German locale), `¥ 1,240` (JPY), `+RM 800.00`, `−RM 42.10`, and a negative Balance of `−RM 120.00`.
5. THE amount field SHALL accept digits and at most one decimal separator, stop at the currency's decimal places, show the symbol before or after the field per the symbol position, and convert the input to minor units without floating point.
6. THE Settings SHALL offer symbol position Before or After, defaulting per currency (`RM 10.00`, `10,00 €`), and SHALL show the decimal places (read-only, from the currency) and a formatted preview.

### Requirement 46: Currency picker and currency change

Source: PRD §8.4 currency settings; `agents/kiro.md`; UI.md §6.1 and §9 (option (a)). Slice 2.

**User Story:** As the person, I want to pick my currency and understand that switching never converts amounts.

#### Acceptance Criteria

1. THE currency picker SHALL list MYR, USD, EUR, GBP, SGD, and JPY first, then every active ISO 4217 currency A–Z, each with symbol, code, name, and decimal places, with a search on code or name; IF nothing matches, THEN it SHALL show "No currency matches '{query}'".
2. WHEN the Ledger is empty and the person picks a currency, THE App SHALL apply it immediately with no warning.
3. WHEN the Ledger has rows and the person picks a different currency, THE App SHALL ask "Switch to {code}? Amounts won't be converted. {old} will show as {new}. Only the symbol and format change." with Cancel and Switch, where {old} and {new} format the same stored minor units in the current and the new currency.
4. WHEN the person confirms the switch, THE App SHALL change only the currency code and the symbol position (reset to the new currency's default), and SHALL NOT change any stored amount.
5. THE App SHALL NOT fetch or apply exchange rates.

### Requirement 47: First launch

Source: PRD §8.5 lifecycle; `agents/kiro.md`; UI.md §2. Slice 1.

**User Story:** As a new user, I want the App to be ready with no setup, even in airplane mode.

#### Acceptance Criteria

1. WHEN the App launches for the first time, THE App SHALL create the database in app-private storage, seed the categories, and set the currency from the phone's locale region, using MYR when the region cannot be mapped to a supported currency.
2. WHEN the App launches for the first time, THE App SHALL open Home in its empty state with no onboarding and no sign-in.
3. THE first launch SHALL work with networking disabled.
4. THE App SHALL read the Ledger only from the database file on later launches and SHALL NOT depend on cache files.
5. WHEN the database is created, THE App SHALL default the theme to System, start of week to the locale's first day (Sunday or Monday; Monday otherwise), symbol position to the currency's default, and capture to off.

### Requirement 48: Picking a statement file and file errors

Source: PRD §8.3 supported files; PRD §11; UI.md §5.1. Slices 4 and 5.

**User Story:** As the person, I want to pick a statement without granting file access, and get a clear message when a file can't be used.

#### Acceptance Criteria

1. WHEN the person taps "Import a bank statement" on Add, THE App SHALL open the system file picker for CSV and PDF files without requesting any storage permission.
2. WHILE a file is parsed, THE App SHALL show "Reading {file name}…" with Cancel, and Cancel SHALL stop parsing and write nothing.
3. IF the file is neither CSV nor PDF, THEN THE App SHALL show "Finance Tracker can read CSV files and PDF statements with text."
4. IF a CSV has no header row or no data rows, THEN THE App SHALL show "No transactions found in this file."
5. IF no row of the file can be read, THEN THE App SHALL show "None of the {n} lines could be read."
6. IF the file cannot be opened, THEN THE App SHALL show "Couldn't open this file."
7. Each file error screen SHALL offer Choose another file and Enter by hand.
8. THE Importer SHALL read the file into memory only and SHALL NOT keep a copy after the import ends; only the saved transactions and the batch metadata remain.

### Requirement 49: CSV column detection and mapping

Source: PRD §8.3 CSV expectations; UI.md §5.2. Slice 4.

**User Story:** As the person, I want common bank CSVs to just work, and a simple way to match columns when they don't.

#### Acceptance Criteria

1. THE Importer SHALL recognise common header names for date, description, and amount, including Date, Description, Narration, Amount, Debit, Credit, Withdrawal, and Deposit, ignoring case and surrounding spaces.
2. WHEN a single signed amount column is mapped, THE Importer SHALL make a negative value an expense and a positive value income.
3. IF the column mapping or the date format is ambiguous, THEN THE App SHALL show Match columns before the Preview, with a sample of the file and dropdowns for Date, Description, the amount layout (separate debit/credit or one signed column), the amount column(s), and Date format, prefilled with whatever was detected.
4. WHILE a required field on Match columns is unset, THE Continue button SHALL be disabled.
5. IF the chosen mapping produces no valid rows, THEN Match columns SHALL show "No rows could be read with these columns. Check the date and amount columns."
6. THE Importer SHALL parse amounts at the active currency's decimal places, and IF an amount has more significant decimal digits than the currency allows, THEN THE Importer SHALL count the row as unreadable.

### Requirement 50: Import preview

Source: PRD §8.3 preview; UI.md §5.3. Slice 4.

**User Story:** As the person, I want to check and adjust proposed rows before anything is saved.

#### Acceptance Criteria

1. THE Preview SHALL list each readable row with date, title, type, and amount, under a header showing the selected count, the possible-duplicate count, and the unreadable count.
2. THE Preview SHALL start every row checked except possible duplicates, which SHALL start unchecked with the warning "Possible duplicate of "{title}" on {date}".
3. THE person SHALL be able to toggle any row, use Select all and Select none, and edit a row's type, title, and category in a bottom sheet; the amount and date SHALL be read-only.
4. WHILE no row is checked, THE Save button SHALL read "Select rows to save" and be disabled; otherwise it SHALL read "Save {n} transactions".
5. WHEN the person taps ✕ or Back, THE App SHALL ask "Discard import? Nothing will be saved."

### Requirement 51: Import result

Source: PRD §8.3 result; UI.md §5.4. Slice 4.

**User Story:** As the person, I want a short summary after an import and a quick way to the months it changed.

#### Acceptance Criteria

1. WHEN an import is saved, THE App SHALL show Home on the latest month that received rows, with a sheet "Import complete" stating how many rows were saved and how many were skipped as duplicates.
2. WHERE the file was a PDF and more than 0 lines were unreadable, THE sheet SHALL also state the unreadable line count.
3. THE sheet SHALL show a chip for each month that received rows, with its row count, and WHEN the person taps a chip, THE Home SHALL select that month.
4. THE App SHALL store an import batch record with the file name, imported-at time, rows saved, and rows skipped.

### Requirement 52: PDF statements with a text layer

Source: PRD §8.3 PDF expectations; `agents/kiro.md` slice 5; the Maybank savings statement shared in the review on 2026-12-09 (answers PRD §15 Q4); the Maybank credit card statement reported on 2026-12-11, of which only the two credit rows were imported. Slice 5.

**User Story:** As the person, I want to import the PDF statements my bank sends, through the same review step as CSV.

#### Acceptance Criteria

1. WHEN the person picks a PDF with a text layer, THE Importer SHALL extract its text on the device and propose a row for each transaction line that contains a date and an amount.
2. WHEN the PDF is a Maybank savings-account statement, THE Importer SHALL read each transaction from its entry date (`dd/MM/yy`), description, transaction amount, and statement balance, making an amount that ends in `-` an expense and one that ends in `+` income.
3. WHEN a Maybank transaction's description continues on the following lines or on the next page, THE Importer SHALL attach those lines to that transaction, and SHALL ignore page headers and footers, the beginning and ending balance, and the totals.
4. THE Importer SHALL title a Maybank row with its merchant or counterparty line when it has one, followed by the transfer reference when there is one, and otherwise with the bank's transaction type; the person can still edit the title in the Preview.
5. WHEN a PDF does not match a known bank layout, THE Importer SHALL use the generic line layout.
6. THE Importer SHALL skip and count each line that has a date but no readable amount or direction.
7. THE Importer SHALL send PDF rows through the same Preview, duplicate check, confirm, rollback, and result as CSV rows.
8. WHEN the PDF is a Maybank credit card statement, THE Importer SHALL date each row by its transaction date (not its posting date), with the year from the statement date; SHALL make an amount ending in `CR` income and any other amount an expense; and SHALL title the row with its description minus the trailing country code.

### Requirement 53: Duplicate detection rule

Source: PRD §10 and §8.5 (source row hash); `agents/kiro.md`. Slice 4.

**User Story:** As the person, I want rows I already have flagged, so that a statement does not recreate them.

#### Acceptance Criteria

1. THE Importer SHALL mark a statement row as a possible duplicate of a stored transaction WHEN the calendar dates are the same, the absolute minor-unit amounts are the same, and the normalized titles are the same or, when both normalized titles are at least 8 characters, one contains the other.
2. THE Importer SHALL normalize a title by trimming it, collapsing each run of whitespace to one space, and case-folding it.
3. THE comparison SHALL include manual, imported, and notification transactions.
4. THE Importer SHALL also mark a row as a possible duplicate WHEN its source-row hash equals the hash stored on a transaction saved by an earlier import.
5. THE person SHALL be able to check a possible duplicate and save it.

### Requirement 54: An import is saved all or nothing

Source: PRD §13 (transactional ledger write); `agents/kiro.md` slice 4. Slice 4.

**User Story:** As the person, I want a failed import to leave no partial rows behind.

#### Acceptance Criteria

1. WHEN the person confirms, THE Importer SHALL write the batch record and every checked row in one database transaction.
2. IF any write in the batch fails, THEN THE Importer SHALL roll back the whole batch and show "Import failed. Nothing was saved." with Try again and Cancel.
3. WHEN the person taps Try again, THE Importer SHALL retry with the same rows and selection.

### Requirement 55: Privacy, permissions, backups, and logs

Source: PRD §6, §8.5, and §11; `agents/kiro.md` manifest rule. Slices 1, 4, and 5.

**User Story:** As the person, I want my financial data to stay inside the App on this phone.

#### Acceptance Criteria

1. THE merged manifest SHALL NOT request network, SMS, contacts, location, camera, microphone, storage, or account permissions, SHALL NOT declare a notification listener (until slice 3), and SHALL include no analytics component.
2. THE App SHALL exclude its data from Android cloud backup and device-to-device transfer.
3. THE App SHALL NOT write amounts, titles, notes, notification text, or statement text to logs.
4. THE App SHALL keep the database in app-private storage.
5. WHERE capture exists (slice 3), THE App SHALL request notification access only on Android and only after the person turns capture on.

### Requirement 56: Performance

Source: PRD §13. Slices 1 and 4.

**User Story:** As the person, I want the App to feel instant with years of data.

#### Acceptance Criteria

1. WHEN the App cold-starts with 5,000 transactions on a mid-range phone, THE Summary SHALL be visible in under 2 seconds.
2. WHEN the person switches month with 5,000 transactions stored, THE list and totals SHALL update without visible delay, and the list SHALL be virtualized.
3. WHEN the person imports a 500-row CSV, THE Preview SHALL appear in under 5 seconds on the device.

### Requirement 57: Accessibility and contrast

Source: PRD §13; UI.md §1. Slices 1, 2, and 4.

**User Story:** As a person who uses large text or a screen reader, I want every screen to work for me.

#### Acceptance Criteria

1. Every interactive control SHALL have an accessible name, every icon button SHALL have a content description, and every touch target SHALL be at least 48 dp.
2. All text SHALL use `sp` and scale with the system font size, and at large font sizes the Income and Expenses pair SHALL stack vertically.
3. Amount text SHALL meet a contrast ratio of at least 4.5:1 in light and dark themes, and colour SHALL NOT be the only cue for income or expense.
4. Each transaction row SHALL read as one label, for example "Expense, Grocery, minus RM 42.10, 8 December, Groceries".

### Requirement 58: Password-protected PDF statements

Source: spec review decision on 2026-12-09. Not in UI.md; the screen is defined in design.md. Slice 5.

**User Story:** As the person, I want to open my bank's password-protected PDF statements in the App, so that I don't have to remove the password first.

#### Acceptance Criteria

1. WHEN the picked PDF needs a password to open, THE App SHALL ask for it with a masked password field, an Open button, and a Cancel button.
2. IF the password does not open the file, THEN THE App SHALL show "That password didn't open the file." under the field and let the person try again.
3. WHEN the password opens the file, THE Importer SHALL continue with the same parsing and Preview as for an unprotected PDF.
4. WHEN the person taps Cancel, THE App SHALL return to Add and write nothing.
5. THE App SHALL hold the password in memory only while opening the file, and SHALL NOT store it, log it, or keep it in saved screen state.

### Requirement 59: Maybank notifications come first

Source: PRD §15 Q5, answered in the review on 2026-12-11. Slice 3.

**User Story:** As a Maybank customer, I want Maybank's payment notifications captured first, because Maybank is the bank I use.

#### Acceptance Criteria

1. THE Capture service SHALL ship with a parser for Maybank's notification wording as its first parser set, tested with sample text whose names, amounts, account digits, and references are replaced (design.md, "Slice 3 handoff").
2. THE parser SHALL read amounts written with the RM marker, such as "RM 12.50", and SHALL NOT read account digits (such as "account ending 0000"), references (such as "REF: 123456789Q"), or phone numbers as amounts.
3. WHEN a Maybank notification says "You’ve transferred RM {amount} to {counterparty}", THE Capture service SHALL record it as money out, titled with the counterparty.
4. WHEN the counterparty is the person's own account ("your own account ending {digits}"), THE Capture service SHALL title the row "Own account ending {digits}".

### Requirement 60: PDF statements from any bank are read as a table

Source: the person's request on 2026-12-11 to import any bank's savings or credit card statement; PRD §8.3 PDF expectations. Slice 6.

**User Story:** As the person, I want to import PDF statements from any bank, savings account or credit card, so that I'm not limited to the banks the App already knows.

#### Acceptance Criteria

1. WHEN no bank-specific reader recognises a PDF with a text layer, THE Importer SHALL find the transaction table's heading row from the position of each word on the page, using the column names in Requirement 49.1 plus their Malay equivalents (for example Tarikh, Butiran, Huraian, Keterangan, Debit, Kredit, Pengeluaran, Amaun, and Baki).
2. THE Importer SHALL accept a heading written over two lines or in two languages, such as "Posting Date / Tarikh Pos".
3. THE Importer SHALL split each row into the heading's columns by the position of its words.
4. WHEN a line has description text but no date in the date column, THE Importer SHALL add that text to the row above, including at the top of the next page.
5. WHEN the heading repeats on later pages, THE Importer SHALL continue the same table, and SHALL NOT read the repeated heading, page headers, or page footers as rows.
6. WHEN the table has both a transaction date column and a posting date column, THE Importer SHALL date rows by the transaction date.
7. THE Importer SHALL take the year for dates written without one from the statement date when the file shows one, and otherwise from the latest full date in the file.
8. IF no heading row is found, THEN THE Importer SHALL fall back to the line reader (design.md, `GenericLineLayout`).

### Requirement 61: Money in or out, whatever the bank

Source: request on 2026-12-11; PRD §8.3. Slice 6.

**User Story:** As the person, I want charges, payments, and deposits typed correctly from any bank's statement, so that my totals are right.

#### Acceptance Criteria

1. WHEN the table has separate debit and credit columns (or withdrawal and deposit columns), THE Importer SHALL make debits expenses and credits income.
2. WHEN an amount in a single amount column carries a minus sign, parentheses, or a DR marker, THE Importer SHALL make it an expense.
3. WHEN an amount in a single amount column carries a plus sign or a CR marker, THE Importer SHALL make it income.
4. WHEN only one kind of marker appears in that column, THE Importer SHALL treat unmarked amounts as the opposite kind, so on a card statement where only credits are marked CR, unmarked amounts are charges.
5. WHEN both kinds of marker appear in that column, THE Importer SHALL count each unmarked amount as unreadable.
6. WHEN the amounts carry no markers and the table has a balance column, THE Importer SHALL decide each row from the change in the balance, and SHALL count a row as unreadable when that change doesn't equal its amount.
7. IF none of these rules settles the direction, THEN THE App SHALL ask on Match columns (Requirement 62) and SHALL NOT guess.
8. CSV files SHALL keep the automatic rules in Requirements 11 and 49.2, and Match columns SHALL offer them the same amount layouts as PDFs (Requirement 62.2).

### Requirement 62: Match columns for PDF statements

Source: request on 2026-12-11; PRD §8.3 ("When the mapping is ambiguous, the person assigns columns on a mapping screen before preview"). Slice 6.

**User Story:** As the person, I want to tell the App which column is which when it can't work out a statement, so that an unfamiliar bank still imports.

#### Acceptance Criteria

1. WHEN the Importer can't find a PDF table's date, description, and amount columns, or Requirement 61 can't settle the direction, THE App SHALL open Match columns with a sample of the table, as it does for CSV (Requirement 49.3).
2. THE Match columns screen SHALL offer four amount layouts: separate debit and credit columns; one column with signs or DR/CR markers; one amount column plus a balance column; and one column where amounts are charges unless marked CR.
3. WHEN the person picks the amount-and-balance layout, THE Match columns screen SHALL ask for the balance column.
4. THE Preview SHALL offer Change columns for any file read through its columns (a CSV file, or a PDF read by the table reader), which reopens Match columns with the current choices.
5. WHEN the person has edited rows in the Preview and taps Change columns, THE App SHALL ask "Change columns? Your edits to these rows will be lost." before rebuilding the rows.

### Requirement 63: The App remembers each bank's layout

Source: request on 2026-12-11. Slice 6.

**User Story:** As the person, I want to match a bank's columns only once, so that its next statements import without questions.

#### Acceptance Criteria

1. WHEN the person saves an import after choosing columns on Match columns, THE App SHALL store that statement layout on the phone: the heading's column names, the column chosen for each field, the amount layout, and the date format.
2. WHEN a later file's heading matches a stored layout, THE Importer SHALL apply the stored choices without opening Match columns.
3. WHEN the person changes columns for such a file and saves, THE App SHALL replace the stored layout.
4. THE stored layout SHALL hold no statement content: no amounts, descriptions, names, account numbers, or file names.
5. WHEN the person discards an import, THE App SHALL NOT store or change a layout.
6. THE App SHALL store and apply layouts for CSV files as well as PDFs.

### Requirement 64: The Preview checks the statement's totals

Source: request on 2026-12-11; the totals self-checks used in the Maybank reader tests. Slice 6.

**User Story:** As the person, I want to know before saving whether the rows add up to what the statement says, so that a misread statement doesn't slip into my ledger.

#### Acceptance Criteria

1. WHEN the statement prints its total debits and total credits, THE Preview SHALL compare them with the sums of all parsed rows, checked or not.
2. WHEN the statement prints an opening and a closing balance (or a previous and a new balance on a card statement), THE Preview SHALL compare their difference with the net amount of all parsed rows.
3. IF a comparison doesn't match, THEN THE Preview SHALL show "These rows don't add up to the statement's totals. Check for missing or misread rows." with the size of the difference, and SHALL still allow saving.
4. WHEN every comparison matches, THE Preview SHALL show "Matches the statement's totals."
5. WHEN the statement prints no totals the App can read, THE Preview SHALL show neither message.

### Requirement 65: The order the readers are tried in

Source: request on 2026-12-11; Requirements 52 and 60–63. Slice 6.

**User Story:** As the person, I want the most precise reader used first, with a fallback when it fails, so that every statement gets its best reading.

#### Acceptance Criteria

1. THE Importer SHALL try, in order: the bank-specific readers, a stored layout whose heading matches, the table reader, and the line reader.
2. WHEN a bank-specific reader recognises a file but reads no rows, THE Importer SHALL pass the file to the next reader.
3. THE table reader SHALL keep a 500-row statement's Preview within the 5 seconds of Requirement 56.3.
