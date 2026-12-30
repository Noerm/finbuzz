# Phase 1: Offline ledger, notification capture, and statement import

| | |
|---|---|
| Status | **Complete**, 2026-12-11, tag `phase-1` |
| Spec folder | [`.kiro/specs/finance-tracker/`](../../.kiro/specs/finance-tracker/) |
| Requirements | 1–65 |
| Slices | 1–6 |
| Database version | 3 (schemas `1.json`–`3.json` in `app/schemas/`) |
| Tests at close | 291 unit tests (1 optional test skipped) and 11 device tests, all passing on the last full run |

## Goal

A person can track their own money on their own phone with no account and no network: see the balance and the month's activity on the first screen, add transactions by hand, have payment notifications register themselves, and import CSV or PDF bank statements after reviewing them.

## Slices

| Slice | What it delivered | Requirements | Built by |
|---|---|---|---|
| 1. Local ledger and Home | Database, manual add, month list, all-time balance, month income and expenses, edit, delete, filter, categories (seeded), startup and corrupt-database handling | 1–4, 22, 24–27, 31–34, 41–45, 47, 55–57 | Kiro |
| 2. Settings | Display name, theme, currency formatting (including JPY with no decimals), category rename and hide | 16–20, 44–46 | Kiro |
| 3. Notification capture | Notification listener, selected payment apps, automatic registering, Needs review queue, duplicate updates, Maybank rules first | 5–9, 21, 23, 35–40, 59 | Claude Code, from `agents/claude-code.md` |
| 4. CSV import | Column detection and Match columns, Preview with duplicate hints, atomic confirm, result sheet | 11–14, 28–30, 48–51, 53, 54 | Kiro |
| 5. PDF import | Text-layer PDFs, password prompt, Maybank savings and credit card readers | 14, 15, 28, 29, 52, 58 | Kiro |
| 6. Any-bank statement import | Table reader from word positions, direction rules, Match columns for PDFs, Change columns, remembered layouts, totals check | 60–65 | Kiro |

Requirement 10 (iOS) was not built: the project is Android only.

The slice task lists, with per-task requirement references, are in the spec's `tasks.md`.

## Changes after close

Fixes made after the `phase-1` tag. The table above keeps the figures from the day the phase closed.

| Date | Change |
|---|---|
| 2026-12-11 | Card statements with boxed cells and a translated heading line are read |
| 2026-12-29 | Notifications for money that has not moved (failed, requested, pending, offers) wait in Needs review |
| 2026-12-29 | RM amounts wait in Needs review when the currency is not MYR |
| 2026-12-30 | Maybank money-in wording is read as income; security-code messages are ignored; content is read only for selected apps while capture is on; a notice explains notification access before opening settings |

On 2026-12-31, unit tests and lint passed: 320 tests, no failures, 1 optional test skipped. Device tests were not run.

## How a statement import works

```
file picker
  ├─ CSV ──► StatementTable ─────────────────────────────┐
  └─ PDF ──► text + word positions                       │
        ├─ Maybank reader recognises it and reads rows ──┼─► Preview
        ├─ stored layout for this heading ───────────────┤
        ├─ table reader + automatic detection ───────────┤
        ├─ Match columns (the person chooses) ───────────┤
        └─ line reader (no heading found) ───────────────┘
Preview ─► confirm ─► one database transaction ─► (layout stored if columns were matched)
```

Details are in `design.md` under "Statement import" and "Dynamic statement import".

## Decisions that shaped Phase 1

| Decision | Why it matters later |
|---|---|
| Amounts are `Long` minor units | Currency change keeps stored numbers and changes only symbol and format (UI.md §9) |
| Manual dependency injection (`AppContainer`); no Hilt, DataStore, or WorkManager | New repositories are added to `AppContainer` and passed to view models in `AppNavHost` |
| The database is never auto-deleted | A corrupt file shows a blocker screen and is left as it is; every schema change needs a migration |
| Statement rows are stored at 00:00 local time on their date | Rows with no time of day sort before typed rows on the same date |
| Duplicates: same date, same amount, matching title, or the same source-row hash | The hash lets a re-import of the same file add nothing, even after title edits |
| Notification identity is the notification key plus its created time | Updates to one notification don't create new rows; two payments reusing an ID do |
| Maybank first for notifications | Other apps need their own rules in `ProviderRules.kt` |
| Card statements: CR is income, anything else is an expense | Rows use the transaction date, with the year taken from the statement date |
| A layout is stored by heading name, not column position | A bank adding a column doesn't break a stored choice |
| The totals check never blocks saving | A warning shows the difference; the person decides |
| Picker file types are only CSV and PDF | OFX and other formats are out of scope |

## Known limits at the end of Phase 1

- The importer has been tested on invented statements and Maybank samples only. Other banks' real statements may need Match columns or a fix.
- Notification capture is checked by tests, and by a few device runs, not against a long run of real notifications.
- Own-account transfers are titled "Own account ending …"; using the Note field instead was offered and not decided. REF-number matching between a notification and a statement row is not built.
- The release APK is signed with the debug key.
- A few tests fail occasionally and pass on rerun. The 500-row PDF test took 2.4 to 5.4 seconds on the test emulator against a 5-second limit.
- iOS is not built.

## Verifying Phase 1 still works

Run the checks in [architecture.md](../architecture.md#checks-every-slice-must-pass). To try a real statement without committing it, set `FT_SAMPLE_PDF` (and `FT_SAMPLE_PDF_PASSWORD` if protected) to a file path outside the repository and run `PdfImportTest.realStatementTotalsSelfCheck`. It reads the file through the same readers as the app and stores nothing.

## Where to look when something changes

| Change | Start in |
|---|---|
| A bank's PDF isn't read | `statement/pdf/PdfTableReader.kt`, `statement/Table.kt` (column names), tests in `PdfTableReaderTest` |
| Money in or out is wrong | `StatementHeaders.direction` and `TableParser` in `statement/Table.kt` |
| A notification isn't captured or is titled wrongly | `notification/ProviderRules.kt`, `NotificationParser.kt`, `CaptureProcessor.kt` |
| A screen's wording or layout | `UI.md`, then `ui/<screen>/` and `res/values/strings.xml` |
| A new table or column | `data/db/Entities.kt`, `AppDatabase.kt` (new version and migration), then the exported schema |
