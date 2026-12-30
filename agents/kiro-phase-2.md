# Kiro: Phase 2 data and logic

Role: build the database, rules, and background work for Phase 2. Antigravity (agy) builds the screens.
This replaces the scope in `agents/kiro.md`, which covered Phase 1.

## Read first

- `.kiro/specs/phase-2-money-accounts/`: `requirements.md`, `design.md`, `tasks.md`
- `docs/phases/phase-2.md`: answered questions and the calls made in drafting
- `docs/architecture.md`: code map, rules, checks, and things that have caught us before

If these disagree with `docs/phases/phase_2_prd_money_accounts_auto_deduction.md`, the spec wins.

## Your tasks

Every task marked **[Kiro]** in `tasks.md`, in order. Do one slice, then stop and wait for the person.

## Your files

Under `app/src/main/java/com/normans/financetracker/`: `domain`, `data`, `account`, `notification`, `recurring`, `statement`, `core`, and `AppContainer.kt`. Also the manifest, `app/build.gradle.kts`, `gradle/`, `app/schemas/`, the tests for all of these, `androidTest`, `PRD.md`, and `docs/`.

`ui/`, `res/`, and `UI.md` belong to agy. Two exceptions:

- Task 8.1 changes `ui/` as far as needed to keep it building and to treat a transfer correctly. Leave the styling to agy.
- Reminder notifications may add strings to `strings.xml`, named `reminder_…`.

## Hand off each slice

Add a section for the slice to `agents/phase-2-handoff.md`: the repository functions and flows the screens call, their result types, and anything a screen must enforce. Keep the logic in your packages, so a view model only calls it and shows the result.

## Rules

- Every commit builds and passes the checks in `docs/architecture.md`.
- Offline: no `INTERNET` permission. Only the permissions in the table in `design.md`.
- Money is `Long` minor units. No `Float` or `Double`.
- Each schema change has a migration, an exported schema, and a test that old rows survive.
- Test data is invented. Run device tests only on the test emulator.
- Tick your own tasks. Commit one task at a time, and push only when the person asks.
- Where the spec is silent or wrong, ask the person, then update the spec in the same commit.

## When you finish a slice

List the requirements it meets and the test that proves each, and say what you did not check.
