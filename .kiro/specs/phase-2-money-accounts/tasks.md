# Implementation Plan: Phase 2

Four slices, one per milestone, each usable on its own. One task per commit, tests written first. Every checkpoint runs the checks in `docs/architecture.md`.

- [ ] 7. Slice 7 (M1): accounts, anchored balances, Adjust Balance
  - [ ] 7.1 Add a "Phase 2" section to `PRD.md` §14 with the behaviour and acceptance lines, leaving Phase 1 text alone. _Convention, `docs/README.md`_
  - [ ] 7.2 Schema 4: `accounts`, `account_matchers`, the five account columns, `3 → 4` migration test. _Requirements: 96.1, 96.2_
  - [ ] 7.3 Balance math in `account/`, pure Kotlin, with the aggregate query. _Requirements: 70_
  - [ ] 7.4 `AccountRepository`; accounts list, detail, and add and edit form, including revolving and loan fields. _Requirements: 66–69_
  - [ ] 7.5 Adjust Balance, atomic; adjustments left out of totals and the cashflow balance. _Requirements: 71_
  - [ ] 7.6 Account field on the form, Save… from Needs review, and detail. _Requirements: 72_
  - [ ] 7.7 Archive, restore, delete, and delete-and-unassign. _Requirements: 73_
  - [ ] 7.8 Checkpoint: slice 7, including a note in the `UI.md` change log.

- [ ] 8. Slice 8 (M2): transfers, statement import, net worth
  - [ ] 8.1 Add `TxType.TRANSFER` and audit every use of `TxType`. _Requirements: 74, 76_
  - [ ] 8.2 Transfer entry, loan instalments, Convert to Transfer, merge offer, and Split. _Requirements: 74, 75_
  - [ ] 8.3 Home headline and net worth. _Requirements: 77_
  - [ ] 8.4 Import target account, preselection, history only, balance before and after. _Requirements: 78, 79_
  - [ ] 8.5 Card repayment tagging and linking. _Requirements: 80_
  - [ ] 8.6 Account-aware duplicate flags. _Requirements: 81_
  - [ ] 8.7 Checkpoint: slice 8. Note the changes under Requirements 1 and 53 in the Phase 1 spec; update `UI.md`.

- [ ] 9. Slice 9 (M3): matching, pairing, Unassigned
  - [ ] 9.1 Schema 5 and migration test. _Requirements: 96.1_
  - [ ] 9.2 `AccountRefParser` with a table of invented notifications. _Requirements: 83_
  - [ ] 9.3 `AccountMatcher`, tiers 1–3, wired into `CaptureProcessor`. _Requirements: 82, 84, 85_
  - [ ] 9.4 Own-account transfers and late credit notifications. _Requirements: 87_
  - [ ] 9.5 Pairing, suggestions, and repeat delivery of merged rows. _Requirements: 88_
  - [ ] 9.6 Unassigned filter, assignment sheet, and app linking. _Requirements: 85.3, 85.4, 86_
  - [ ] 9.7 Checkpoint: slice 9. Note the change under Requirement 59; update `UI.md`.

- [ ] 10. Slice 10 (M4): recurring bills
  - [ ] 10.1 Add WorkManager, strip and allow permissions, and prove a job runs on the emulator before and after reboot. Stop and ask if it crashes. _Requirements: 95_
  - [ ] 10.2 Schema 6, the Subscriptions and Insurance categories, migration test. _Requirements: 89.4, 96.1_
  - [ ] 10.3 Schedule in `recurring/`: frequencies, month ends, end and cycles, pause, skip, commitment total. _Requirements: 90, 93.2_
  - [ ] 10.4 Bill screens and the Home card. _Requirements: 89, 93_
  - [ ] 10.5 Daily worker: Auto-Log and Manual Confirm, safe to repeat. _Requirements: 91, 95.1, 95.4, 95.5_
  - [ ] 10.6 Bill matching from capture and import, and duplicate flags. _Requirements: 92_
  - [ ] 10.7 Bill and card reminders. _Requirements: 94_
  - [ ] 10.8 Checkpoint and phase close: note the change under Requirement 55.1; update the phase page, `ROADMAP.md`, `README.md`, `UI.md`, and `docs/architecture.md`; run device tests on the emulator; tag `phase-2`. _Requirements: 96_
