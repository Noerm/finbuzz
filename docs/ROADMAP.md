# Roadmap

## Phases

| Phase | Status | Goal | Page |
|---|---|---|---|
| 1 | **Complete** (2026-12-11, tag `phase-1`) | An offline Android budget tracker: ledger, settings, notification capture, and CSV and PDF statement import from any bank | [phase-1.md](phases/phase-1.md) |
| 2 | **In progress** (slice 7 of 7 to 10 complete) | Money accounts, transfers, notification-to-account matching, and recurring bills | [phase-2.md](phases/phase-2.md) |

## Phase 2 milestones

| Milestone | Slice | What it adds |
|---|---|---|
| M1 | 7 | Accounts, anchored balances (loan and revolving), Adjust Balance |
| M2 | 8 | Transfers, statement import into an account, net worth summary |
| M3 | 9 | Directional notification matching, transfer pairing, Unassigned filter |
| M4 | 10 | Recurring bills and duplicate prevention |

## Candidates for later phases

These are ideas drawn from Phase 1's known limits and from what the PRD left out. **None is committed.** Pick, reorder, or drop them; the "Needs" column says what is missing before work can start.

| Candidate | Why | Needs |
|---|---|---|
| Statements from more banks | Phase 1's importer is tested only on invented statements and Maybank samples | Real statements from your other banks (kept outside the repository) |
| Maybank transfer matching by REF number | A transfer notification and its statement row could be recognised as one entry | Your approval; the design is not written |
| Own-account transfers: Note field instead of the title | An open choice from the slice 3 review | Your decision |
| Release signing | The APK is signed with the debug key, so it can't be shared or published | A keystore you create and keep outside the repository |
| Test stability | A few tests fail occasionally and pass on rerun; the 500-row PDF test has little time margin on a busy emulator | Nothing; can start any time |
| Faster PDF reading | Text extraction is most of the import time on a 500-row PDF | Nothing; can start any time |
| Your own categories | PRD §15 Q3 allows rename and hide only | Your decision |
| More payment apps in notification capture | PRD §15 Q5; only Maybank is covered | Sample notification text with names and amounts replaced |
| Export to a file you choose | PRD §4 allows it "later"; nothing is uploaded | Format choice (CSV, PDF) |
| Budgets and goals | Listed as non-goals for Phase 1; recurring bills moved into Phase 2 | A product decision on scope |
| iOS | PRD v1.1 names iOS; the project is Android only (Requirement 10 was not built) | A product decision; a separate codebase |

## What stays true in every phase

These came from the PRD and are checked by tests. Changing one is a product decision, not a side effect of a feature.

- The app works fully offline, and the manifest has no `INTERNET` permission.
- Amounts are `Long` minor units, never floating point.
- A statement import writes nothing until the person confirms, and a failed save rolls back the whole batch.
- The database is never deleted or recreated automatically, and every schema change is a migration with an exported schema file.
- Real account data never enters the repository.
