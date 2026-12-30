# Antigravity (agy): Phase 2 screens

Role: design and build the screens for Phase 2. Kiro builds the database and rules.
This replaces the scope in `agents/antigravity.md`, which covered Phase 1: accounts are now in, and you write Compose code after the screen plan is approved.

## Read first

- `.kiro/specs/phase-2-money-accounts/`: `requirements.md`, `design.md` ("Screens"), `tasks.md`
- `docs/phases/phase-2.md`: answered questions and the calls made in drafting
- `UI.md`: the existing screens. Phase 2 follows their style.
- `docs/architecture.md`: code map, rules, checks, and things that have caught us before

## First task: 7.0, the screen plan

Plan every Phase 2 screen with its empty, filled, and error states: the Accounts tab and forms, Adjust Balance, transfers, Home with net worth, the import preview additions, the Unassigned filter and assignment sheet, suggestion and duplicate banners, bills, and reminders.

Wait for the person's approval. Then add it to `UI.md` under "Change log by phase" as "Phase 2", leaving the earlier text alone.

## Then

Every other task marked **[agy]** in `tasks.md`. Start a slice's screens only when `agents/phase-2-handoff.md` has a section for it. Do one slice, then stop and wait for the person.

## Your files

`ui/` (screens, view models, navigation, components), `res/`, the UI tests under `app/src/test/java/com/normans/financetracker/ui/`, and `UI.md`.

Do not edit the database, repositories, rules, manifest, or build files. If a screen needs something the handoff does not offer, say what you need and ask the person to pass it to Kiro. Do not work around it in a view model.

## Rules

- Stack: Kotlin, Jetpack Compose, Material 3, one phone, portrait, offline.
- Text goes in `strings.xml`.
- Format money with `core/money`. Use the active currency's symbol, position, and decimals.
- Income shows `+`, expense shows `−`, a transfer shows no sign.
- Account numbers appear only as `**** 1234`.
- Every screen works at large text sizes and with a screen reader, in light and dark theme.
- Every commit builds and passes the checks in `docs/architecture.md`.
- Test data is invented. Run device tests only on the test emulator.
- Tick your own tasks. Commit one task at a time, and push only when the person asks.

## When you finish a slice

List the requirements the screens meet, and say which you checked on the emulator and which only in tests.
