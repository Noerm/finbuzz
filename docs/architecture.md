# Architecture and working rules

Applies to every phase. Package: `com.normans.financetracker`, in `app/src/main/java/`. Kotlin, Jetpack Compose with Material 3, Room on SQLite, minSdk 26, compileSdk 37.1, targetSdk 36.

## Code map

| Package | What it holds |
|---|---|
| `core/money` | Currency catalogue, money formatting, amount text input |
| `core/time` | Time source, local-date and month rules, date display |
| `core/log` | Logging that never writes statement or notification content |
| `domain` | Enums stored in the database (type, source, theme, week start, review reason) |
| `data/db` | Room entities, DAOs, `AppDatabase`, seeding, and the open helper that never deletes a corrupt file |
| `data` | Repositories: ledger, settings, categories, imports, review queue, stored layouts |
| `notification` | Listener service, notification parser and provider rules, capture processor |
| `statement` | Shared table model and column names, parsing of dates and amounts, duplicate detection, totals check, stored layouts |
| `statement/csv` | CSV decoding and splitting |
| `statement/pdf` | PDF text and word positions, the table reader, the Maybank readers, the line reader |
| `ui/*` | One folder per area: home, detail, form, settings, statement (import), capture (Needs review), navigation, theme, components |
| `AppContainer.kt` | Manual dependency injection: one instance of each repository |

Strings are in `res/values/strings.xml`. Database schemas are exported to `app/schemas/`.

## Rules every phase keeps

- **Offline.** The manifest has no `INTERNET` permission, and `verifyManifestPermissions` fails the build if one appears.
- **Exact money.** Amounts are `Long` minor units. No `Float` or `Double` for money.
- **Confirm before writing imports.** Nothing from a statement reaches the ledger before the person saves the Preview, and the save is one database transaction.
- **No destructive database changes.** Add a Room version with an `AutoMigration` or a written migration, export the schema, and add a test that an older database keeps its rows (`MigrationTest`).
- **No real data in the repository.** Test data is invented. Real statements, notifications, names, and account numbers stay outside the repository. Before each commit, search the staged files for the real details you have shared; keep that list somewhere outside the repository.
- **Small commits.** One slice or task per commit, with the spec updated in the same change.

## Checks every slice must pass

```
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"   # java on PATH is 1.8
export ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"                  # or set sdk.dir in local.properties
./gradlew :app:testDebugUnitTest :app:lintDebug verifyManifestPermissions :app:assembleRelease --continue --console=plain
```

Unit test results are in `app/build/test-results/testDebugUnitTest/`.

Device tests run **only on the test emulator**, `finbuzz_test` (an empty Android 36 `google_apis` x86_64 AVD), started headless. It replaces `Pixel_3a_API_36_extension_level_17_x86_64`, which no longer exists. `OfflineEndToEndTest` deletes the app's database, so never run them on a phone or emulator that holds real data.

```
emulator -avd finbuzz_test -port 5580 -no-snapshot -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect
ANDROID_SERIAL=emulator-5580 ./gradlew :app:connectedDebugAndroidTest
adb -s emulator-5580 emu kill
```

Wait until the emulator has settled before timing tests; the first minutes after boot are slow.

## Things that have caught us before

- Room needs real-time waits in unit tests: run them in `withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(...) }`.
- Robolectric runs in the en-US locale, so a launched app seeds USD; `TestDb` seeds MYR. Lazy-list Compose tests need `@Config(qualifiers = "w411dp-h891dp-xxhdpi")` and `compose.waitForIdle()` before `waitUntil`.
- Under Robolectric, a text field inside a dialog never goes idle when the test sets width and height qualifiers ("Compose did not get idle", then the run can hang). Use `@Config(qualifiers = "xxhdpi")` for those tests.
- Work that resumes on the main looper after a database thread is not always run by `waitUntil`. When waiting for a callback or a view model value, idle the looper inside the condition: `shadowOf(Looper.getMainLooper()).idle()`.
- minSdk 26: avoid `LocalDate.ofInstant` and `BigInteger.longValueExact` (lint `NewApi`).
- In a Kotlin raw string, a literal `$` is written `${'$'}`.
- Inside a property getter, `field` is the backing field. Name properties `headerField`, not `field`.
- Record `SQLITE_FULL` inside the transaction; SQLite's own rollback hides the original error.
- A PDF extractor splits text runs where the PDF draws spaces; the word reader splits them again at spaces so words carry their own positions.
