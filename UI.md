# Finance Tracker — UI: Screens & States

Source of truth: `PRD.md` v1.1. Stack: Kotlin, Jetpack Compose, Material 3, one phone, portrait, no network.
Scope: Phase 1. No accounts, sync, cloud backup, bank APIs, SMS, budgets, goals, or receipt scanning. Changes made by later phases are in the change log at the end of this file.

> [!NOTE]
> Status: approved 2026-12-09. Open questions in §9 keep their drafted defaults unless revised.

---

## 0. Navigation map

```mermaid
flowchart TD
    Launch["App launch"] -->|DB ok| Home
    Launch -->|DB corrupt| Corrupt["Blocking error screen"]
    Home -->|tap row| Detail["Transaction detail"]
    Detail -->|Edit| Edit["Edit form (same as Add)"]
    Home -->|empty-state button| Add
    Home -->|review banner| Review["Needs review"]
    Add -->|Import statement| Picker["System file picker"]
    Picker --> Parsing["Reading statement..."]
    Parsing -->|CSV ambiguous| Mapping["Column mapping"]
    Parsing -->|ok| Preview["Import preview"]
    Mapping --> Preview
    Preview -->|Save| ImportResult["Home + import result sheet"]
    Settings --> Currency["Currency picker"]
    Settings --> Apps["Payment apps (Android)"]
    Settings --> Review
    Settings --> Categories["Categories (rename / hide)"]
    Review -->|Save| ReviewForm["Prefilled transaction form"]
```

**Bottom navigation bar** (Material 3 `NavigationBar`): **Home · Add · Settings**. Visible on the three tab roots only. Pushed screens (Detail, Edit, Mapping, Preview, Needs review, Currency, Payment apps, Categories) hide it and show a back arrow in the top app bar.

Home is the start destination on every launch. Back from any tab root goes to Home. Back from Home exits the app.

---

## 1. Shared building blocks

| Component | Purpose / rules |
|---|---|
| `MoneyText` | Formats `amount_minor` with the active currency: symbol, symbol position, and decimal places from the currency. Digit grouping follows the phone locale. Income gets `+`, expense gets `−` (U+2212, not a hyphen). Balance gets a sign only when it is negative. Examples: `RM 1,240.50`, `1.240,50 €`, `¥ 1,240`, `+RM 800.00`, `−RM 42.10`, `−¥ 320`. |
| `MonthSwitcher` | `‹  December 2026  ›`. Both arrows always enabled, so future months are allowed. When the month is not the current one, a **Today** text button appears to jump back. |
| `SummaryHeader` | All-time balance as the main number, with the selected month's Income and Expenses under it. |
| `TransactionRow` | Leading: category icon, or a generic icon. Headline: title. Supporting line: `Tue 8 Dec · Groceries · via GrabPay`. Trailing: signed `MoneyText`. A small source glyph marks *imported* or *captured* rows. Typed rows have no glyph. |
| `TransactionForm` | One form reused by Add, Edit, and Needs review → Save. |
| `ConfirmDialog` | Material 3 `AlertDialog` for delete, currency change, and discarding an import. |
| Income / expense colour | Income uses a green token tuned for contrast in light and dark. Expense uses the default `onSurface`. The sign and the accessibility label always carry the meaning, so colour is never the only cue (PRD §13). |

**Accessibility:** touch targets are at least 48 dp, every icon button has a content description, and all text uses `sp` so it scales. Rows read aloud as one label, for example "Expense, Grocery, minus RM 42.10, 8 December, Groceries". At large font sizes the Income/Expenses pair in the summary stacks vertically instead of sitting side by side.

---

## 2. Global / app-level states

| State | Behaviour |
|---|---|
| **First launch** | Creates the DB, seeds categories, and picks the currency from the phone locale (MYR if the region can't be mapped). Opens Home in its empty state. There is no onboarding and no sign-in. |
| **Corrupt DB on launch** | Full-screen, blocking. Icon plus "Finance Tracker can't open its data." Body: "Your data file was left untouched. Reinstalling the app will delete it." Single button: **Close app**. There is deliberately **no "Start fresh" button**, because PRD §12 forbids replacing the file. |
| **Low storage on write** | Snackbar: "Couldn't save. Your phone is out of storage. Nothing was changed." The draft or import preview stays on screen so the person can retry. |
| **Theme change** | Applies live through the Compose theme state, with no restart. |

---

## 3. Home

```text
┌─────────────────────────────────┐
│ Alex                            │  ← greeting; "Your money" when name blank
│ ‹   December 2026   ›   [Today] │
│ ┌─────────────────────────────┐ │
│ │ Balance                     │ │
│ │ RM 1,240.50                 │ │  ← displaySmall, all-time
│ │ ─────────────────────────── │ │
│ │ Income        Expenses      │ │
│ │ +RM 800.00    −RM 559.50    │ │  ← selected month only
│ └─────────────────────────────┘ │
│ ⚠ 3 notifications need review › │  ← Android, only when count > 0
│ [ All ][ Income ][ Expenses ]   │  ← SegmentedButton
│ ─────────────────────────────── │
│ 🛒 Grocery           −RM 42.10  │
│    Tue 8 Dec · Groceries · ⓝ    │
│ 💼 Salary           +RM 800.00  │
│    Mon 7 Dec · Salary · ⓘ       │
│ 🚌 Transit            −RM 3.20  │
│    Mon 7 Dec · Transport        │
├──────────┬──────────┬───────────┤
│   Home   │   Add    │ Settings  │
└──────────┴──────────┴───────────┘
```

**Layout notes**
- The header (greeting, month switcher, summary card, review banner, filter) scrolls away with the list, inside one `LazyColumn`. The filter bar is a sticky header so it stays reachable. The list is virtualised to handle 5,000 rows (PRD §13).
- Newest first, sorted by `occurred_at` in the local timezone.
- Switching month changes the list and the Income/Expenses figures. **The balance never changes** when switching month.
- The filter only affects the list. **Income/Expenses always show the full month** (PRD §8.1).
- After Add, Edit, Delete, or Import, Home recomposes from a DB `Flow`, so nothing is reloaded by hand.

**Currency variants of the summary card**

| Currency | Balance | Income | Expenses |
|---|---|---|---|
| MYR | `RM 1,240.50` | `+RM 800.00` | `−RM 559.50` |
| EUR (symbol after, de locale) | `1.240,50 €` | `+800,00 €` | `−559,50 €` |
| JPY | `¥ 1,240` | `+¥ 800` | `−¥ 559` |

**States**

| State | What shows |
|---|---|
| **Filled** | As in the wireframe. |
| **Empty month** (no rows, or a future month) | Summary card is still visible, with the all-time balance, `+RM 0.00`, and `−RM 0.00`. The list area shows "No transactions this month" and an **Add transaction** button that opens the Add tab, prefilled with a date in the selected month. |
| **Empty filter** (month has rows, but none match the filter) | "No income this month" (or "No expenses this month") with a **Show all** text button. This is a separate state from an empty month. |
| **Empty ledger** (first launch) | Balance `RM 0.00`, plus the empty-month state. |
| **Negative balance** | `−RM 120.00` in the balance slot, with the normal text colour and the sign. |
| **Error: DB read failed** | The summary card is replaced by an error card: "Couldn't load your transactions." with a **Try again** button. The bottom nav still works. |
| **Loading** | Cold start must be under 2 s, so there is no spinner. Number placeholders render as `—` for at most one frame. |
| **Import result** | Covered in §5.4. |

---

## 4. Transaction detail (+ Edit)

```text
┌─────────────────────────────────┐
│ ←  Transaction        ✎    🗑   │
│                                 │
│          −RM 42.10              │  ← headlineLarge
│          [ Expense ]            │
│                                 │
│ Title       Grocery             │
│ Date        Tue 8 Dec 2026, 18:42│
│ Category    Groceries           │
│ Note        Weekly shop         │
│ ─────────────────────────────── │
│ Source                          │
│ ⓝ Captured from GrabPay         │
│   notification · 8 Dec, 18:42   │
└─────────────────────────────────┘
```

**Source block, one variant per origin** (PRD §16 requires this)
- Typed: "✍ Typed by hand"
- Imported: "ⓘ Imported from statement · `maybank_nov.csv` · imported 2 Dec 2026"
- Captured: "ⓝ Captured from GrabPay notification · posted 8 Dec, 18:42"

**Edit** opens `TransactionForm` with the "Edit transaction" title, prefilled and with the same validation as Add. Save returns to Detail and shows a "Saved" snackbar. Editing never changes `source`.

**Delete** opens `ConfirmDialog`: "Delete this transaction? Your balance and December totals will update." with **Cancel** and **Delete**. Delete uses error colour. After deleting, the screen pops back to Home on that month and shows a "Transaction deleted" snackbar.

**States**

| State | What shows |
|---|---|
| **Filled** | All fields, as in the wireframe. |
| **Empty optional fields** | Category shows "No category" with a **Set** link that opens Edit. The Note row is hidden when empty. |
| **Error: row not found** (deleted while open, or a stale deep link) | "This transaction no longer exists." with a **Back to Home** button. |
| **Error: delete or save failed** | Snackbar "Couldn't delete. Nothing was changed." The screen stays put. |

---

## 5. Add (manual entry + statement import entry)

```text
┌─────────────────────────────────┐
│ Add transaction                 │
│ ┌─────────────────────────────┐ │
│ │ 📄 Import a bank statement › │ │  ← OutlinedCard; "CSV or PDF. Read on
│ └─────────────────────────────┘ │     this phone, nothing is uploaded."
│ [ Expense ][ Income ]           │  ← default Expense
│ Amount                          │
│ ┌─────────────────────────────┐ │
│ │ RM │ 0.00                   │ │  ← prefix or suffix per currency
│ └─────────────────────────────┘ │
│ Title                           │
│ ┌─────────────────────────────┐ │
│ └─────────────────────────────┘ │
│ Date & time   Wed 9 Dec · 11:43 │  ← opens DatePicker then TimePicker
│ Category                        │
│ (Food)(Transport)(Groceries)…   │  ← FilterChips, kind matches type
│ Note (optional)                 │
│ ┌─────────────────────────────┐ │
│ └─────────────────────────────┘ │
│        [ Cancel ]  [  Save  ]   │
├──────────┬──────────┬───────────┤
```

**Form rules**
- Amount uses a decimal keyboard. The decimal separator follows the currency or locale. Input stops at the currency's decimal places, so JPY accepts **no decimal point** and MYR/EUR accept 2 places. The value is stored as integer minor units.
- Category chips show only categories that are not hidden and whose kind matches the selected type. Switching type clears a category that no longer matches.
- **Save** writes the row, then switches to Home on the transaction's month, scrolls to the new row, and briefly highlights it. Snackbar: "Saved".
- **Cancel** clears the draft and goes to Home. If any field is filled, it first asks "Discard this transaction?".

**States**

| State | What shows |
|---|---|
| **Empty** | Blank form: Expense selected, date = now. Save is enabled; validation runs when Save is tapped. |
| **Filled** | Valid values. Save writes the row. |
| **Error: amount** | Inline under the field: "Enter an amount greater than 0", or "Amount is too large" for more than 12 digits in minor units. |
| **Error: title** | Inline: "Enter a title". |
| **Error: write failed** | Low-storage snackbar (§2). The draft is kept. |
| **Opened from the Home empty state** | Date is prefilled inside the selected month. |

### 5.1 Import: picking and parsing
- The card opens the system file picker (`ACTION_OPEN_DOCUMENT`, MIME `text/csv`, `text/comma-separated-values`, `application/pdf`). This needs no storage permission.
- **Parsing:** full-screen progress "Reading `maybank_nov.pdf`…" with **Cancel**.

| Error | Message (full screen, with **Choose another file** and **Enter by hand** buttons) |
|---|---|
| PDF without a text layer | "This file has no readable text. It looks like a scan or photo. Export a CSV from your bank, or enter transactions by hand." |
| Unsupported type (e.g. OFX) | "Finance Tracker can read CSV files and PDF statements with text." |
| CSV with no header or no rows | "No transactions found in this file." |
| Nothing parseable | "None of the 54 lines could be read." |
| File unreadable | "Couldn't open this file." |

### 5.2 Column mapping (CSV only, shown only when the mapping is ambiguous)

```text
┌─────────────────────────────────┐
│ ←  Match columns                │
│ We couldn't tell which column   │
│ is which. Sample from your file:│
│ ┌ Txn Dt │ Particulars │ Out │ In ┐
│ │ 03/11  │ GRAB*FOOD   │12.50│    │
│ │ 05/11  │ SALARY NOV  │     │3000│
│ └─────────────────────────────┘ │
│ Date column        [ Txn Dt  ▾] │
│ Description column [Particul…▾] │
│ Amounts  (•) Separate debit/credit
│          ( ) One signed column  │
│ Debit (expense)    [ Out     ▾] │
│ Credit (income)    [ In      ▾] │
│ Date format        [DD/MM/YYYY▾]│
│                  [ Continue ]   │
└─────────────────────────────────┘
```

- Empty: dropdowns start unset, Continue is disabled.
- Filled: required fields are mapped, Continue is enabled.
- Error: if the chosen columns produce no valid rows, an inline message reads "No rows could be read with these columns. Check the date and amount columns."

### 5.3 Import preview

```text
┌─────────────────────────────────┐
│ ✕  Review 42 rows               │
│ 38 selected · 4 possible        │
│ duplicates · 3 lines unreadable │
│ ⚠ This file has more than one   │  ← only if mixed currencies
│   currency. Amounts were not    │
│   converted; all rows use RM.   │
│ [Select all]  [Select none]     │
│ ─────────────────────────────── │
│ ☑ 03 Nov  GRAB*FOOD  −RM 12.50  │
│           Expense · No category │
│ ☐ 05 Nov  SALARY NOV +RM 3,000.00│
│   ⚠ Possible duplicate of       │
│     "Salary" on 5 Nov           │
│ ☑ 07 Nov  TNG RELOAD −RM 50.00  │
│ …                               │
│ ┌─────────────────────────────┐ │
│ │   Save 38 transactions      │ │  ← bottom bar
│ └─────────────────────────────┘ │
└─────────────────────────────────┘
```

- Rows start checked, except suspected duplicates, which start **unchecked** and show a warning line (PRD §8.3, §10).
- Tapping a row body opens a bottom sheet to edit **type, title, category**. The checkbox toggles inclusion. The amount and date are read-only, because they come from the statement.
- "3 lines unreadable" is a counter. Unreadable rows never appear in the list.
- **✕ / Back** opens `ConfirmDialog` "Discard import? Nothing will be saved."
- **Save** writes all checked rows in one DB transaction, then goes to §5.4.

| State | What shows |
|---|---|
| **Filled** | As in the wireframe. |
| **Empty selection** | The button reads "Select rows to save" and is disabled. |
| **All duplicates** (re-import of the same file) | Banner: "Everything in this file is already in your ledger." All rows are unchecked, so Save stays disabled until the person checks a row. |
| **Error: save failed** | Dialog: "Import failed. Nothing was saved." with **Try again** and **Cancel**. The whole batch is rolled back (PRD §13). |

### 5.4 Import result
After saving, Home opens on the **latest month that received rows**, with a modal bottom sheet:

```text
 Import complete
 38 saved · 4 skipped as duplicates · 3 lines unreadable
 Months updated:  (Nov 2026 · 30)  (Dec 2026 · 8)   ← chips jump Home to that month
                                  [ Done ]
```
The "lines unreadable" part only appears for PDFs, and only when the count is above 0.

---

## 6. Settings

```text
┌─────────────────────────────────┐
│ Settings                        │
│ PROFILE                         │
│ Display name   [ Alex        ]  │
│ Start of week  Monday ▾         │
│ APPEARANCE                      │
│ Theme  (•) System ( ) Light ( ) Dark
│ CURRENCY                        │
│ Currency        MYR · RM      › │
│ Symbol position [Before][After] │
│ Decimal places  2 (from currency)│
│ Preview         RM 1,240.50     │
│ CATEGORIES                      │
│ Manage categories             › │
│ PAYMENT CAPTURE  (Android only) │
│ Reads payment notifications on  │
│ this phone and saves them in the│
│ local database. Nothing leaves  │
│ your phone.                     │
│ Notification access  ● On       │
│ Capture payments        [ ●══ ] │
│ Payment apps     2 selected   › │
│ Needs review     3 items      › │
│ ABOUT                           │
│ Works offline. Your data stays  │
│ on this phone.                  │
├──────────┬──────────┬───────────┤
```

- Every change saves immediately to the local DB, so there is no Save button. Settings survive a force-quit.
- The display name is trimmed. When blank, Home shows "Your money".
- There is no sign-in, email, sync, or backup anywhere in Settings.

**Payment capture states (Android)**

| State | What shows |
|---|---|
| Access not granted | Access row: "Off" plus an **Allow access** button. It (and **Turn on again**) first shows "Before you allow access", explaining Android's warning and what the app reads; **Continue** opens `ACTION_NOTIFICATION_LISTENER_SETTINGS`, **Not now** closes it. The Capture switch is disabled, with the helper "Allow notification access first." |
| Access granted, no apps selected | The switch can be turned on. Helper: "Nothing is watched until you choose at least one app." |
| On and watching | Switch on. Rows show "2 selected" and the review count. |
| Switched off by the person | Helper: "Capture is off. Saved transactions are kept." |
| **Error: access revoked in system settings** | Error banner at the top of the section: "Notification access is off, so capture has stopped. Saved transactions are kept." with **Turn on again**. The switch shows off. |
| **iOS build** | The whole Payment capture section and the Needs review row are absent (PRD §8.2). |

**Settings-level error:** a write failure shows the snackbar "Couldn't save this setting." and the control reverts to its previous value.

### 6.1 Currency picker
- Search field at the top. Common currencies are pinned first (MYR, USD, EUR, GBP, SGD, JPY), followed by all of ISO 4217 A–Z.
- Each row shows the symbol, code, name, and decimal places, e.g. `RM  MYR  Malaysian ringgit  · 2 dp`.
- **Empty ledger:** the choice applies immediately and the picker pops back.
- **Ledger has rows:** `ConfirmDialog` reads "Switch to EUR? Amounts won't be converted. RM 1,240.50 will show as 1.240,50 €. Only the symbol and format change." with **Cancel** and **Switch**.
- Empty search result: "No currency matches 'xyz'".

### 6.2 Payment apps (Android)
- Search field plus a checkbox list of installed launchable apps, each with icon and name, sorted alphabetically with selected apps first.
- Loading: a progress indicator while the app list is read.
- Empty search: "No apps match 'xyz'".
- No apps selected: footer hint "Select at least one app to start capturing."

### 6.3 Categories (rename / hide, PRD §8.2 and open question 3)
- Tabs: **Expense | Income**. Each row has the name, a rename icon (opens a dialog with a text field), and a **Visible** switch.
- Error: renaming to an empty name shows "Name can't be empty" inline. Hidden categories stay on rows that already use them.

---

## 7. Needs review (Android)

Entry points are the Home banner and the Settings row.

```text
┌─────────────────────────────────┐
│ ←  Needs review                 │
│ These notifications didn't have │
│ one clear amount. They don't    │
│ affect your balance. Items are  │
│ removed after 30 days.          │
│ ┌─────────────────────────────┐ │
│ │ ⓝ Touch 'n Go · 8 Dec 14:02 │ │
│ │ [2 amounts found]           │ │  ← reason chip
│ │ "Paid RM 12.50 to Kedai A.  │ │
│ │  Balance RM 88.10"          │ │
│ │ Removed in 29 days          │ │
│ │       [ Dismiss ] [ Save… ] │ │
│ └─────────────────────────────┘ │
│ ┌─────────────────────────────┐ │
│ │ ⓝ Maybank · 7 Dec 09:15     │ │
│ │ [No amount found]           │ │
│ │ "You have a new transfer."  │ │
│ └─────────────────────────────┘ │
└─────────────────────────────────┘
```

- Reason chips: "No amount found", "2 amounts found", "Direction unclear".
- **Save…** opens `TransactionForm` titled "Save from notification", prefilled as follows:
  - Title: the app name, or the merchant if one was found.
  - Date: when the notification was posted.
  - Type: a guess, if any.
  - Amount: if several amounts were found, each one appears as a tappable chip above the field.
  - Saving writes a transaction with `source = notification`, deletes the review item and its raw text, and shows the snackbar "Saved to December".
- **Dismiss** removes the card and shows the snackbar "Dismissed" with **Undo** (about 5 s). The raw text is deleted for good when the snackbar ends.
- Raw notification text is shown only on this screen and is never logged.

| State | What shows |
|---|---|
| **Filled** | A list of cards, newest first. |
| **Empty** | "Nothing to review. Notifications without one clear amount will appear here." The Home banner is hidden. |
| **Error: load failed** | "Couldn't load items." with **Try again**. |
| **Error: save** | The same inline validation and storage errors as Add. The review item is kept. |

---

## 8. State coverage checklist

| Screen | Empty | Filled | Error |
|---|---|---|---|
| Home | Empty month · empty filter · empty ledger | Summary + list | DB read error card · corrupt-DB blocker |
| Detail / Edit | Optional fields absent | All fields + source | Not found · delete or save failed · form validation |
| Add | Blank form | Valid form | Inline amount/title · storage full |
| Import (parse / map / preview / result) | No rows · empty selection · all duplicates | Preview list · result sheet | No text layer · unsupported · unreadable · mapping yields nothing · save rollback |
| Settings (+ currency, apps, categories) | Blank name · no apps selected · empty search | Configured | Access revoked · setting write failed · empty category name |
| Needs review | Nothing to review | Cards | Load failed · save failed |

---
## 9. Open questions for you

> [!IMPORTANT]
> **Currency change vs. minor units.** PRD §8.4 says amounts are not converted and "numbers stay as entered", but amounts are stored as minor units (§6). Switching MYR (2 dp) to JPY (0 dp) would turn `RM 1,240.50` (124050 minor) into `¥ 124,050`. Should I (a) keep the stored minor units and show the dialog warning with the resulting number, or (b) rescale so the displayed number stays `1,240` / `1,241`? This changes the confirm dialog copy in §6.1. **I've drafted (a) and would update the copy to show the real result.**

1. **Import entry placement.** I put the import card at the top of the Add tab. The alternative is a top-bar action on Add. OK?
2. **Categories screen.** The instructions don't list it, but the PRD allows rename/hide in v1, so I added Settings › Manage categories. Keep it or drop it?
3. **Expense colour.** Expenses use the default text colour and income uses green, with the sign always shown. Would you prefer red expenses?
4. **Home list grouping.** The date goes in each row's supporting line (as in the PRD sketch) instead of sticky day headers. OK?
5. **Import result.** I used a bottom sheet with month chips. A snackbar is the simpler alternative.

---
## 10. Change log by phase

Screens above describe the first approved design. Each phase records here what it changed, so the sections above stay readable as the original.

### Phase 1, slice 6 (2026-12-11): any-bank statement import

- **§5.2 Match columns** now also opens for PDF tables when the columns or the direction are unclear. The amount choice has four options: "Separate debit/credit", "One signed column", "Amount and balance columns" (with a "Balance column" picker), and "Charges unless marked CR". Opened from Change columns, the intro reads "Choose which column is which. Sample from your file:" and Back returns to the Preview.
- **§5.3 Import preview** gains a "Change columns" text button for files read through their columns. If rows were edited, it first asks "Change columns?" with "Your edits to these rows will be lost.", with Change columns and Cancel.
- **§5.3 Import preview** gains a totals line for PDFs that print totals: "Matches the statement's totals." or a banner "These rows don't add up to the statement's totals. Check for missing or misread rows." followed by the difference. Saving stays enabled.
- **§5.1** "None of the N lines could be read." now also covers PDF tables whose rows all fail.

### Phase 1, after close (2026-12-29 to 2026-12-30): notification capture fixes

- **§6 Payment capture:** **Allow access** and **Turn on again** first show "Before you allow access". The §6 table above already describes it.
- **§7 Needs review** gains the reason chip "Amount is in RM", for a captured RM amount while the currency is not MYR. No amount is filled in.
