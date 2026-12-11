# Slice 3 handoff: payment-notification capture

For Claude Code, together with `agents/claude-code.md`. Written by Kiro on 2026-12-11 at commit `53c9230`, and updated the same day with the person's slice 3 decisions.

Slices 1, 2, 4, and 5 are built and committed: the ledger and Home, Settings, CSV import, and PDF import. Slice 3 is specified but has no code. This file lists what already exists, where slice 3 plugs in, how to run the checks, and the person's decisions. If it disagrees with `PRD.md` or `agents/claude-code.md`, follow those, except for "Decisions from the person" below: those came later and replace PRD §10's notification-key rule and extend the direction words in `agents/claude-code.md`.

## Read first

- `agents/claude-code.md`, then `PRD.md` §8.2, §10, §11, and the notification rows in §12.
- `UI.md` §6 (Payment capture states), §6.2 (Payment apps), and §7 (Needs review).
- `.kiro/specs/finance-tracker/tasks.md`, task 3: subtasks 3.1–3.5 and acceptance tests AT-3.1 to AT-3.17.
- `.kiro/specs/finance-tracker/requirements.md`: Requirements 5–9, 21, 23, 35–40, 55.5, and 59. Requirement 10 (iOS) does not apply; this is an Android-only app.
- `.kiro/specs/finance-tracker/design.md`, section "Slice 3 handoff".

## Already in place

Paths are under `app/src/main/java/com/normans/financetracker/`.

| What | Where |
|---|---|
| `transactions` columns `source` (value `notification`), `source_app`, `notification_key`, and `source_hash`; the last two are indexed | `data/db/Entities.kt` (`TransactionEntity`); schema in `app/schemas/com.normans.financetracker.data.db.AppDatabase/1.json` |
| Settings fields `capture_enabled` (default off) and `capture_app_ids` (comma-separated package names, default empty), read as `AppSettings.captureEnabled` and `captureAppIds`. `SettingsDao` has no setters for them yet. | `data/db/Entities.kt` (`SettingsEntity`), `data/SettingsRepository.kt` |
| Ledger writes: `runWrite` maps a full disk to `WriteResult.StorageFull`. `addManual` always writes `source = manual`; `update` keeps `source` and its links. | `data/LedgerRepository.kt` |
| PRD §10 title normalization: trim, collapse whitespace (including U+00A0), case-fold | `statement/Duplicates.kt` (`TitleNormalizer.normalize`) |
| Exact amount parsing: `AmountParsing.parse(raw, decimalSeparator)`, then `toMinor(value, decimals)`, which rejects lost digits and amounts over 12 digits | `statement/Parsing.kt` |
| Injectable clock `TimeSource` and `Occurrence(instant, utcOffsetMinutes, localDate)`. For a post time: `val z = postTime.atZone(time.zone())`, then `Occurrence(postTime, z.offset.totalSeconds / 60, z.toLocalDate())`. | `core/time/Time.kt` |
| Captured rows on screen: "via {app}" and a bell glyph on Home; "Captured from {app} notification · posted …" on the detail screen | `ui/components/Components.kt` (`TransactionRow`), `ui/detail/Detail.kt` |
| An unused slot for the Home review banner: `HomeScreen(banner = …)` | `ui/home/HomeScreen.kt` |
| The shared form, with Add (`editId = null`) and Edit only. Needs review → Save… needs a third mode: prefilled fields, amount chips, `source = notification`, and deleting the review item in the same database transaction. | `ui/form/TransactionFormViewModel.kt`, `TransactionForm.kt`, `FormScreens.kt` |
| Manual dependency injection. A service reaches it with `(applicationContext as FinanceTrackerApp).container`. | `AppContainer.kt`, `FinanceTrackerApp.kt` |
| Type-safe navigation routes | `ui/navigation/Routes.kt`, `ui/navigation/AppNavHost.kt` |
| Settings sections: Profile, Appearance, Currency, Categories, About. UI.md §6 puts Payment capture between Categories and About. | `ui/settings/SettingsScreens.kt` |
| `AppLog`, the only allowed logger (constant event names only). `PrivacyGuardTest` fails on `android.util.Log` anywhere else, on `println`, on network imports, and on putting `.message`, amounts, titles, or text into `AppLog` calls. | `core/log/AppLog.kt`, `app/src/test/java/com/normans/financetracker/PrivacyGuardTest.kt` |

## What slice 3 adds

These come from tasks 3.1–3.3; the tasks file has the full lists.

- A `review_items` table through `@AutoMigration(from = 1, to = 2)`. Bump `AppDatabase` to version 2 and commit the exported `2.json`. Never add `fallbackToDestructiveMigration`: PRD §12 forbids replacing the database, which is why `NonDestructiveOpenHelperFactory` exists.
- The `NotificationListenerService` and its manifest entry: guarded by `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE`, exported, with the `android.service.notification.NotificationListenerService` intent filter.
- A `<queries>` element with the MAIN/LAUNCHER intent, so the Payment apps screen can list installed apps. Don't use `QUERY_ALL_PACKAGES`; `InstalledPermissionsTest` fails on it.
- In `app/build.gradle.kts`, change `allowNotificationListener.set(false)` to `true`. That is the only change to `verifyManifestPermissions`, because slice 3 needs no new `uses-permission`.
- `SettingsDao` setters for the two capture fields, the Payment capture section, the Payment apps screen, the Needs review screen, the Home banner, and the 30-day purge. The app doesn't use WorkManager (design.md, "Not used"), so the purge needs another trigger, such as the listener connecting or Needs review opening.
- The UI.md §6 and §7 wording, added to `app/src/main/res/values/strings.xml`.

## Rules the build already enforces

- `minSdk` is 26. Lint's NewApi check fails the build on newer Java APIs; slices 1 and 4 hit `LocalDate.ofInstant` (API 34) and `BigInteger.longValueExact` (API 31).
- No `INTERNET`, SMS, accounts, or analytics. `verifyManifestPermissions` and `InstalledPermissionsTest` check this.
- Amounts are `Long` minor units. Parse them with `AmountParsing` and `BigDecimal`, never `Float` or `Double`.
- Raw notification text lives only in `review_items`. It is never logged, and it is deleted on save, dismiss, or purge.

## Build and test

- `java` on PATH is 1.8, so set `JAVA_HOME` before using the wrapper (Git Bash): `export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"`.
- Checks: `./gradlew testDebugUnitTest lintDebug verifyManifestPermissions`. Also run `./gradlew assembleRelease`, because R8 runs only in release builds.
- Instrumented tests: use the Pixel 3a AVD, started read-only, never the Pixel 10 Pro AVD. The person uses the app on the Pixel 10 Pro, and `OfflineEndToEndTest` deletes the app's database.

  ```bash
  "$LOCALAPPDATA/Android/Sdk/emulator/emulator.exe" -avd Pixel_3a_API_36_extension_level_17_x86_64 \
    -port 5580 -read-only -no-snapshot-save -no-window -no-audio -gpu swiftshader_indirect &
  ANDROID_SERIAL=emulator-5580 ./gradlew connectedDebugAndroidTest
  "$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe" -s emulator-5580 emu kill
  ```

- Notification access can be granted from the shell in instrumented tests: `adb shell cmd notification allow_listener com.normans.financetracker/<service class>`.
- Test helpers in `app/src/test/java/com/normans/financetracker/`: `data/TestDb.kt` (in-memory database seeded with MYR, clock fixed at Wed 9 Dec 2026, 11:43, Kuala Lumpur), `MainDispatcherRule.kt`, and `ui/UiTestSupport.kt` (`TestTheme`, `listRow`).
- `agents/claude-code.md` asks for fake notification payloads. Following design.md's pattern, the parser can stay pure Kotlin, so most tests run as plain JVM tests, with a thin test for the service itself.
- Things that cost time in earlier slices:
  - Room runs on its own threads. Wait in real time with `withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(5_000) { … } }`, not in `runTest`'s virtual time.
  - Robolectric's default locale is en-US, so an app launched under Robolectric seeds USD. `TestDb` seeds MYR.
  - Compose tests of lazy lists need a phone-size screen: `@Config(qualifiers = "w411dp-h891dp-xxhdpi")`.
  - AT-3.14's "nothing logged" check can read Robolectric's `ShadowLog`.
  - A full disk can make SQLite roll back on its own and hide the original error. `ImportRepository.commit` records `SQLiteFullException` inside the transaction for that reason; reuse the pattern for multi-statement writes.

## Decisions from the person (2026-12-11)

1. **Maybank first** (Requirement 59). Two samples, with names, amounts, account digits, and references replaced:

   | Notification title | Notification text | Ledger row |
   |---|---|---|
   | Maybank2u: Transfer | You’ve transferred RM 12.50 to your own account ending 0000. Did not perform this… | Expense, 1250 minor units, titled "Own account ending 0000" |
   | Maybank2u: Scan & Pay | You’ve transferred RM 25.00 to AHMAD BIN ALI. REF: 123456789Q. | Expense, 2500 minor units, titled "AHMAD BIN ALI" |

   "You’ve transferred RM … to …" is money out; `agents/claude-code.md`'s direction words don't include "transferred", so the Maybank parser adds it. The title is the counterparty after "to". For the person's own account, the title says so and keeps the account ending. Only RM amounts count, so account endings and the REF are not amounts. Accept both ’ and ' in "You’ve".
2. **A notification's identity is its key plus its created time.** The created time is the notification's own timestamp, `Notification.when`. The same key and created time update that row, and the row's time moves to the latest post time. The same key with a different created time is a new payment. The two-minute rule still applies. Don't use `StatusBarNotification.postTime` as the created time; it changes on every update.

## Still open

- Maybank's money-in wording: no sample yet. Until one arrives, incoming payments rely on the PRD's generic words (received, refund, credited, incoming) and go to Needs review when those don't match.
- Which Maybank app posts these notifications, and its package name. Confirm on the person's phone.
- Optional, only with the person's approval because it extends PRD §10: Maybank statements show a reference such as `123456789Q` on QR transfer rows, in the same format as the notification's REF. If the values match for the same payment (not yet checked), storing the REF on captured rows would let a statement import flag the matching row even when the titles differ.

## Done means

- Tasks 3.1–3.5 are complete, and AT-3.1 to AT-3.17 exist as tests and pass (AT-3.13 on the Pixel 3a AVD).
- The checks above and `assembleRelease` pass.
- Each PRD §8.2 acceptance bullet is walked through with the test that proves it, as `agents/claude-code.md` asks. Bullet 6 (iOS) does not apply.
- The work is committed to the local repository (branch `master`, no remote).
