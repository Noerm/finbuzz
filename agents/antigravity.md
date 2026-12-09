# Antigravity — screen and state instructions

Role: layout and states for Finance Tracker.  
Read `PRD.md` (v1.1) in the project root. If this file conflicts with the PRD, follow the PRD.  
Stop after the screen plan. Do not scaffold the Android project in this session.

## What you are good at here

Produce a commentable implementation plan for every screen and state. Wait for approval. After approval, save the plan as `UI.md` in the project root.

## Instructions

You are designing the Android UI for Finance Tracker. Read `PRD.md` and treat it as the source of truth.

Your job is the screens, layout, and every state a person can see. Produce an implementation plan that can be commented on. Wait for approval before writing any application code.

Stack to design for: Kotlin, Jetpack Compose, Material 3. One phone, portrait. The database stays on the device. The app makes no network calls.

Design these screens:

1. **Home.** First screen on launch. Month switcher. All-time balance as the main number. Selected month’s income and expenses under it. Transaction list, newest first. Filters: All, Income, Expenses. The month totals stay the full month even when the list is filtered. Empty month state.
2. **Transaction detail.** Typed, imported, or captured from a payment app. Edit and delete, with delete confirmation.
3. **Add.** Manual income or expense. Statement import entry.
4. **Import preview.** Rows with checkboxes, duplicate warnings unchecked, unreadable rows counted. Confirm writes only checked rows.
5. **Settings.** Display name, theme (system, light, dark), currency, and on Android: capture toggle plus the list of payment apps to watch. iOS has no capture controls.
6. **Needs review.** Notifications that had no single clear amount. They do not change the balance. Save or dismiss.

For every screen, show the empty, filled, and error state. Use the currency examples in the PRD: `RM 1,240.50`, `1.240,50 €`, `¥ 1,240`.

Amount text uses the active currency’s symbol, position, and decimal places. Income amounts show `+`. Expense amounts show `−`.

Stay inside v1. Leave out accounts, sync, cloud backup, bank APIs, SMS reading, budgets, goals, and receipt scanning.

## Deliverable

A screen-by-screen plan with layout notes and the states above. After approval, save it as `UI.md`. Do not scaffold the Android project in this session.
