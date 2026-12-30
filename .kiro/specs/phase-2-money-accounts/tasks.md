# Implementation Plan: Phase 2

Four slices, one per milestone, each usable on its own. Every task has one owner: **[Kiro]** for data and logic, **[agy]** for screens (Antigravity). The briefs are `agents/kiro-phase-2.md` and `agents/antigravity-phase-2.md`. One task per commit, tests written first.

Within a slice, Kiro's tasks come first, and are merged into `main` before agy writes that slice's screens. The checkpoint comes last. Task 7.0 can run alongside Kiro. Branches, merge order, and the handoff format are in `agents/phase-2-handoff.md`.

- [ ] 7. Slice 7 (M1): accounts, anchored balances, Adjust Balance
  - [x] 7.0 **[agy]** Screen plan for every Phase 2 screen and state, saved in `UI.md` after the person approves it. _Requirements: 66–95_
  - [x] 7.1 **[Kiro]** Add a "Phase 2" section to `PRD.md` §14 with the behaviour and acceptance lines, leaving Phase 1 text alone. _Convention, `docs/README.md`_
  - [x] 7.2 **[Kiro]** Schema 4: `accounts`, `account_matchers`, the five account columns, `3 → 4` migration test. _Requirements: 96.1, 96.2_
  - [x] 7.3 **[Kiro]** Balance math in `account/`, pure Kotlin, with the aggregate query. _Requirements: 70_
  - [x] 7.4a **[Kiro]** `AccountRepository`, including revolving and loan fields, and `accountId` on `TransactionDraft` with a null default. _Requirements: 66–69, 72_
  - [x] 7.5a **[Kiro]** Adjust Balance, atomic; adjustments left out of totals and the cashflow balance. _Requirements: 71_
  - [x] 7.7a **[Kiro]** Archive, restore, delete, and delete-and-unassign. _Requirements: 73_
  - [x] 7.4b **[agy]** Accounts tab, list, detail, and add and edit form with the statement date picker. _Requirements: 66–69_
  - [x] 7.5b **[agy]** Adjust Balance dialog and the read-only adjustment entry. _Requirements: 71_
  - [x] 7.6 **[agy]** Account field on the form, Save… from Needs review, and detail. _Requirements: 72_
  - [x] 7.7b **[agy]** Archive and delete dialogs. _Requirements: 73_
  - [x] 7.8 **[Kiro]** Checkpoint: slice 7.
    - Still open until later slices: pausing recurring bills (73.5, slice 10), and keeping archived accounts out of net worth and matching (73.3, slices 8 and 9).
    - For slice 8: unassigning on delete must not leave a transfer with both sides empty (74.3).

- [ ] 8. Slice 8 (M2): transfers, statement import, net worth
  - [ ] 8.1 **[Kiro]** Add `TxType.TRANSFER` and audit every use of `TxType`, `ui/` included. _Requirements: 74, 76_
  - [ ] 8.2a **[Kiro]** Transfer and loan instalment writes, convert with merge, split. _Requirements: 74, 75_
  - [ ] 8.3a **[Kiro]** Net worth figures and the Phase 2 totals queries. _Requirements: 76, 77_
  - [ ] 8.4a **[Kiro]** Import planning for a target account: preselection, history only, balance before and after. _Requirements: 78, 79_
  - [ ] 8.5a **[Kiro]** Card repayment tagging and linking. _Requirements: 80_
  - [ ] 8.6 **[Kiro]** Account-aware duplicate flags. _Requirements: 81_
  - [ ] 8.2b **[agy]** Transfer in the form and lists, Convert to Transfer, merge offer, Split. _Requirements: 74, 75, 76.2_
  - [ ] 8.3b **[agy]** Home headline and net worth summary. _Requirements: 77_
  - [ ] 8.4b **[agy]** Import preview: target account, History only, balance before and after. _Requirements: 78, 79_
  - [ ] 8.5b **[agy]** Repayment tag and link offer in the preview. _Requirements: 80_
  - [ ] 8.7 **[Kiro]** Checkpoint: slice 8. Note the changes under Requirements 1 and 53 in the Phase 1 spec.

- [ ] 9. Slice 9 (M3): matching, pairing, Unassigned
  - [ ] 9.0 **[Kiro]** Before changing capture: read the Phase 1 parser, processor, and Needs review, and add regression tests for what the existing tests miss. They pass on the unchanged code and are committed alone. _Requirements: 82.1; Phase 1 Requirements 5–9, 35–40, 59_
  - [ ] 9.1 **[Kiro]** Schema 5 and migration test. _Requirements: 96.1_
  - [ ] 9.2 **[Kiro]** `AccountRefParser` with a table of invented notifications. _Requirements: 83_
  - [ ] 9.3 **[Kiro]** `AccountMatcher`, tiers 1–3, wired into `CaptureProcessor`. _Requirements: 82, 84, 85.1, 85.2_
  - [ ] 9.4 **[Kiro]** Own-account transfers and late credit notifications. _Requirements: 87_
  - [ ] 9.5a **[Kiro]** Pairing, suggestions, and repeat delivery of merged rows. _Requirements: 88_
  - [ ] 9.6a **[Kiro]** Unassigned queries and counts, assignment, and app linking. _Requirements: 85.3, 85.4, 86_
  - [ ] 9.5b **[agy]** Merge suggestion with Merge and Not a transfer. _Requirements: 88.3_
  - [ ] 9.6b **[agy]** Unassigned filter and assignment sheet. _Requirements: 85.3, 85.4, 86_
  - [ ] 9.7 **[Kiro]** Checkpoint: slice 9. Note the change under Requirement 59.

- [ ] 10. Slice 10 (M4): recurring bills
  - [ ] 10.1 **[Kiro]** Add WorkManager, strip and allow permissions, and prove a job runs on the emulator before and after reboot. Stop and ask if it crashes. _Requirements: 95_
  - [ ] 10.2 **[Kiro]** Schema 6, the Subscriptions and Insurance categories, migration test. _Requirements: 89.4, 96.1_
  - [ ] 10.3 **[Kiro]** Schedule in `recurring/`: frequencies, month ends, end and cycles, pause, skip, commitment total. _Requirements: 90, 93.2_
  - [ ] 10.5 **[Kiro]** `RecurringRepository` and the daily worker: Auto-Log and Manual Confirm, safe to repeat. _Requirements: 89, 91, 95.1, 95.4, 95.5_
  - [ ] 10.6a **[Kiro]** Bill matching from capture and import, and duplicate flags. _Requirements: 92_
  - [ ] 10.7a **[Kiro]** Bill and card reminder notifications. _Requirements: 94.1, 94.2, 94.4_
  - [ ] 10.4 **[agy]** Bill screens, the Home card, and icons for the two new categories. _Requirements: 89, 90.4, 91.2, 93_
  - [ ] 10.6b **[agy]** Duplicate banner with Delete this one and Keep both; bill matches in the import preview. _Requirements: 92.5, 92.6_
  - [ ] 10.7b **[agy]** Reminder settings, the permission request, and the reminders-off message. _Requirements: 94.3_
  - [ ] 10.8 **[Kiro]** Checkpoint and phase close: note the change under Requirement 55.1; update the phase page, `ROADMAP.md`, `README.md`, and `docs/architecture.md`; run device tests on the emulator; tag `phase-2`. _Requirements: 96_
