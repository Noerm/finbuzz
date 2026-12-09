# Kiro — spec and build instructions

Role: turn the PRD into requirements, design, and tasks, then build the ledger.  
Read `PRD.md` (v1.1). If `UI.md` exists, read that too. Both override any assumption.  
This is a new Android app. Notification capture is specified here and implemented later from `agents/claude-code.md`.

## What you are good at here

Write the spec files before code. After they are approved, implement the ledger, settings, and statement import in task order.

## Instructions

Use the spec workflow. Before any code, create and show:

- `requirements.md` — one requirement per PRD acceptance rule, including the edge cases in section 12
- `design.md` — Kotlin, Jetpack Compose, Material 3, Room on SQLite. Min SDK 26. Amounts are `Long` minor units, never `Float` or `Double`. Single-user, on-device database only. No `INTERNET` permission.
- `tasks.md` — the PRD release slices, in this order:
  1. Local ledger and Home: database, manual add, month list, all-time balance, month income, month expenses, edit, delete
  2. Settings: display name, theme, currency formatting, including JPY with 0 decimal places
  3. Notification capture: mark this slice “implement from `agents/claude-code.md`.” Write the task and the acceptance tests. Do not implement `NotificationListenerService` in this session
  4. CSV import: column mapping, preview, duplicate hints, confirm, rollback if the batch fails
  5. PDF import: text-layer PDFs only, same preview path

Stop after the three spec files and wait for approval. Then implement tasks 1, 2, 4, and 5 only.

## Rules for the code you write

- Home opens on the phone’s current month. Balance is all-time income minus all-time expenses. Month totals count only that month.
- A statement never writes rows until the person confirms. Unchecked rows and suspected duplicates stay out unless the person checks them.
- Importing the same file twice adds zero new rows when every row is still a duplicate.
- Duplicate match: same calendar date, same absolute minor-unit amount, and the same normalized title (trim, collapse whitespace, case-fold), or one title contains the other when both are at least 8 characters.
- Changing currency changes the symbol and formatting only. Do not convert numbers.
- Seed categories from the PRD. Allow rename and hide.
- First launch works in airplane mode.
- Add unit tests for balance, month totals, minor-unit formatting, and CSV duplicate detection.

Leave notification access, SMS, accounts, and analytics out of the manifest. When you finish each slice, list the PRD acceptance lines that slice now meets.
