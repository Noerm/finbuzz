# Phase 2: Money accounts, transfers, matching, and recurring bills

| | |
|---|---|
| Status | **In progress.** Spec drafted 2026-12-31. Slice 7 complete; slices 8 to 10 not started |
| Spec folder | [`.kiro/specs/phase-2-money-accounts/`](../../.kiro/specs/phase-2-money-accounts/) |
| Requirements | 66–96 |
| Slices | 7–10 |
| Database version | 3 to 6 (a migration and an exported schema file for each step) |
| Sources | [Phase 2 PRD](phase_2_prd_money_accounts_auto_deduction.md) and [settled decisions](phase_2_answer.md) |

## Goal

A person can keep their bank accounts, e-wallets, cash, cards, BNPL, and loans in the app, see what they have and owe, have notifications land on the right account, and keep track of recurring bills, all still offline.

## In scope

- Accounts with balances computed from a stated anchor, Adjust Balance, archive
- Transfers, and a net worth summary on Home
- Statement import into a chosen account
- Matching notifications to accounts, pairing transfers, an Unassigned filter
- Recurring bills with Auto-Log, Manual Confirm, and reminders

## Out of scope

- Full account or card numbers, and therefore encrypting them
- Exact-time alarms
- Interest calculation, and more than one currency
- Matching Maybank REF numbers, more payment apps' wording, release signing, iOS

## Rules this phase changes

| Phase 1 rule | Replaced by |
|---|---|
| Requirement 1.2: Home shows the all-time balance | Requirement 77: Net Balance once an account exists |
| Requirement 1.3: Income and Expenses count the month's transactions | Requirement 76: except transfers and adjustments |
| Requirement 53: duplicate rule | Requirement 81, for imports into an account |
| Requirement 55.1: manifest permissions | Requirement 95 |
| Requirement 59: own-account transfer is an expense | Requirement 87, once an account exists |
| Phase 1 design: WorkManager not used | Used for bills and reminders |

The Phase 2 PRD also differs from the decisions. The decisions win:

| Phase 2 PRD | Built as |
|---|---|
| §3.1 full or last digits, with a masking toggle; §5 encryption | Last 4 digits only, no toggle |
| §3.2 credit limit for loans | Loans show outstanding and paid off |
| §3.3 and §3.6: Tier 3 goes to "Needs Review" | Recorded in the ledger as Unassigned; Needs review stays for unclear notifications |
| §3.4 a transfer needs both accounts | One side may be unassigned when captured or imported |
| §5 window of ±2 days | ±3 days |
| §5 fall back to a primary account | No primary account |

## Slices

| Slice | What it adds | Requirements | Tasks |
|---|---|---|---|
| 7 (M1) | Accounts, anchored balances, loan and revolving fields, Adjust Balance | 66–73 | 7.0–7.8 |
| 8 (M2) | Transfers, import into an account, net worth | 74–81 | 8.1–8.7 |
| 9 (M3) | Directional matching, pairing, Unassigned filter | 82–88 | 9.0–9.7 |
| 10 (M4) | Recurring bills, duplicate handling, reminders | 89–95 | 10.1–10.8 |

Requirement 96 applies to every slice. Kiro builds the data and logic, and Antigravity (agy) builds the screens: see [`agents/kiro-phase-2.md`](../../agents/kiro-phase-2.md) and [`agents/antigravity-phase-2.md`](../../agents/antigravity-phase-2.md).

## Decisions needed before building

| Question | Answer | Date |
|---|---|---|
| Do loan instalments count as monthly spending? | Yes. They count, and lower the loan. (74.6) | 2026-12-31 |
| Add "Subscriptions" and "Insurance" categories? | Yes, both. (89.4) | 2026-12-31 |
| Is a statement row dated the same day the balance was stated already in that balance? | No. It counts, with a History only switch to leave it out. (79.2) | 2026-12-31 |
| Where does the statement date go? | A date field on card, BNPL, and loan accounts, repeating monthly. (68.4, 68.5, 69.1) | 2026-12-31 |

## Calls made in drafting

These fill gaps the decisions did not cover. Change any that is wrong.

| Call | Requirement |
|---|---|
| Adjust Balance marks same-day statement rows already on the account as history only, so the balance shows what was entered | 71.6 |
| Delete-and-unassign also removes that account's adjustment entries and pauses its bills | 73.5 |
| Converting to a transfer offers to merge the matching opposite row; a transfer can be split again | 75 |
| Linking a card repayment turns the bank expense into the transfer | 80.2 |
| An imported row is flagged if a captured row on that account has the same amount and date, even with another title | 81.2 |
| With no account linked to the app, every account is a candidate | 82.2 |
| "Remember" links the app to the account, not a keyword, because notification text is not kept | 86.3 |
| Pairing works whichever side arrives first; `transferred`, `top-up`, and `topup` count as keywords | 88 |
| A statement row matching an auto-logged bill is flagged, and saving marks the bill paid | 92.6 |
| An auto-logged bill still counts as pending until a notification or statement confirms it, so the two are linked rather than doubled | 92.2 |
| Payment due stays a day of month (1–31), and reminders are timed from it | 68.4, 94.2 |
| The bottom bar gains an Accounts tab | design.md |

## Done when

- Every task in the phase's `tasks.md` is ticked.
- The checks in `docs/architecture.md` pass, and the device tests pass on the test emulator.
- The PRD section, `UI.md` change log, this page, and `ROADMAP.md` are updated.
- The commit is tagged `phase-2`.

## Known limits expected

- `payment` and `TNG` are transfer keywords, so an unrelated payment and receipt of the same amount within 15 minutes on two accounts will be merged. Split transfer undoes it.
- Loan balances drift as interest accrues. Adjust Balance corrects them.
- Balances are only as good as the notifications and statements that arrive.
- Reminders and Auto-Log run when Android allows, not at an exact time.
- Adding the first account changes the Home headline to Net Balance, which leaves out money in no account.
