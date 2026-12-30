# Design Document

## Overview

Finance Tracker is a new single-activity Android app written in Kotlin with Jetpack Compose and Material 3. It stores everything in one Room (SQLite) database in app-private storage and has no `INTERNET` permission. This session builds slices 1, 2, 4, and 5 (ledger and Home, Settings, CSV import, PDF import). Slice 3 (notification capture) is specified here and in `tasks.md`, and is built later from `agents/claude-code.md` on top of the schema and screens described below.

Fixed constraints from `agents/kiro.md`: min SDK 26; amounts are `Long` minor units, never `Float` or `Double`; single user; on-device database only; no `INTERNET` permission; no notification access, SMS, accounts, or analytics in the manifest.

### Decisions carried in from UI.md (approved, §9 defaults kept)

| Topic | Decision |
|---|---|
| Currency change vs. minor units | Option (a): stored `amount_minor` never changes. The confirm dialog shows the real result, e.g. `RM 1,240.50 will show as ¥ 124,050`. |
| Import entry | An outlined card at the top of the Add tab. |
| Categories | Settings › Manage categories (rename, hide). |
| Expense colour | Expenses use `onSurface`, income uses a green token; the sign is always shown. |
| Home list | Date in each row's supporting line, no sticky day headers. |
| Import result | Modal bottom sheet with month chips. |

### Decisions from the spec review (2026-12-09)

| Topic | Decision |
|---|---|
| Password-protected PDFs | The import flow asks for the password (screen below; not in UI.md). |
| Bank layout | Maybank savings statements get a dedicated PDF layout built from the sample you shared; the generic line layout stays as the fallback for other banks. The sample itself is never copied into the repository. |
| Clock | The App follows the phone's clock and time zone only. Time-zone travel is out of scope. |
| Picker file types | The UI.md list only. You download statements as PDF; CSV import stays because the PRD and `agents/kiro.md` require slice 4. |
| `applicationId` and JDK | `com.normans.financetracker` and Android Studio's JDK 25 are confirmed. |

### Interpretations where the sources are silent

- **Back on a filled Add draft** shows the same "Discard this transaction?" dialog as Cancel. Otherwise popping the Add tab would drop the draft with no warning.
- **Home empty-state prefill date:** now for the current month; otherwise the 1st of the selected month at the current time of day.
- **`rows_skipped`** on an import batch counts possible duplicates that were not saved. Non-duplicate rows the person unchecked are not "skipped as duplicates".
- **Statement rows have no time.** They are stored at 00:00 local time on the statement date, and the detail screen shows only the date for an imported row whose time is 00:00.
- **Empty statement description** becomes the title "No description", which the person can edit in the Preview.
- **UI.md's preview sample** ("SALARY NOV" flagged against "Salary") would not match under the PRD §10 rule, because "salary" has 6 characters. The rule wins; the sample is illustrative only.

## Build environment

| Item | Choice |
|---|---|
| Toolchain | Gradle wrapper 9.5.0, Android Gradle Plugin 9.3.1 (built-in Kotlin), Kotlin 2.4.20. These match the versions already in the local Gradle cache and Android Studio 2026.2.1. |
| JDK | JDK 25 from Android Studio's JBR. `java` on `PATH` is 1.8, which cannot run Gradle 9, so `JAVA_HOME` must point to `C:\Program Files\Android\Android Studio\jbr` when running `gradlew`. |
| SDK levels | `minSdk 26`, `compileSdk 37.1`, `targetSdk 36` (Play's current requirement; move to 37 before the August 2027 deadline). |
| Modules | One `:app` module. Pure-Kotlin packages (money, time, statement parsing, duplicates) have no Android imports so they run as plain JVM tests. |
| `applicationId` | `com.normans.financetracker` (from the workspace user name). Change it before the first install if you want another; changing it later creates a separate app with an empty database. |
| UI libraries | Compose BOM, Material 3, `activity-compose`, `lifecycle-viewmodel-compose`, `lifecycle-runtime-compose`, `navigation-compose` with type-safe `@Serializable` routes, `core-splashscreen`, `material-icons-extended` (unused icons are removed by R8). |
| Data | Room runtime, `room-ktx`, Room compiler through KSP, Room Gradle plugin with schemas exported to `app/schemas/`. |
| PDF (slice 5) | `com.tom-roush:pdfbox-android` (Apache 2.0), text extraction only. |
| Tests | JUnit 4, `kotlinx-coroutines-test`, Turbine, Robolectric, AndroidX Test, Compose `ui-test-junit4` (runs under Robolectric), and a small instrumented suite on the `Pixel_3a_API_36` AVD. |
| Not used | Hilt, DataStore (the PRD keeps settings in the database), WorkManager, Firebase or any Google Play services, any HTTP client, analytics, crash reporting. |

Library versions are the latest stable releases that resolve with AGP 9.3.1 and Kotlin 2.4.20, pinned in `gradle/libs.versions.toml` in task 1.1. The build machine needs network access to download them; the app itself never does.

**As built (2026-12-11):** compile SDK 37.1 (SDK Platform 37.1 installed on this machine) with Compose BOM `2026.12.00` (Compose 1.13.1, Material 3 1.5.0); Compose 1.13 requires compile SDK 37.1. Release builds keep PDFBox and FontBox whole in `proguard-rules.pro` so encrypted statements open after R8.

## Architecture

```mermaid
flowchart TB
    subgraph UI["ui: Compose screens and ViewModels"]
        Home; Add; Detail; Settings; Import["Import (parse, map, preview, result)"]
    end
    subgraph Core["pure Kotlin"]
        Money["money: CurrencyCatalog, MoneyFormatter, AmountInput"]
        Time["time: TimeSource, Occurrence, month ranges"]
        Statement["statement: CSV and PDF parsing, mapping, DuplicateDetector, ImportPlanner"]
    end
    subgraph Data["data: Room"]
        Repos["LedgerRepository, SettingsRepository, CategoryRepository, ImportRepository"]
        DB[("finance.db (app-private)")]
    end
    UI --> Core
    UI --> Repos
    Statement --> Repos
    Repos --> DB
```

- **Unidirectional data flow.** DAOs expose `Flow`. Repositories map entities to domain models and map write exceptions to results. ViewModels combine flows into one `StateFlow<UiState>` per screen (`stateIn(WhileSubscribed(5_000))`). Screens collect with `collectAsStateWithLifecycle` and send events back as function calls. Home therefore recomposes from the database after any add, edit, delete, or import, with no manual reload (Requirement 3.4).
- **Manual dependency injection.** `FinanceTrackerApp` builds one `AppContainer` (database, repositories, `TimeSource`, `MoneyFormatter` factory). ViewModels are created with `viewModelFactory { initializer { … } }`. Slice 3's listener service reaches the same container through `applicationContext`.
- **Testable clock.** `TimeSource` provides `now(): Instant` and `zone(): ZoneId`. Tests use a fixed implementation.

### Package layout

```text
com.normans.financetracker
├── FinanceTrackerApp.kt, AppContainer.kt, MainActivity.kt
├── core/money      CurrencyInfo, CurrencyCatalog, MoneyFormatter, AmountInput, AmountRules
├── core/time       TimeSource, Occurrence, YearMonth ranges, date display helpers
├── core/text       TitleNormalizer
├── core/log        AppLog (the only place allowed to call android.util.Log)
├── domain          Transaction, Category, Settings, TxType, TxSource, MonthTotals, TransactionValidator
├── data/db         AppDatabase, entities, DAOs, converters, NonDestructiveOpenHelperFactory, DatabaseHealth, Seed
├── data            LedgerRepository, SettingsRepository, CategoryRepository, ImportRepository, WriteResult
├── statement       StatementSource, csv/*, pdf/*, ParsedStatement, DuplicateDetector, ImportPlanner, SourceHash
└── ui
    ├── theme       FinanceTheme, colour schemes, income tokens
    ├── components  MoneyText, MonthSwitcher, SummaryHeader, TransactionRow, TransactionForm, ConfirmDialog, CategoryIcons
    ├── navigation  routes, AppNavHost, bottom bar, MainViewModel
    ├── home, detail, form, settings (settings, currency picker, categories), statement (parse, map, preview, result), corrupt
```

## Navigation

Routes are `@Serializable` objects and classes: `Home`, `Add`, `Settings` (tab roots); `Detail(id)`, `Edit(id)`, `CurrencyPicker`, `Categories`; and the nested graph `ImportGraph(uri)` containing `Parsing`, `PdfPassword`, `Mapping`, `Preview`. Slice 3 adds `NeedsReview`, `ReviewSave(itemId)`, and `PaymentApps`.

- The bottom bar (`NavigationBar`: Home · Add · Settings) shows only on the three tab roots. Tab switches use `popUpTo(Home) { saveState = true }`, `launchSingleTop`, and `restoreState`, so Back from a tab root returns to Home and Back from Home exits. Slice 1 ships with the Home and Add tabs; slice 2 adds Settings.
- **`MainViewModel`** is scoped to the activity. It holds the selected month (set to the current month when the activity is created, so every launch opens on today's month), the row to highlight after a save, the pending snackbar message, the pending import result, and the Add prefill date. It is not saved across process death, so a restored app also opens on the current month.
- **`ImportViewModel`** is scoped to the import destination and drives Reading, PDF password, Match columns, and Preview as states of one screen (as built: a single `ImportRoute(uri)` instead of a nested graph; the person sees the same screens). If Android kills the process mid-import, the parsed rows are gone; on return the file is read again, or "Couldn't open this file." shows if the picker's grant has expired. Nothing was written.
- The picker uses `ActivityResultContracts.OpenDocument`. The temporary read grant is used once and never persisted (`takePersistableUriPermission` is not called).

## Data model (Room schema version 1)

Schema v1 holds every table that slices 1, 2, 4, and 5 need, so no migration is needed between them. Slice 3 adds its own table through a Room auto-migration from version 1 to 2. There is no destructive migration fallback anywhere.

### `transactions`

| Column | Type | Notes |
|---|---|---|
| `id` | TEXT PK | UUID generated on device |
| `type` | TEXT | `income` or `expense` |
| `amount_minor` | INTEGER | Always > 0 and ≤ 999,999,999,999. The sign comes from `type`. |
| `currency_code` | TEXT | Active currency when the row was saved. Display always uses the current active currency. |
| `title` | TEXT | |
| `category_id` | TEXT NULL | FK → `categories.id`, `ON DELETE SET NULL` |
| `note` | TEXT NULL | |
| `occurred_at` | INTEGER | UTC instant, epoch milliseconds |
| `utc_offset_min` | INTEGER | UTC offset at entry, in minutes |
| `local_date` | INTEGER | Epoch day of `occurred_at` at `utc_offset_min`. Used for month grouping and duplicate matching. |
| `source` | TEXT | `manual`, `import`, or `notification` |
| `import_batch_id` | TEXT NULL | FK → `import_batches.id` |
| `source_hash` | TEXT NULL | Imports: SHA-256 of the canonical source row. Slice 3 may use it for deliveries. |
| `source_app` | TEXT NULL | Slice 3: payment app label |
| `notification_key` | TEXT NULL | Slice 3: system notification key |
| `created_at`, `updated_at` | INTEGER | Epoch milliseconds |

Indexes: `local_date`, `source_hash`, `notification_key`, `category_id`, `import_batch_id`.

### `categories`

`id` TEXT PK, `seed_key` TEXT UNIQUE (stable key such as `expense.food`, used for the icon because names can be renamed), `name`, `kind` (`income` or `expense`), `sort_order`, `hidden` (boolean).

### `settings` (single row, `id = 1`)

`display_name` TEXT NULL, `theme` (`system`, `light`, `dark`), `currency_code`, `symbol_after` (boolean), `week_start` (`monday`, `sunday`), `capture_enabled` (boolean, default false, used by slice 3), `capture_app_ids` (TEXT, comma-separated package names, default empty, used by slice 3). Package names cannot contain commas, so the encoding is safe.

### `import_batches`

`id` TEXT PK, `file_name`, `imported_at`, `rows_saved`, `rows_skipped`. The statement file itself is never stored.

### Seeding

`RoomDatabase.Callback.onCreate` runs inside the schema-creation transaction and inserts:

- the 16 PRD categories in PRD order, with `seed_key`s for icons;
- the settings row: currency from `Locale.getDefault()`'s region through `java.util.Currency.getInstance(locale)`, falling back to MYR when the region is missing or the code is not in `CurrencyCatalog`; `symbol_after` from the currency default; theme `system`; `week_start` `sunday` when the locale's first day is Sunday, otherwise `monday`; capture off.

### Queries

```sql
-- Balance (all time)
SELECT COALESCE(SUM(CASE WHEN type = 'income' THEN amount_minor ELSE -amount_minor END), 0)
FROM transactions;

-- Month totals for [firstDay, lastDay] as epoch days
SELECT COUNT(*) AS row_count,
       COALESCE(SUM(CASE WHEN type = 'income'  THEN amount_minor END), 0) AS income_minor,
       COALESCE(SUM(CASE WHEN type = 'expense' THEN amount_minor END), 0) AS expense_minor
FROM transactions WHERE local_date BETWEEN :firstDay AND :lastDay;

-- Month list, optionally filtered
SELECT t.*, c.name AS category_name, c.seed_key AS category_key
FROM transactions t LEFT JOIN categories c ON c.id = t.category_id
WHERE t.local_date BETWEEN :firstDay AND :lastDay AND (:type IS NULL OR t.type = :type)
ORDER BY t.occurred_at DESC, t.created_at DESC;
```

SQLite sums integers exactly in 64 bits. The largest possible total (5,000 rows × 10¹² minor units) is far below the `Long` limit. `row_count` distinguishes an empty month from an empty filter without a second query.

## Core components

### Time and month grouping

```kotlin
data class Occurrence(val instant: Instant, val utcOffsetMinutes: Int, val localDate: LocalDate)

fun occurrenceOf(date: LocalDate, time: LocalTime, zone: ZoneId): Occurrence {
    val zdt = ZonedDateTime.of(date, time, zone)          // DST gaps shift forward
    return Occurrence(zdt.toInstant(), zdt.offset.totalSeconds / 60, zdt.toLocalDate())
}

fun YearMonth.epochDays(): LongRange = atDay(1).toEpochDay()..atEndOfMonth().toEpochDay()
```

Rows are grouped by their stored `local_date`, never by "today", so changing the phone's date or time never moves a row (Requirement 32). "Now" and the zone come from the phone's clock through `TimeSource`, and times are displayed in that zone, as PRD §8.5 asks. Time-zone travel is out of scope (review decision), so the stored local date and the displayed date always agree.

### Money

- **`CurrencyCatalog`** is a static table of active ISO 4217 currencies: code, English name, symbol, decimal places (for example JPY 0, MYR 2, BHD 3), and the default symbol position. MYR, USD, EUR, GBP, SGD, and JPY are pinned first. Common currencies get curated symbols (`RM`, `$`, `€`, `£`, `S$`, `¥`, …); the rest use their ISO code. A static table keeps symbols identical on every phone and in JVM tests, unlike `java.util.Currency.getSymbol()`, which varies by locale.
- **`MoneyFormatter(locale)`** formats a minor-unit `Long` with `BigDecimal.valueOf(minor).abs().movePointLeft(decimals)` and a `DecimalFormat` built from the locale's grouping and decimal separators (ASCII digits), with fraction digits fixed to the currency's decimal places. The symbol is joined with a no-break space, before or after per `symbol_after`. Sign styles: income `+`, expense `−` (U+2212), balance `−` only when negative, none for neutral amounts.

| Input | Locale | Output |
|---|---|---|
| MYR 124050 | en-MY | `RM 1,240.50` |
| EUR 124050, symbol after | de-DE | `1.240,50 €` |
| JPY 1240 | en / ja | `¥ 1,240` |
| MYR 80000, income | en-MY | `+RM 800.00` |
| MYR 4210, expense | en-MY | `−RM 42.10` |
| MYR −12000, balance | en-MY | `−RM 120.00` |

- **`AmountInput`** filters what the field accepts: digits and at most one decimal separator (`.` or `,`, because grouping is never typed), none at all when the currency has 0 decimal places, no more fraction digits than the currency allows, no minus sign, and at most 15 digits so a `Long` cannot overflow. `toMinor(text, decimals)` pads the fraction and parses the digit string as a `Long`. Validation on Save: empty or 0 → "Enter an amount greater than 0"; above 999,999,999,999 → "Amount is too large".

### Ledger writes

`LedgerRepository.insert`, `update`, and `delete` return `WriteResult` (`Success`, `StorageFull`, `Failed`). `SQLiteFullException` maps to `StorageFull`. Each write is a single SQLite statement or transaction, so a failure leaves the previous database intact (Requirement 33). Inserts set `currency_code` to the active currency, `source = manual`, and the `Occurrence` fields. Updates keep `source`, `import_batch_id`, `source_hash`, `source_app`, and `notification_key`, set `updated_at`, and recompute the offset and local date from the date and time chosen in the form.

### Screens

| Screen | ViewModel inputs | Notes |
|---|---|---|
| Home | settings, balance, month totals, month list (`flatMapLatest` on month and filter) | States: filled, empty month, empty filter, empty ledger, negative balance, read error with Try again. The header scrolls inside one `LazyColumn` with the filter as a sticky header; rows are keyed by id. After a save, Home scrolls to the highlighted id and fades its background for about 1.5 s. Greeting: trimmed display name or "Your money". |
| Add / Edit form | form state in `SavedStateHandle` (survives process death), visible categories, settings | Type chips filter categories by kind and clear a mismatched category. Edit also shows the row's current category when it is hidden. Date opens `DatePicker`, then `TimePicker`. Validation runs on Save. |
| Detail | transaction by id joined with category and batch | Source block per origin. A `null` row shows the not-found state. Delete asks first, then pops to Home on the row's month. |
| Settings (slice 2) | settings, ledger-has-rows | Every control writes at once. The display-name field keeps local text state and writes each change, so the cursor never jumps; the greeting trims on display. On failure, the snackbar shows and the control re-reads the stored value. |
| Currency picker | catalog, search query, ledger-has-rows, balance, latest amount | Empty ledger: apply and pop. Otherwise the confirm dialog formats the current balance (or the latest transaction's amount when the balance is 0) in the old and the new currency. Confirm writes `currency_code` and the new currency's default `symbol_after`; amounts are untouched. |
| Categories | categories by kind | Rename dialog rejects a blank name; the Visible switch toggles `hidden`. |
| Corrupt database | none | Shown instead of the nav host. Close app calls `finishAndRemoveTask()`. |

### Theme

`FinanceTheme` takes the stored theme. System follows `isSystemInDarkTheme()`; Light and Dark force a scheme. A change recomposes the whole tree from the settings flow, with no activity restart. The colour schemes are static (no dynamic colour), so the income green tokens can be checked for contrast: one tuned for the light surface and one for the dark surface, each at least 4.5:1, verified by a unit test. Edge-to-edge is on, and `Scaffold` handles insets.

## Startup and the corrupt-database rule

1. `MainActivity` installs the splash screen and keeps it until startup finishes, so the first frame already has the right theme and the Summary (no spinner; Requirement 56.1).
2. `DatabaseHealth.check()` runs on `Dispatchers.IO`: it opens the database (creating and seeding it on first launch) and runs `PRAGMA quick_check`. A result other than `ok`, a `SQLiteDatabaseCorruptException`, a `SQLiteCantOpenDatabaseException`, or Room's schema-integrity `IllegalStateException` yields `Corrupt`.
3. `Corrupt` shows the blocking screen. No other database call is made.

Android's default corruption handler **deletes** the database file, which PRD §12 forbids. Room is therefore built with `NonDestructiveOpenHelperFactory`, which wraps the framework factory and passes Room's callbacks through unchanged except `onCorruption`, which only records the event and never deletes. With `allowDataLossOnRecovery` left false and no destructive migration, nothing in the app can remove or replace the file. A test writes garbage bytes over the database file, runs the startup check, and asserts the `Corrupt` result and byte-identical file contents.

A read failure after a healthy launch is not treated as corruption: Home shows the error card with Try again, which re-subscribes to the flows.

## Statement import

```mermaid
flowchart LR
    Uri --> Src["StatementSource: name, MIME, bytes (size cap)"]
    Src -->|CSV| Csv["Decode, split, find header, detect mapping"]
    Src -->|PDF| Pwd{"Password needed?"}
    Pwd -->|yes| Prompt["Password screen"] --> Pdf
    Pwd -->|no| Pdf["Extract text, pick layout, parse"]
    Src -->|other| Unsupported
    Csv -->|ambiguous| Map["Match columns screen"]
    Map --> Rows
    Csv -->|clear| Rows["ParsedStatement: rows, unreadable count, currencies seen"]
    Pdf --> Rows
    Rows --> Plan["ImportPlanner: duplicates, default checks, hashes, banners"]
    Plan --> Preview --> Commit["ImportRepository.commit (one DB transaction)"] --> Result["Home + result sheet"]
```

### Reading the file

- Picker MIME types: `text/csv`, `text/comma-separated-values`, and `application/pdf`, as in UI.md. The real type is decided after picking from the MIME type and the content: `%PDF-` magic means PDF; decodable text with a delimiter structure means CSV; anything else (for example OFX) is unsupported.
- The bytes are read into memory through `ContentResolver` with a 10 MB cap for CSV and 20 MB for PDF; above the cap, or on any read error, the person sees "Couldn't open this file." Nothing is copied to disk, and the bytes are dropped when the import graph closes.
- Parsing runs on `Dispatchers.Default` and checks for cancellation between rows and pages, so Cancel on "Reading {file}…" stops it with nothing written.

### CSV

1. **Decode:** honour a UTF-8 or UTF-16 BOM; otherwise strict UTF-8, falling back to Windows-1252.
2. **Split:** a small RFC 4180 reader (quoted fields, doubled quotes, newlines inside quotes). The delimiter is whichever of `,` `;` tab `|` gives the most consistent column count over the first 20 rows.
3. **Header:** the first of the first 20 non-empty rows that contains a recognised date header and a recognised amount, debit, or credit header. If none qualifies, the first non-empty row is the header candidate; if that row itself looks like data (a cell parses as a date), the file has no header and shows "No transactions found in this file."
4. **Header recognition** (lower-cased, trimmed, punctuation and parenthesised currency removed):

| Field | Recognised headers |
|---|---|
| Date | date, transaction date, txn date, trans date, posting date, posted date; lower priority: value date, booking date |
| Description | description, narration, narrative, details, transaction details, particulars, memo, payee, reference, remarks |
| Signed amount | amount, transaction amount |
| Debit | debit, debit amount, withdrawal, withdrawals, money out, paid out, dr |
| Credit | credit, credit amount, deposit, deposits, money in, paid in, cr |
| Currency | currency, ccy, currency code |

   The mapping is clear when there is exactly one top-priority date column, one description column, and either one debit plus one credit column or one signed amount column (not both), and the date format is clear. Anything else opens Match columns, prefilled with what was detected.
5. **Date format:** candidate patterns (`uuuu-MM-dd`, `dd/MM/uuuu`, `MM/dd/uuuu`, `dd-MM-uuuu`, `dd.MM.uuuu`, `d MMM uuuu`, `dd-MMM-uu`, `MMM d, uuuu`, two-digit-year and year-less variants, with a trailing time ignored) are parsed with `ResolverStyle.STRICT` against the whole date column. The pattern that parses the most cells wins. If two patterns tie and give different dates (every day is 12 or less, so `dd/MM` and `MM/dd` both work), the format is ambiguous: Match columns opens with Date format preselected to the order of the phone locale, and the person confirms it.
6. **Year-less dates** (common in statements, e.g. `03/11`) take their year from the latest full date in the file, or today when there is none; a day-month later in the year than that anchor belongs to the previous year, which handles statements spanning December and January.
7. **Amounts:** each cell may carry a currency code or symbol (recorded for the mixed-currency check), a sign as a leading or trailing `-`, `−`, or `+`, parentheses, or a `DR`/`CR` marker. The decimal separator is decided per column from all its values (a separator followed by exactly the currency's decimal places votes "decimal", one followed by 3 digits votes "grouping"), falling back to the phone locale. The value is parsed as `BigDecimal` and scaled with `RoundingMode.UNNECESSARY`, so any lost significant digit makes the row unreadable instead of rounding.
8. **Row outcome:** unparseable date, unparseable amount, both debit and credit non-zero, or more than 12 digits → unreadable (counted). Zero amount, including empty debit and credit → dropped silently. Fully empty rows and rows above the header are ignored.

### PDF (slice 5)

**Opening the file**

- `PDFBoxResourceLoader.init(context)` runs once. The document loads from the in-memory bytes (`MemoryUsageSetting.setupMainMemoryOnly()`), and `PDFTextStripper` with `sortByPosition = true` extracts text page by page, checking for cancellation between pages.
- **Password:** loading without a password first. An `InvalidPasswordException` opens the password screen (Requirement 58). Each attempt reloads the same in-memory bytes with the typed password; a wrong one shows "That password didn't open the file." and the person can retry as often as needed. A PDF with only an owner password opens without a prompt.
- **No text layer:** fewer than 20 non-whitespace characters across all pages → the "no readable text" screen and no records.

**Password screen** (inside `ImportGraph`, after Parsing)

```text
┌─────────────────────────────────┐
│ ←  Open statement               │
│ statement_oct.pdf is protected  │
│ with a password.                │
│ Password                        │
│ ┌─────────────────────────────┐ │
│ │ ••••••••                👁  │ │  ← masked, show/hide toggle
│ └─────────────────────────────┘ │
│ That password didn't open the   │  ← only after a failed attempt
│ file.                           │
│ The password is used only to    │
│ open this file. It isn't saved. │
│          [ Cancel ]  [ Open ]   │  ← Open disabled while empty
└─────────────────────────────────┘
```

- The field uses a password keyboard and is held in plain `remember` state, never `rememberSaveable` or `SavedStateHandle`, so the password never enters the saved-instance bundle. `ImportViewModel` drops its reference as soon as the document opens or the screen closes. The password is never logged.
- Cancel and Back return to Add with nothing written. A successful open continues to "Reading {file}…" and the normal Preview.

**Layouts**

`PdfLayout` is a small interface (`matches(pages)`, `parse(pages)`). Layouts are tried in order: `MaybankSavingsLayout`, `MaybankCardLayout`, then `GenericLineLayout`.

**`MaybankSavingsLayout`**, built from the sample statement:

- **Match:** the text contains "Malayan Banking Berhad" and a table header line with "ENTRY DATE", "TRANSACTION AMOUNT", and "STATEMENT BALANCE".
- **Table region per page:** the lines after the "ENTRY DATE … STATEMENT BALANCE" header, up to the first page-furniture line ("Malayan Banking Berhad", "Perhation / Note", "ENDING BALANCE", "TOTAL CREDIT", "TOTAL DEBIT"). This works whichever order the extractor emits the page header and the table in. The regions of all pages are joined in page order into one line stream.
- **Row header:** `(?<!\d)(\d{2}/\d{2}/\d{2})\s+(.+?)\s+(\d{1,3}(?:,\d{3})*\.\d{2})([+-])\s+(\d{1,3}(?:,\d{3})*\.\d{2})-?`, giving the entry date (`dd/MM/uu`, so `26` is 2026), the bank's transaction type, the amount, its sign, and the statement balance. The match is not anchored to the start of a line, because extractors sometimes glue the previous row's last detail line onto the next row (the sample's text came out as `MBB CT12/03/26 IBK FUND TFR TO A/C 250.00+ …`); the text before the date goes to the previous row.
- **Direction:** a trailing `-` is an expense and a trailing `+` is income. The sign is authoritative.
- **Detail lines:** every line between two row headers belongs to the earlier row, including lines that continue at the top of the next page. Lines before the first row header ("BEGINNING BALANCE …") are ignored.
- **Title**, from the detail lines after dropping noise:

| Noise kind | Examples (invented) | Rule |
|---|---|---|
| Channel or type | `MBB CT`, `MBB CT-`, `DUITNOW QR`, `MAE QR`, `SALE DEBIT`, `REFUND SALE`, `AUTODEBIT 01234` | Fixed list, plus a line equal to the row's own transaction type |
| Location | `IPOH, MY`, `KUALA LUMPUR MY`, `Singapore, SG` | Ends in a 2-letter country code |
| Reference | `QR12345678`, `MBBQR1234567 *`, `T2026000012345 *`, `XXXX-XXXX-XXXX-1234` | After removing a trailing `*`: no inner space and at least 6 digits, or only `X`, digits, and `-` |

  The title is the first remaining line with its trailing `*` and padding removed (`KEDAI MAKAN SERI *` → `KEDAI MAKAN SERI`). If that line ended in `*` (a counterparty) and the next remaining line is free text, it is appended as the transfer reference (`AHMAD BIN ALI · Rent`). With nothing left, the title is the transaction type, plus the location's place name when there is one (`SALE DEBIT · KUANTAN`).

| Row in the statement (invented data) | Proposed title | Type |
|---|---|---|
| `SALE DEBIT 18.40-` / `KEDAI MAKAN SERI *` / `IPOH, MY` / `SALE DEBIT` | KEDAI MAKAN SERI | Expense |
| `IBK FUND TFR FR A/C 100.00-` / `AHMAD BIN ALI *` / `Rent` / `MBB CT` | AHMAD BIN ALI · Rent | Expense |
| `FPX PAYMENT FR A/ 40.00-` / `T2026000012345 *` / `SHOPEEPAY TOP UP` / `2610261234567890` | SHOPEEPAY TOP UP | Expense |
| `TRANSFER FROM A/C 3.50-` / `MBBQR1234567 *` / `11112222333344` | TRANSFER FROM A/C | Expense |
| `MAS PAYMENT CREDIT 2,150.00+` / `JABATAN CONTOH` / `12345REF` | JABATAN CONTOH | Income |
| `SALE DEBIT 7.20-` / `KUANTAN, MY` / `SALE DEBIT` | SALE DEBIT · KUANTAN | Expense |

- **Source hash input:** the transaction type plus all detail lines, so a re-import of the same PDF produces the same hash.
- **Self-check in tests:** the statement prints `BEGINNING BALANCE`, `ENDING BALANCE`, `TOTAL CREDIT`, and `TOTAL DEBIT`. The layout tests assert that the parsed income and expense sums equal the two totals and that beginning + credits − debits = ending, which catches any missed or misread row.

**`MaybankCardLayout`**, added on 2026-12-11 after a Maybank credit card statement imported only its two `CR` rows (it fell through to the generic layout, which has no running balance to tell charges from credits):

- **Match:** the text contains "Maybank", "CREDIT CARD", "Posting Date", and "Transaction Date".
- **Row:** `dd/MM dd/MM description amount[CR]` (posting date, transaction date). A trailing `CR` is income (a card payment, refund, or cash back); any other amount is a charge and an expense. Dates are always day first, whatever the phone's locale.
- **Date and year:** the transaction date, with the year from the statement date (`08 NOV 26`), so a January statement's December rows get the previous year.
- **Title:** the description without its trailing country code ("KEDAI RUNCIT CONTOH SP SEPANG MY" → "KEDAI RUNCIT CONTOH SP SEPANG"). Instalment markers such as `:010/012` stay.
- **Unreadable:** a dated line without an amount, such as "RTL PROFIT CHRG RATE 15.00%", is counted, never guessed.
- **Self-check in tests:** credits and charges sum to TOTAL CREDIT THIS MONTH and TOTAL DEBIT THIS MONTH, and the previous balance plus charges minus credits equals SUB TOTAL.
- A card payment appears as income here and as an expense ("PYMT FROM A/C") in the savings statement, so importing both nets the payment to zero and counts each purchase once.

**`GenericLineLayout`** (other banks):

- takes lines that start with a date token and contain at least one money token;
- with two or more money tokens, treats the last as the running balance and the one before it as the amount;
- reads direction from explicit markers (`-`, `+`, `DR`, `CR`, parentheses), otherwise from the change in running balance against the previous parsed row;
- counts a line with a date but no amount, or no determinable direction, as unreadable;
- uses the text between the date and the first money token as the title, without a second leading date (a transaction date after a posting date);
- applies the same year inference, decimal rules, and zero-amount drop as CSV.

PDF rows from either layout enter the same `ImportPlanner`, Preview, commit, and result as CSV rows.

### Duplicate detection

```kotlin
object TitleNormalizer {
    // trim, collapse runs of whitespace (Char.isWhitespace, which includes U+00A0) to one space, case-fold
    fun normalize(s: String): String =
        s.trim().split { it.isWhitespace() }.filter { it.isNotEmpty() }.joinToString(" ")
            .uppercase(Locale.ROOT).lowercase(Locale.ROOT)
}

fun titlesMatch(a: String, b: String): Boolean {
    val x = TitleNormalizer.normalize(a); val y = TitleNormalizer.normalize(b)
    return x == y || (x.codePointCount() >= 8 && y.codePointCount() >= 8 && (x in y || y in x))
}

fun isDuplicate(row: ProposedRow, stored: StoredEntry): Boolean =
    (row.sourceHash == stored.sourceHash) ||
    (row.localDate == stored.localDate && row.amountMinor == stored.amountMinor && titlesMatch(row.rawTitle, stored.title))
```

(The split helper is illustrative; the implementation walks characters with `Char.isWhitespace()`.)

- `uppercase().lowercase()` with `Locale.ROOT` is a JVM-portable case fold (for example `ß` and `SS` match).
- Stored entries are loaded once for the file's date range with one indexed query, then matched in memory. All sources (manual, import, notification) are included.
- Rows inside one file are not compared with each other, so two genuine identical purchases in one statement both start checked.
- **Source hash:** `SHA-256("v1|localDate|direction|amountMinor|normalizedRawDescription|occurrence")`, where `occurrence` numbers identical rows within the file (0, 1, …). It is stored on each imported transaction. It catches a re-import even when the person edited the title in the earlier Preview, or edited the saved row afterwards.

### Preview, commit, and result

- `ImportPlanner.plan(parsed, stored)` returns the proposed rows (checked unless a possible duplicate, with `duplicateOf` title and date for the warning), the possible-duplicate and unreadable counts, `allDuplicates`, and `mixedCurrency` (more than one currency seen). Nothing touches the database before confirm.
- The edit sheet changes type, title (must be non-blank), and category (cleared when the kind no longer matches). Amount and date are read-only.
- `ImportRepository.commit` runs `db.withTransaction { insert batch; insertAll(rows) }`. Rows get `source = import`, the batch id, the source hash, the active currency, the edited title, type, and category, and 00:00 local time on the statement date. Any exception rolls the whole batch back and returns `Failure`, which shows "Import failed. Nothing was saved." with Try again (same rows and selection) and Cancel.
- On success, `MainViewModel` receives the result (saved, possible duplicates left unchecked, unreadable count for PDFs, and rows per month) and Home selects the latest month that received rows and shows the sheet.

## Dynamic statement import (slice 6, added 2026-12-11)

The person asked for PDF statements from any bank, savings account or credit card, to import without bank-specific code. The two Maybank readers stay as tested shortcuts. Every other PDF goes to a table reader, which rebuilds the statement's transaction table from where each word sits on the page and then reuses the CSV path: column detection, Match columns, and the table parser. Requirements 60–65; tasks.md task 6.

### Flow

```mermaid
flowchart LR
    PDF --> Extract["Text and word positions"]
    Extract --> Preset{"Bank-specific reader matches and reads rows?"}
    Preset -->|yes| Preview
    Preset -->|no| Table["Table reader: heading, columns, rows"]
    Table -->|no heading| Line["Line reader"]
    Table --> Stored{"Stored layout for this heading?"}
    Stored -->|yes| Parse["Table parser"]
    Stored -->|no| Detect{"Columns and direction clear?"}
    Detect -->|yes| Parse
    Detect -->|no| Map["Match columns"] --> Parse
    Parse --> Preview["Preview with totals check"]
    Line --> Preview
```

### Word positions

- `PdfTextExtractor` keeps returning each page's plain text, so the Maybank readers see exactly the text they see today.
- It also returns positioned words. A `PDFTextStripper` subclass overrides `writeString(text, textPositions)` and records each word's text, left and right x, baseline y, height, and page.
- Words are grouped into lines by baseline, within half a line height.

### Table reader

1. **Heading.** The first one to three stacked lines whose names include a date name and at least one amount, debit, credit, or balance name, plus up to two more lines under them that only add to the names (a translation, a Chinese line, or "(RM)"). CSV and PDF share one vocabulary:

   | Field | English (the CSV list in "Statement import", plus) | Malay |
   |---|---|---|
   | Date | entry date, posting date | tarikh, tarikh transaksi, tarikh urusniaga, tarikh masuk, tarikh pos |
   | Description | transaction description | butiran, butiran urusniaga, huraian, huraian transaksi, keterangan, perihal |
   | Amount | amount (rm), transaction amount | jumlah urusniaga, amaun |
   | Debit | withdrawal | pengeluaran |
   | Credit | deposit | kredit |
   | Balance | balance, statement balance, running balance | baki, baki penyata |

   A bilingual name such as "Posting Date / Tarikh Pos" is split at "/", and either half may match. Names stacked on two lines join into one when together they are a known name ("Transaction" over "Date" is "Transaction Date"); two known names join with " / ". "Jumlah" alone means "total" in Malay, so on its own it is not an amount name. Transaction date wins over posting and entry date. When a page has more than one heading, such as a summary box with a date and a balance, the heading whose table yields the most rows wins; headings with the same fields in the same order are one table.
2. **Columns.** A line splits into phrases where the gap between words is wider than about two spaces, and each phrase into its leading dates, its trailing amounts (with a currency code and a CR or DR marker), and the text between. Amounts go to the rightmost amount column whose heading centre lies left of the amount's right edge. That holds whether the heading is aligned left, right, or centred over right-aligned figures, which is where a nearest-band rule fails. Dates and text go to the rightmost column that starts at or before them, or else the nearest. A CR or DR set apart from its amount stays with it; a lone dash is an empty cell.
3. **Rows.** A date in a date column starts a row when the line has an amount outside the balance column. A line without a date adds its text to the row above when it sits close under it, right of the date column, with no amount; this works across page breaks too. A line with a date but no amount is unreadable and counted. Lines before the heading are ignored. Opening-balance lines ("Balance B/F", "Beginning balance", "Previous statement balance", "Baki awal") are never rows; the first one gives the opening balance, also when printed under the rows by statements that list the newest row first. The table ends at a line that starts with a totals or closing-balance label and has an amount; "Balance C/F" ends only the page. A repeated heading on a later page continues the table, and its total line's figures under the debit and credit columns feed the totals check.
4. **Output.** A `StatementTable` (the former `CsvTable`): heading names plus cells per row, with the description's lines joined by " · ". From here, `StatementHeaders.detect`, Match columns, and the table parser treat a PDF table exactly like a CSV file (`ColumnImport`).
5. **Year.** Dates without a year resolve against the statement date when the text shows one ("Statement Date" or "Tarikh Penyata" followed by a full date), otherwise the latest full date in the file.
6. **Date order.** When a PDF table's dates fit both day-first and month-first (every day is 12 or less), the statement's other numeric dates, such as its statement date, decide; a bank writes its dates one way throughout. CSV files keep asking (Requirement 49).

### Direction rules

- `AmountColumns` gains `Balance(amount, balance)` and `ChargesUnlessCredit(amount)` beside `Signed` and `Split`. `AmountCell` records the marker it carried: minus, parentheses, DR, plus, CR, or none.
- For a PDF table with one amount column (Requirement 61): markers decide when present, including the one-kind rule, so a column where only credits carry CR becomes `ChargesUnlessCredit`. With no markers, a balance column decides. Otherwise Match columns opens.
- CSV detection keeps PRD §8.3's rule for one signed column; the new layouts are offered on Match columns.

### Match columns and Change columns

- UI.md §5.2's amount choice grows from two options to four: "Separate debit/credit", "One signed column", "Amount and balance columns", and "Charges unless marked CR". The balance option adds a "Balance column" dropdown.
- The Preview (UI.md §5.3) gains a "Change columns" text button for files read through columns. If rows were edited (a type, title, or category changed, or a row checked or unchecked), it first asks "Change columns? Your edits to these rows will be lost.", with Change columns and Cancel.
- Opened from Change columns, Match columns starts "Choose which column is which. Sample from your file:", and Back returns to the Preview as it was.
- UI.md itself is unchanged; these additions are recorded here.

### Stored layouts

- A new Room table, `statement_layouts`, arrives through `@AutoMigration(from = 2, to = 3)`, with the exported `3.json` committed. Columns: `id`, `kind` (`csv` or `pdf`), `signature` (the normalized heading names in order, joined with `|`), `date_column`, `description_column`, `amount_column`, `debit_column`, `credit_column`, `balance_column` (each a heading name, or null), `amount_layout`, `date_order`, `created_at`, and `last_used_at`. It is unique on (`kind`, `signature`).
- Columns are stored by heading name rather than position: the normalized name, numbered from its second appearance when one heading repeats it ("date#2"). The signature must match exactly, so a heading that changes in any way is a new layout, matched once.
- A layout is stored when an import is saved after Match columns or Change columns, and replaced on a later change. Discarding stores nothing. Saving with a stored layout updates its `last_used_at`. A stored layout that reads no rows opens Match columns with its choices.
- A first row that holds a date or an amount is data, not a heading, so no layout is stored for it.
- No statement content is stored. The table lives in the same app-private database, which is excluded from backup.

### Totals check

- `StatementTotals` looks for labelled figures in English and Malay: total debit(s) or jumlah debit, total credit(s) or jumlah kredit, total withdrawals, total deposits; opening, beginning, or previous (statement) balance, balance b/f, or baki awal; closing, ending, or new balance, or baki akhir. "Current balance" is left out, because summary boxes use it for other accounts.
- A label's figure is the first amount to its right on the line, or the amount under it within three lines, as in a summary box. A card balance marked CR is in credit and counts as negative.
- PDF files only: CSV files show neither message.
- It compares debits with the total debit, credits with the total credit, and closing minus opening with the rows' net amount. That last comparison accepts either sign, because a card statement's balance is money owed.
- A mismatch shows the warning with its difference, a full match shows the one-line confirmation, and finding nothing shows neither. Saving is never blocked.
- The Maybank readers' test-only self-checks become uses of the same check.

### Order and fallbacks

Bank-specific readers, then a stored layout, then the table reader with automatic detection, then Match columns (`PdfReaders`, `ImportViewModel`). The line reader runs when no heading is found or the heading has no rows. A bank-specific reader that reads no rows passes the file on. A PDF table whose automatic choices read no rows opens Match columns.

### Testing

- Synthetic PDFs drawn with columns at known positions, with invented data only, one per layout: savings with debit, credit, and balance columns; savings with one signed column and a balance; savings with unmarked amounts and a balance; a card statement with CR markers; posting and transaction dates; Malay-only headings; two-line bilingual headings; descriptions that continue across a page break; names aligned left over right-aligned figures; names centred over figures with the newest row first.
- Each fixture checks rows, types, dates, titles, unreadable counts, and the totals check. The Maybank fixtures keep passing unchanged.
- Stored layouts: save, reuse without Match columns, replace, discard, and a 2 → 3 migration test against the exported schemas.
- Performance: a 500-row positioned PDF reaches the Preview within Requirement 56.3's 5 seconds.
- The optional real-statement test (`FT_SAMPLE_PDF`) also runs the table reader, so statements from other banks can be checked without being committed.

## Error handling

| Failure | Detection | Behaviour |
|---|---|---|
| Corrupt or unopenable database at launch | `DatabaseHealth` | Blocking screen; the file is never touched. |
| Read failure after launch | flow `catch` | Home error card with Try again; navigation keeps working. |
| Storage full on a transaction write | `SQLiteFullException` | "Couldn't save. Your phone is out of storage. Nothing was changed."; draft kept. |
| Other transaction write failure | `SQLiteException` | "Couldn't save. Nothing was changed."; draft kept. |
| Delete failure | `SQLiteException` | "Couldn't delete. Nothing was changed."; screen stays. |
| Settings write failure | `SQLiteException` | "Couldn't save this setting."; control shows the stored value again. |
| Import commit failure | exception inside `withTransaction` | Whole batch rolled back; failure dialog; Preview kept. |
| File errors | `StatementSource`, parsers | The UI.md §5.1 messages, with Choose another file and Enter by hand. |
| PDF needs a password, or the password is wrong | `InvalidPasswordException` | Password screen; "That password didn't open the file." after a failed attempt; unlimited retries. |
| Process death during import | missing parsed data on restore | Back to Add; nothing was written. |

## Privacy and the manifest

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
          xmlns:tools="http://schemas.android.com/tools">
    <uses-permission android:name="android.permission.INTERNET" tools:node="remove" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" tools:node="remove" />
    <application
        android:name=".FinanceTrackerApp"
        android:allowBackup="false"
        android:dataExtractionRules="@xml/data_extraction_rules"
        android:theme="@style/Theme.FinanceTracker">
        <activity android:name=".MainActivity" android:exported="true"
                  android:screenOrientation="portrait"
                  android:windowSoftInputMode="adjustResize"
                  android:theme="@style/Theme.FinanceTracker.Splash"> … </activity>
    </application>
</manifest>
```

- `allowBackup="false"` stops Auto Backup to the cloud. On Android 12 and later it does not stop device-to-device transfer, so `data_extraction_rules.xml` excludes every domain under both `<cloud-backup>` and `<device-transfer>`. The database never leaves the sandbox (PRD §6).
- **`verifyManifestPermissions`** is a Gradle task wired into `check`. It reads each variant's merged manifest through the AGP variant API and fails on any `uses-permission` outside an allowlist (only AndroidX's app-private `${applicationId}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`), and on any service guarded by `BIND_NOTIFICATION_LISTENER_SERVICE`. Slice 3 adds the listener service to the allowlist and nothing else.
- Without the `INTERNET` permission, Android denies the app network sockets at the OS level, so "no connections" holds by construction, and the manual network check confirms it.
- **PDF passwords** stay in memory only while the file opens; they are never stored, logged, or put in saved state.
- **Logs:** only `AppLog` may call `android.util.Log`, and it accepts constant event names and counts only. R8 strips verbose, debug, and info logs from release builds. A JVM test scans `src/main` and fails on `android.util.Log` outside `AppLog`, on `println`, and on `java.net`, `okhttp`, or `HttpURLConnection` imports.

## Accessibility

- Rows use merged semantics with one spoken label ("Expense, Grocery, minus RM 42.10, 8 December, Groceries"). Icon buttons have content descriptions. Interactive elements keep the Material 48 dp minimum.
- Text sizes come from the Material type scale in `sp`. `SummaryHeader` stacks Income above Expenses when `fontScale ≥ 1.5`.
- Income is signalled by `+`, the spoken label, and colour; expense by `−` and the label. Colour is never the only cue.

## Testing strategy

| Level | Where | Covers |
|---|---|---|
| Unit (JVM) | `src/test` | `MoneyFormatter` (every example above, signs, 0- and 3-decimal currencies, locale grouping); `AmountInput` and `AmountRules`; month ranges and `Occurrence` (DST, zone change, leap February); `TitleNormalizer` and `DuplicateDetector` (each rule branch, the 7/8-character boundary, NBSP, case, hash match, all three sources); CSV reader, header detection, date and amount parsing; `ImportPlanner`; PDF line parser on synthetic text; contrast of the income tokens; the source scan. |
| Database (Robolectric, JVM) | `src/test` | Balance across months and when negative; month totals counting only the month, including the first and last day; list order and filter; deleting the only row; an edit that moves a row to another month; seeding and locale defaults; settings surviving a close and reopen of the database file (force-quit equivalent); `SQLITE_FULL` forced with `PRAGMA max_page_count` for single writes and for an import batch (zero rows left); unchecked rows absent; a second import of the same file adding zero rows; the corrupt-file test. |
| Compose UI (Robolectric) | `src/test` | Home states, form validation messages, detail source variants, delete flow, Settings with no sign-in, sync, or backup text, live theme switch, currency dialog, Match columns enablement, Preview states. |
| Instrumented | `src/androidTest`, AVD | Requested permissions at runtime exclude `INTERNET` and the rest; an end-to-end flow (add, import a fixture CSV through a file URI in app storage, change currency, recreate); a helper that seeds 5,000 rows for the performance check. |

All unit and database tests run with `gradlew testDebugUnitTest`. Test fixtures use invented data only; no real statements go in the repository (PRD §15 Q4).

- **Maybank fixtures:** a synthetic statement that copies the sample's structure with invented names, references, and amounts: several pages with headers and footers, a row continued across a page break, glued lines, `+` and `-` rows, a refund, location-only rows, and consistent beginning, ending, and total figures. The tests generate it both as extracted text (for the layout parser) and as a PDF written with PDFBox, plus a password-protected copy (PDFBox `StandardProtectionPolicy`) for the password flow.
- **Optional check against your real statement:** a test reads a PDF path and password from the environment variables `FT_SAMPLE_PDF` and `FT_SAMPLE_PDF_PASSWORD`, runs the Maybank layout, and asserts the totals self-check. It is skipped when the variables are unset, and nothing from the file is written or committed. Point it at a copy kept outside the project folder.

**Manual checks** run at the checkpoints of slices 1 and 4:

1. **Offline end to end (Requirements 22, 24, 25):** fresh install with airplane mode on; add a transaction; import a CSV from Downloads; change currency; `adb shell am force-stop com.normans.financetracker`; reopen and confirm all three changes. Confirm logcat shows no network errors, and the Network Inspector (or `adb shell dumpsys netstats detail` for the app's UID) shows no traffic.
2. **Cold start (Requirement 56.1):** release build with 5,000 seeded rows; read the "Fully drawn" time logged through `ReportDrawnWhen`; target under 2 s. The AVD gives a first reading; a real mid-range phone gives the one that counts.
3. **Large text and TalkBack:** font scale 200 % and a TalkBack pass over Home, Add, Detail, and Preview.

## Slice 3 handoff (notification capture)

Built later from `agents/claude-code.md`, which says to follow the existing Room models and Compose screens.

- **Already in place after slices 1 and 2:** the `transactions` columns `source = notification`, `source_app`, `notification_key`, and `source_hash`; the settings fields `capture_enabled` and `capture_app_ids`; `LedgerRepository` insert and update; the "Captured" glyph and "via {app}" in `TransactionRow`; the "Captured from {app} notification · posted …" source block on the detail screen; `TransactionForm`, which the review Save… flow reuses.
- **Slice 3 adds:** the `NotificationListenerService` and its manifest entry; a `<queries>` launcher intent for the app list; a `review_items` table through `@AutoMigration(from = 1, to = 2)` (package, app label, post time, created time, notification key, raw title and text, reason, amounts found, direction and merchant guesses, and the time the item was added, for the 30-day purge); the on-device parser; the Payment capture section in Settings, the Payment apps screen, the Needs review screen, and the Home review banner; the 30-day purge; and one allowlist entry in `verifyManifestPermissions`. Still no `INTERNET`, SMS, or cloud parsing.
- **Decided in the review on 2026-12-11:**
  - **Notification identity.** A captured notification is identified by its key plus its created time (Android `Notification.when`, the timestamp shown in the notification shade). A delivery with the same key and created time updates that row, and the row's time follows the latest post time, as PRD §10 says for edits. The same key with a different created time is a new payment, so an app that reuses one notification ID for every payment gets one row per payment. The two-minute rule (same app, amount, and normalized title) still applies. `StatusBarNotification.postTime` can't serve as the created time, because it changes on every update.
  - **First parser set: Maybank.** Two samples, with names, amounts, account digits, and references replaced:

    | Notification title | Notification text | Ledger row |
    |---|---|---|
    | Maybank2u: Transfer | You’ve transferred RM 12.50 to your own account ending 0000. Did not perform this… | Expense, 1250 minor units, titled "Own account ending 0000" |
    | Maybank2u: Scan & Pay | You’ve transferred RM 25.00 to AHMAD BIN ALI. REF: 123456789Q. | Expense, 2500 minor units, titled "AHMAD BIN ALI" |

    "You’ve transferred RM … to …" is money out; `agents/claude-code.md`'s direction words don't include "transferred", so the Maybank parser adds it. The title is the counterparty after "to". When the counterparty is the person's own account, the title says so and keeps the account ending, as the person asked. Only RM amounts count, so account endings and the REF are not amounts. Accept both ’ and ' in "You’ve". The first sample was cut off after "Did not perform this"; the parser needs only the first sentence.
- **Still open for slice 3:**
  - Maybank's money-in wording (sample received 2026-12-30): "You've just received RM … from … REF: …" under the title "Maybank2u: Money Sent". A provider rule reads it as income. Other incoming payments rely on the PRD's generic words (received, refund, credited, incoming) and go to Needs review when those don't match.
  - Which Maybank app posts these notifications, and its package name, to confirm on the person's phone.
  - Optional, needs the person's approval because it extends PRD §10: Maybank statements show a reference such as `123456789Q` on QR transfer rows, in the same format as the notification's REF. If the values match for the same payment (not yet checked), storing the REF on captured rows would let a statement import flag the matching row even when the titles differ. Own-account transfers carry no such reference in the statement, so an import can't flag them; the person unticks them in the Preview.

## Open questions

1. **CSV import.** You download statements only as PDF. CSV import (slice 4) stays in the plan because the PRD and `agents/kiro.md` require it, and the PDF import reuses its Preview, duplicate check, and atomic save. Drop it only if you confirm.

2. **Other banks for slice 6.** Which banks should the table reader be tested on first? Their real statements, shared like the Maybank ones and never committed, are the only way to confirm it reads them.

The review answered the earlier questions on bank formats, PDF passwords, time zones, and picker file types; the answers are in "Decisions from the spec review" above.
