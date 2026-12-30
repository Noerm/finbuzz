# finbuzz

Finance Tracker: an offline Android app for tracking income and expenses, with a notification capture mode.

**Status: Phase 1 complete (2026-12-11).** Every task in `.kiro/specs/finance-tracker/tasks.md` is done.

## Phase 1 features

- **Ledger:** add, edit, and delete income and expenses, grouped by month, with a running balance, categories, and a currency setting. Amounts are stored as whole minor units.
- **Works offline:** the app has no internet permission, and all data stays on the phone.
- **Statement import:** CSV and PDF files, from any bank, savings account or credit card.
  - PDF tables are rebuilt from where each word sits on the page, so no bank-specific code is needed. Maybank savings and card statements keep their own readers.
  - Password-protected PDFs ask for the password and never store it.
  - English and Malay column names. Money in or out comes from separate columns, signs, DR/CR markers, or the running balance.
  - When the app can't tell which column is which, Match columns asks, and remembers the answer for that bank's next statement.
  - The Preview checks the rows against the statement's printed totals, flags possible duplicates, and writes nothing until you confirm.
- **Notification capture:** reads notifications from the payment apps you select, with extra rules for Maybank transfers. A clear RM payment is saved to the ledger when your currency is MYR. Messages that mention a TAC, OTP or other security code are ignored and never stored, and so are approval prompts and promotions with no amount. Anything else it reads, such as an unclear, failed or requested payment, waits in Needs review.

## Phase 2 so far

- **Accounts:** savings, current, cash, e-wallet, credit card, loan and BNPL accounts, each with a balance that starts from a figure you state. Transactions can be assigned to an account, Adjust Balance corrects the figure without counting as income or expense, and accounts can be archived or deleted. Only the last four digits of an account number are kept.
- Transfers, net worth, matching notifications to accounts, and recurring bills are not built yet.

## Known limits in Phase 1

- Only statements from made-up banks and Maybank samples have been tested. Statements from other banks may need Match columns or a fix.
- Notification capture is checked by tests and a few emulator runs, not against many real notifications.
- Capture reads RM amounts only, and has wording rules for Maybank alone.
- Own-account transfers are titled "Own account ending …". Matching a transfer's REF number to avoid double entries is not built.
- The release APK is signed with the debug key. It is for your own phone, not for sharing or the Play Store.
- A few tests fail occasionally and pass on rerun. The 500-row PDF timing test can miss its 5-second limit on a busy emulator.

## Build

Kotlin, Jetpack Compose, Room. Android 8.0 (API 26) or newer.

Gradle needs a JDK and the Android SDK. In Git Bash on Windows:

```
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
export ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"   # or set sdk.dir in local.properties
./gradlew :app:testDebugUnitTest :app:lintDebug verifyManifestPermissions :app:assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. Instrumented tests (`:app:connectedDebugAndroidTest`) should run on an emulator, not on a phone you use, because one test deletes the app's database.

## Documentation

The project grows in phases. Start with [`docs/README.md`](docs/README.md).

- [`docs/ROADMAP.md`](docs/ROADMAP.md): phases, and candidates for Phase 2
- [`docs/phases/phase-1.md`](docs/phases/phase-1.md): what Phase 1 delivered and how to check it
- [`docs/architecture.md`](docs/architecture.md): code map, working rules, and checks
- `PRD.md` and `UI.md`: product and screen rules
- `.kiro/specs/finance-tracker/`: Phase 1 requirements (1–65), design, and tasks
