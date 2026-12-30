# Requirements Document: Phase 2, money accounts

## Introduction

Phase 2 adds money accounts, transfers, notification-to-account matching, and recurring bills to the offline app built in Phase 1. Requirements continue from Phase 1 at 66, and slices at 7. Phase 1 requirements stay in force unless a requirement here says it changes one.

Sources, in order of authority:

- **D1–D6** and **S**: the settled decisions and smaller gaps in `docs/phases/phase_2_answer.md`.
- **P §n**: `docs/phases/phase_2_prd_money_accounts_auto_deduction.md`. Where a decision differs, the decision wins.
- **C**: a call made while drafting, listed in `docs/phases/phase-2.md`. Change it there and here together.

## Glossary

- **Account**: a money account the person adds.
- **Asset account**: Savings, Current, Cash, or E-wallet.
- **Debt account**: Credit card, BNPL, or Loan. Credit card and BNPL are **revolving**.
- **Balance**: for an asset account, the money available. For a debt account, the **outstanding** amount owed.
- **Anchor**: the balance the person stated for an account, with the instant it was true (`balance_as_of`).
- **Source account**: the account money leaves, or for income, the account it arrives in.
- **Destination account**: the account that receives a transfer or a loan instalment.
- **Unassigned**: a transaction with no account. Phase 1 rows are unassigned.
- **History only**: a transaction side that is recorded but never changes that account's balance.
- **Active account**: an account that is not archived.

## Traceability

| Req | Source | Slice |
|---|---|---|
| 66–69 | P §3.1, §3.2; D6; S account numbers | 7 |
| 70–71 | P §3.7; D4 | 7 |
| 72 | D4, D5 | 7 |
| 73 | S deleting accounts | 7 |
| 74–76 | P §3.4; D2 | 8 |
| 77 | P §3.8; D4 | 8 |
| 78–81 | D3 | 8 |
| 82–85 | P §3.3; D1, D5 | 9 |
| 86 | P §3.6 | 9 |
| 87–88 | D1, D2 | 9 |
| 89–91 | P §3.5 | 10 |
| 92 | P §5; S recurring bills and duplicates | 10 |
| 93 | P §3.5 | 10 |
| 94–95 | P §3.2, §3.5; S permissions | 10 |
| 96 | `docs/architecture.md` rules; C | 7–10 |

## Slice 7: accounts, anchored balances, Adjust Balance

### Requirement 66: Add and edit accounts

**User Story:** As the person, I want to record my accounts, so that I can see what I have and owe in one place.

1. THE App SHALL let the person add an account with a name (required), a type (required: Savings, Current, Cash, E-wallet, Credit card, Loan, BNPL), and a bank or provider (required, from a list or typed).
2. THE App SHALL let the person add optional notification aliases: keywords, and installed apps picked from a list.
3. WHEN the person adds an asset account, THE App SHALL require its current balance, which MAY be zero or negative.
4. THE App SHALL store the stated balance as the anchor, with the time of saving as `balance_as_of`, and SHALL NOT write a transaction for it.
5. THE edit form SHALL NOT change the balance. Adjust Balance is the only way to change it.
6. THE edit form SHALL limit the account type as follows, and THE App SHALL enforce the same limit when it saves:
   - WHILE the account has transactions, the type SHALL stay in its family (asset, revolving, or loan).
   - WHILE the account has no transactions and its stored balance is not zero, the type MAY change only on the same side: asset to asset, or revolving and loan with each other. Moving between money you have and money you owe is not allowed.
   - WHILE the account has no transactions and its stored balance is zero, the type MAY change to any type.
   WHEN the choice is limited, THE edit form SHALL offer only the allowed types and SHALL say why: with transactions, "Account type can't switch between asset, credit, and loan while transactions exist."; otherwise, "To switch between money you have and money you owe, delete this account and add it again."
7. All accounts SHALL use the active currency. WHEN the person changes the currency and there are ledger rows or any account (archived ones included), THE App SHALL ask for confirmation first, and SHALL NOT convert any amount. WHEN only accounts exist, THE example amount in the confirmation SHALL come from an account balance.

### Requirement 67: Only the last four digits are stored

**User Story:** As a privacy-conscious person, I want the app to hold no full account numbers.

1. THE account form SHALL accept an optional account or card number of exactly four digits, labelled "Last 4 digits".
2. THE App SHALL NOT store, display, or log a full account or card number. THE App SHALL refuse an account name, bank or provider, or keyword alias that contains 8 or more digits in a run, where a single space, non-breaking space, hyphen, or dot between two digits does not break the run, with the message "Don't enter a full account or card number. Use Last 4 digits." The add and the edit SHALL both refuse it, the form SHALL show the message on the field, and a keyword SHALL be refused when the person adds it. App aliases are package names and SHALL NOT be checked.
3. THE App SHALL show the digits as `**** 1234`.

### Requirement 68: Revolving credit

**User Story:** As a card or BNPL user, I want to see how much credit I have left.

1. WHEN the type is Credit card or BNPL, THE App SHALL require a credit limit above zero and either the outstanding amount or the available credit.
2. THE App SHALL compute available credit as credit limit minus outstanding, and utilization as outstanding over limit, rounded to a whole percent and never shown below 0%.
3. THE account card SHALL show "Used: {outstanding} / {limit} ({percent}%)" with a progress bar.
4. THE form SHALL offer an optional Statement date, chosen with a date picker, and an optional payment due day (1–31). A day past the end of a month means its last day.
5. THE App SHALL treat the Statement date as repeating monthly on the same day of month, and SHALL show the next one on the account. A statement date does not change any balance.

### Requirement 69: Loans

**User Story:** As a borrower, I want to see how much of my loan is paid off.

1. WHEN the type is Loan, THE App SHALL require the outstanding amount and SHALL offer an optional original principal, Statement date (as in 68.4 and 68.5), and payment due day.
2. THE App SHALL NOT show a credit limit or available credit for a loan.
3. WHERE the original principal is set, THE App SHALL show "Paid off {percent}%" as (principal − outstanding) ÷ principal, rounded down and limited to 0–100.

### Requirement 70: Balances are computed from the anchor

**User Story:** As the person, I want balances that follow my transactions, so that edits and deletions stay correct.

1. THE App SHALL compute each balance from the anchor plus the transactions after it, skipping history-only sides, and SHALL NOT store a running balance. A transaction is after the anchor when its `occurred_at` is later than `balance_as_of`. A statement row has no time of day, so it is after the anchor when its date is on or after the anchor date.
2. For an asset account: balance = anchor + money in − money out.
3. For a debt account: outstanding = anchor + money out − money in.
4. WHEN a transaction after the anchor is added, edited, reassigned, or deleted, THE shown balance SHALL reflect it.
5. A transaction that is not after the anchor SHALL NOT change the balance.
6. All arithmetic SHALL use integer minor units.

### Requirement 71: Adjust Balance

**User Story:** As the person, I want to correct a balance when something was missed.

1. THE account detail SHALL offer Adjust Balance. It takes the real balance for an asset account, outstanding or available credit for a revolving account, and outstanding for a loan.
2. WHEN confirmed, THE App SHALL set the anchor to the entered value and `balance_as_of` to now, kept to the start of the current minute less one millisecond (design.md, "Balance math").
3. WHERE the entered value differs from the computed one, THE App SHALL write one "Balance Adjustment" entry for the difference, dated at the new anchor, in the same database transaction.
4. Balance Adjustment entries SHALL NOT count in monthly Income, Expenses, or the cashflow balance, and SHALL NOT have a category.
5. A Balance Adjustment entry SHALL be read-only. Deleting it SHALL NOT change any balance.
6. Right after Adjust Balance, the account SHALL show the entered value. Every row already on the account that would still count against the new anchor (a manual or captured row dated in the current minute or later, a statement row dated on or after the new anchor date) SHALL become history only on that account's side, in the same database transaction. Rows on another account's side SHALL NOT be touched. **(C)**

### Requirement 72: Assigning transactions to accounts

**User Story:** As the person, I want to say which account a transaction used.

1. THE transaction form, including Save… from Needs review, SHALL offer an optional Account field listing active accounts.
2. THE detail screen SHALL let the person assign, change, or clear the account.
3. Existing transactions SHALL stay unassigned after the upgrade, shown as "Unassigned". THE App SHALL NOT assign them on its own.
4. Assigning a transaction dated before the account's anchor SHALL NOT change its balance, and THE App SHALL say so.

### Requirement 73: Archive and delete

**User Story:** As the person, I want to retire an account without losing its history.

1. WHEN the person deletes an account that has no transactions, THE App SHALL delete it after confirmation.
2. WHEN the account has transactions, THE App SHALL offer Archive (the default) and "Delete and unassign transactions".
3. An archived account SHALL keep its transactions, SHALL be left out of pickers, matching, and net worth, and MAY be restored.
4. BEFORE archiving or deleting an account with a non-zero balance, THE App SHALL show that balance and say it leaves the net worth totals.
5. WHEN "Delete and unassign" is confirmed, THE App SHALL clear the account from its transactions, delete its Balance Adjustment entries and aliases, and pause its recurring bills, in one database transaction. **(C)**

## Slice 8: transfers, statement import, net worth

### Requirement 74: Transfers

**User Story:** As the person, I want money moved between my accounts not to look like spending.

1. THE App SHALL support the type Transfer beside Expense and Income.
2. A transfer entered by hand SHALL need two different active accounts.
3. A transfer made by capture or import MAY have one side unassigned, and SHALL have at least one side set. **(D1, D3)**
4. A transfer SHALL lower an asset source or raise a debt source, and SHALL raise an asset destination or lower a debt destination.
5. A transfer SHALL have no category.
6. A repayment into a Loan account SHALL be an Expense with that loan as destination, so it counts as spending and lowers the loan's outstanding amount.

### Requirement 75: Convert to Transfer and back

1. THE detail screen of any Income or Expense SHALL offer "Convert to Transfer" WHILE at least one account exists.
2. WHEN converting, THE App SHALL ask for the other account.
3. WHEN that account holds an opposite transaction of the same amount within one day, THE App SHALL offer to merge the two into one transfer, so nothing is counted twice. **(C)**
4. THE detail screen of a transfer SHALL offer "Split transfer", which restores an Expense on the source and an Income on the destination. **(C)**

### Requirement 76: Reports leave out transfers and adjustments

1. Monthly Income and Expenses SHALL count all assigned and unassigned transactions except transfers and Balance Adjustments.
2. THE Income and Expenses filters SHALL NOT list transfers or adjustments. The unfiltered list SHALL, with a neutral style and no sign for transfers.

Changes Requirement 1.3.

### Requirement 77: Home headline and net worth

1. WHILE no account exists, THE Summary SHALL show the all-time cashflow balance as in Phase 1, leaving out transfers and adjustments.
2. WHILE at least one account exists, THE Summary headline SHALL be Net Balance, with Total Liquid Cash and Total Debt under it.
3. Total Liquid Cash SHALL be the sum of active asset balances. Total Debt SHALL be the sum of active outstanding amounts. Net Balance SHALL be Liquid Cash minus Debt.
4. Changing month SHALL NOT change these three figures.
5. Monthly Income and Expenses SHALL stay on Home.

Changes Requirement 1.2.

### Requirement 78: Statement import targets an account

1. WHILE at least one active account exists, THE Importer SHALL require a target account before the Preview can be saved.
2. THE Importer SHALL preselect an account WHEN a long account number in the statement ends with the last 4 digits of exactly one active account. It SHALL NOT store the number read from the file.
3. WHILE no account exists, THE Importer SHALL work as in Phase 1.

### Requirement 79: Imported rows and balances

1. A row dated before the target's `balance_as_of` date SHALL be imported as history only, and the Preview SHALL label it so.
2. A row dated on the anchor date SHALL be treated as not yet in the stated balance.
3. THE Preview SHALL offer a "History only" switch, off by default, for the whole import and for each row on or after the anchor date.
4. A row dated on or after the anchor date SHALL change the balance unless History only is on.
5. THE Preview SHALL show the target's balance before and after saving.

### Requirement 80: Card repayments in a statement

1. WHEN the target is a Credit card and a credit row contains `PAYMENT`, `THANK YOU`, `IBG`, or `DUITNOW`, THE Preview SHALL tag it as Transfer instead of Income, and the person MAY change it.
2. WHEN an unpaired expense of the same amount on an asset account lies within three days of that row, THE Preview SHALL offer to link it as the source. Linking SHALL turn that expense into the transfer and SHALL NOT add a second row. **(C)**
3. Tagging SHALL NOT change the row's source hash, so importing the file again still finds it.

### Requirement 81: Duplicate flags for account imports

THE Importer SHALL flag a row as a possible duplicate, unchecked, when any of these holds. Each stored transaction SHALL explain at most one row.

1. The Phase 1 rule (Requirement 53) matches a transaction on the target account or an unassigned one.
2. A captured transaction on the target account has the same amount, direction, and date, whatever its title. **(C)**
3. A transfer touching the target account has the same amount and direction within one day.

Changes Requirement 53.

## Slice 9: notification matching and transfer pairing

### Requirement 82: Candidate accounts

1. WHILE no active account exists, capture SHALL behave as in Phase 1.
2. THE Capture service SHALL first limit candidates to active accounts linked to the notification's source app. WHERE none is linked, all active accounts are candidates. **(C)**
3. Matching SHALL run on the phone and SHALL NOT log amounts, digits, or text.
4. THE Capture service SHALL NOT read the App's own notifications.

### Requirement 83: Tier 1, last four digits

1. THE parser SHALL read four-digit account references such as `ending 1234`, `ending in 1234`, `****1234`, and `x1234`, with the words that govern them.
2. Digits governed by `from`, `charged to`, or a bare `card ending` SHALL name the source account.
3. Digits governed by `to`, `into`, or `credited to` SHALL name the destination. `charged to` is a source.
4. THE App SHALL NOT deduct from an account named as destination.
5. For income, the account named as destination is the one that receives it.
6. WHEN the digits of an outgoing payment match no candidate, THE parser SHALL treat them as someone else's and continue.
7. WHEN more than one candidate has the same digits, THE App SHALL use the bank or provider to choose, and otherwise leave that side unassigned.
8. WHEN a transfer notification shows only destination digits and more than one account is linked to that bank, THE App SHALL leave the source unassigned.

### Requirement 84: Tier 2, name, provider, or alias

1. WHERE Tier 1 finds no source, THE App SHALL match candidates by name, provider, or alias as whole words in the app name, title, and text.
2. WHEN exactly one account matches, or exactly one is linked to the source app and no digits contradict it, THE App SHALL assign it.
3. WHEN more than one matches, THE App SHALL prefer the one whose alias matches, and otherwise leave the row unassigned. There is no "primary account". **(C)**

### Requirement 85: Tier 3 and the Unassigned filter

1. WHEN nothing matches, THE App SHALL record the transaction with no account and SHALL NOT change any balance.
2. Unassigned transactions SHALL count in monthly totals.
3. THE Home filter SHALL gain "Unassigned", listing the selected month's transactions with a missing account.
4. THE filter SHALL show a count of unassigned transactions in that month, leaving out those created before the first account.
5. Needs review SHALL stay as in Phase 1: unclear notifications held outside the Ledger.

### Requirement 86: Assigning and learning

1. THE person SHALL be able to assign an unassigned row to an account, or convert it to a transfer, from the Unassigned list.
2. WHEN the row was captured, THE assignment sheet SHALL offer "Always use this account for {app}".
3. WHEN that is on, THE App SHALL link the source app to the account. It SHALL NOT keep notification text to learn from. **(C)**
4. WHEN the app is already linked to another account, THE App SHALL say that both will then need digits or an alias to be told apart.

### Requirement 87: Transfer wording

1. WHEN a notification says the money went to the person's own account, THE App SHALL record a Transfer with the destination from the digits, unassigned where they match nothing.
2. WHEN a credit notification arrives for an account that is already the destination of a transfer of the same amount within 15 minutes, THE App SHALL attach it to that transfer and SHALL NOT add an income.

Changes Requirement 59 while at least one account exists.

### Requirement 88: Automatic transfer pairing

1. WHEN a captured transaction arrives, THE App SHALL look for one captured transaction of the opposite direction and the exact same amount, on a different account, within 15 minutes either way. Both sides must be assigned. Arrival order does not matter. **(D2, C)**
2. WHEN either notification contains `top up`, `top-up`, `topup`, `reload`, `DuitNow`, `transfer`, `transferred`, `TNG`, or `payment` as a whole word, THE App SHALL merge the two into one Transfer.
3. Otherwise, THE App SHALL keep both and suggest the merge on the newer row, with Merge and Not a transfer.
4. WHEN more than one transaction qualifies, THE App SHALL suggest and SHALL NOT merge.
5. A merged transfer SHALL remember both notification identities, so a later delivery of either changes nothing.
6. A transaction that is already a transfer, is linked to a bill, or was split by hand SHALL NOT be paired again.

## Slice 10: recurring bills

### Requirement 89: Recurring bill fields

1. THE App SHALL let the person create, edit, pause, resume, and delete recurring bills.
2. A bill SHALL have: title; Fixed or Variable amount and value; frequency; next due date (today or later); paying account (asset or revolving); category; mode (Auto-Log or Manual Confirm); and optionally an end date or number of cycles, a reminder of 1–3 days before, and a loan account it repays.
3. Frequencies SHALL be daily, weekly, every two weeks, monthly, yearly, and every N days, weeks, months, or years.
4. THE App SHALL add the expense categories Subscriptions and Insurance.

### Requirement 90: Schedule

1. A monthly or yearly bill SHALL keep its day of month. In a shorter month it falls on the last day, and returns to its day afterwards.
2. THE next due date SHALL advance after a cycle is paid or skipped.
3. THE bill SHALL stop after its end date or last cycle.
4. THE person SHALL be able to skip one cycle, or mark an upcoming one paid early, which writes the transaction dated now.
5. A paused bill SHALL write nothing and send nothing. Resuming SHALL NOT fill in the cycles it missed.

### Requirement 91: Auto-Log and Manual Confirm

1. WHEN an Auto-Log bill is due, THE App SHALL write one expense on the paying account, dated the due date, and mark the cycle "Logged, not yet confirmed".
2. WHEN a Manual Confirm bill is due, THE App SHALL write nothing until the person confirms, and SHALL let them edit the amount.
3. Each cycle SHALL be written at most once, however often the work runs.
4. WHEN the App has not run for some time, THE next run SHALL write the missed Auto-Log cycles with their own due dates.
5. A bill that repays a loan SHALL name that loan as the destination (Requirement 74.6).

### Requirement 92: Matching payments to bills

1. A payment matches a bill cycle that is due or logged-but-unconfirmed when it is an expense on the paying account, within three days of the due date, and its amount is exact for a Fixed bill or within 10% for a Variable one.
2. WHEN a captured notification matches, THE App SHALL NOT add a second row. It SHALL link the notification to the cycle's transaction (or write it, for Manual Confirm), take the notification's amount and time, and mark the cycle Paid.
3. WHEN more than one cycle matches, THE App SHALL take the nearest due date. On a tie it SHALL link none and flag the row.
4. WHEN a payment could repeat a cycle that is already Paid, THE App SHALL record it, flag it "Possible duplicate", and SHALL NOT merge or delete it.
5. THE flag SHALL offer "Delete this one" and "Keep both".
6. THE Importer SHALL flag a statement row that matches a logged, unconfirmed cycle, unchecked, and saving the import SHALL mark that cycle Paid. **(C)**

### Requirement 93: Upcoming bills

1. THE App SHALL list bills due in the next 7 days, including overdue unconfirmed ones, and show them on Home.
2. THE list SHALL show the total monthly commitment of active bills: each bill's yearly cost (daily × 365, weekly × 52, two-weekly × 26, monthly × 12, yearly × 1, divided by N for every-N) divided by 12, rounded half up per bill, in minor units.

### Requirement 94: Reminders

1. THE App SHALL send a local notification before a bill's due date, as many days ahead as the bill says.
2. THE App SHALL send a local notification before a debt account's payment due day, 3 days ahead by default, adjustable or off.
3. THE App SHALL ask for notification permission only when the person first turns a reminder on. IF refused, THEN bills SHALL still work and the screen SHALL say reminders are off.
4. THE notification SHALL hide amounts on a locked screen.
5. A reminder MAY arrive later than the hour it was due: background work is not exact.

### Requirement 95: Background work and permissions

1. THE App SHALL run bills and reminders with WorkManager once a day, and again when the App opens. It SHALL NOT use exact alarms.
2. THE merged manifest SHALL add only `POST_NOTIFICATIONS`, `WAKE_LOCK`, and `RECEIVE_BOOT_COMPLETED`, and SHALL keep `INTERNET`, `ACCESS_NETWORK_STATE`, and `FOREGROUND_SERVICE` out.
3. `verifyManifestPermissions` SHALL fail the build on any other permission.
4. IF the database is not healthy, THEN background work SHALL write nothing.
5. Background work SHALL still run after the phone restarts.

Changes Requirement 55.1.

## All slices

### Requirement 96: Existing data is kept

1. Each schema change SHALL be a new Room version with a migration, an exported schema, and a test that an older database keeps every row.
2. After the upgrade, with no account added, every Phase 1 figure SHALL be unchanged.
3. Account names, digits, aliases, and bill titles SHALL NOT appear in logs.
4. A change that writes more than one row SHALL be one database transaction.
