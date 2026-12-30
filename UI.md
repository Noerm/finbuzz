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

### Phase 2

> [!NOTE]
> Status: approved 2026-12-31. Covers Requirements 66–95 across Slices 7–10. Follows Phase 1 style: Kotlin, Jetpack Compose, Material 3, one phone, portrait, offline.

#### P2.0 Navigation map & bottom bar

**Bottom navigation bar** (Material 3 `NavigationBar`) gains an **Accounts** tab: **Home · Accounts · Add · Settings**. Visible on the four tab roots only. All pushed screens hide the bottom bar and show a back arrow (`←`) in the top app bar. Home remains the start destination; Back from any tab root goes to Home; Back from Home exits the app.

```mermaid
flowchart TD
    Home -->|tap row| Detail["Transaction detail"]
    Home -->|Unassigned row| AssignSheet["Assign account sheet"]
    Home -->|Upcoming bills card| Bills["Bills"]
    Home -->|review banner| Review["Needs review"]
    Accounts -->|+| AddAcc["Add account"]
    Accounts -->|tap card| AccDetail["Account detail"]
    AccDetail -->|Edit| EditAcc["Edit account"]
    AccDetail -->|Adjust Balance| AdjustDlg["Adjust Balance dialog"]
    AccDetail -->|Archive / Delete| RetireDlg["Archive / Delete dialog"]
    AccDetail -->|tap row| Detail
    Detail -->|Edit| EditTx["Edit transaction"]
    Detail -->|Convert to Transfer| ConvertSheet["Convert / Merge sheet"]
    Detail -->|Split transfer| SplitDlg["Split transfer dialog"]
    Add -->|Import statement| Picker["System file picker"]
    Picker --> Parsing --> Mapping --> Preview["Import preview (account-aware)"]
    Preview -->|Save| ImportResult["Home + import result sheet"]
    Settings -->|Recurring bills| Bills
    Settings -->|Categories| Categories["Categories (+ Subscriptions, Insurance)"]
    Bills -->|+| AddBill["Add bill"]
    Bills -->|tap bill| EditBill["Edit bill (Pause / Resume / Delete)"]
    Bills -->|Confirm / Mark paid| ConfirmBillDlg["Confirm payment dialog"]
    Bills -->|Skip| SkipDlg["Skip cycle dialog"]
```

#### P2.1 Shared building blocks & accessibility additions

| Component / Rule | Phase 2 addition |
|---|---|
| `MoneyText` | Income shows `+` (green token), expense shows `−` (U+2212, `onSurface`), **transfer shows no sign** (`onSurface`, neutral style, Req 76.2). Balance Adjustment shows signed difference (`+` / `−`) in neutral muted style. Account balances and Net Balance show `−` only when negative. Debt outstanding displays as a positive figure when owed; an **overpaid** Credit card or BNPL account (negative outstanding) displays as credit in the person's favour (`"In credit RM x"`, never as a positive debt), with available credit still equal to `credit limit − outstanding` and utilization clamped at `0%`. All formatting uses `core/money` and the active currency. |
| Account number masking | Account/card last 4 digits always render as `**** 1234` (Req 67.3). Full numbers are never accepted, stored, displayed, or logged. No masking toggle exists. |
| `TransactionRow` | Supporting line shows account when assigned (e.g. `Tue 8 Dec · Groceries · Maybank · ⓝ`) or `Unassigned` when missing and ≥1 account exists. **Transfers** use a swap icon (`SwapHoriz`), neutral style, no sign, and show `From → To` (with `Unassigned` if one side is missing). **Loan instalments** render as Expenses (`−`) with `Paying → Loan` in the supporting line (Req 74.6). **Balance Adjustments** render with a balance/tune icon, no category, and neutral style. Rows that do not affect a balance show a `History only` tag on Account Detail. |
| New category icons | Seeded expense categories **Subscriptions** (`Icons.Outlined.Subscriptions`) and **Insurance** (`Icons.Outlined.VerifiedUser` or `Shield`) get stable icons in `CategoryIcons` (Req 89.4). |
| Progress bars | Used for revolving utilization (`Used: {outstanding} / {limit} ({percent}%)`, Req 68.3) and loan payoff (`Paid off {percent}%`, Req 69.3). Utilization ≥ 90% uses error/warning colour paired with text percentage so colour is never the sole cue. Every bar exposes a screen-reader state description. |
| Accessibility & scaling | All touch targets ≥ 48 dp; all text uses `sp`; light and dark theme contrast verified. At large font sizes, the `Liquid Cash` / `Total Debt` pair in Home's summary card stacks vertically, the Home filter bar scrolls horizontally without clipping, and banner action buttons wrap cleanly. Screen-reader row labels read direction and accounts aloud (e.g. `"Transfer, RM 200.00, from Maybank Savings to TNG eWallet, 8 December"`). |

#### P2.2 Accounts tab (list) — Slice 7 (Req 66–70, 73)

```text
┌─────────────────────────────────┐
│ Accounts                     +  │
│                                 │
│ ASSETS              RM 4,350.00 │
│ ┌─────────────────────────────┐ │
│ │ Maybank Savings    **** 1234│ │
│ │ Maybank · Savings           │ │
│ │ RM 3,850.00                 │ │
│ └─────────────────────────────┘ │
│ ┌─────────────────────────────┐ │
│ │ TNG eWallet                 │ │
│ │ Touch 'n Go · E-wallet      │ │
│ │ RM 500.00                   │ │
│ └─────────────────────────────┘ │
│                                 │
│ DEBT                RM 6,200.00 │
│ ┌─────────────────────────────┐ │
│ │ CIMB Cash Rebate   **** 5678│ │
│ │ CIMB · Credit card          │ │
│ │ Available: RM 3,800.00      │ │
│ │ Used: RM 1,200.00 / RM 5,000.00 (24%) │
│ │ ████░░░░░░░░░░░░░░░░        │ │
│ │ Next statement 15 Jan · Due day 5 │
│ └─────────────────────────────┘ │
│ ┌─────────────────────────────┐ │
│ │ Car Loan                    │ │
│ │ Public Bank · Loan          │ │
│ │ Outstanding: RM 5,000.00    │ │
│ │ Paid off 50%                │ │
│ │ ██████████░░░░░░░░░░        │ │
│ │ Due day 25                  │ │
│ └─────────────────────────────┘ │
│                                 │
│ ▸ Archived (1)                  │  ← collapsible, hidden when 0
├───────┬──────────┬─────┬────────┤
│ Home  │ Accounts │ Add │Settings│
└───────┴──────────┴─────┴────────┘
```

**Card rules by family**
- **Asset (`Savings`, `Current`, `Cash`, `E-wallet`):** Name, optional `**** 1234`, `Provider · Type`, computed balance (`MoneyText`, negative shows `−`).
- **Revolving (`Credit card`, `BNPL`, Req 68):** Name, optional `**** 1234`, `Provider · Type`, **available credit** as the main figure, `"Used: {outstanding} / {limit} ({percent}%)"` (utilization rounded to whole percent, never below 0%) with linear progress bar, and optional next statement date + due day.
  - **Overpaid card or BNPL (negative outstanding):** Shows credit in the person's favour (`"In credit RM x"`, never as a positive debt), with `Available` still equal to `credit limit − outstanding` (exceeding the limit by the credit amount) and utilization bar at `0%`.
- **Loan (`Loan`, Req 69):** Name, optional `**** 1234`, `Provider · Loan`, outstanding amount. **Never shows a credit limit or available credit.** When original principal is set, shows `"Paid off {percent}%"` (rounded down, clamped 0–100%) with linear progress bar. Optional next statement date + due day.
- **Archived section (Req 73.3):** Collapsed by default at the bottom when ≥1 archived account exists. Expanding lists archived accounts in muted styling with an `Archived` badge and quick **Restore** button (tapping the card still opens Account Detail).

**States**

| State | What shows |
|---|---|
| **Empty (no accounts)** | Illustration/icon + `"No accounts yet."` + `"Add your bank accounts, e-wallets, cards, or loans to track balances and net worth."` + primary button **Add account**. |
| **Empty active (archived only)** | `"All your accounts are archived."` + **Add account** button, with the `Archived (N)` collapsible section below. |
| **Filled** | `Assets` and/or `Debt` sections with subtotals (sections with 0 active accounts are omitted) and optional collapsed `Archived` section. |
| **Overpaid revolving account** | Main figure shows `Available: {limit − outstanding}` (above limit); status line shows `"In credit {amount}"` (not as positive debt) and `0%` progress bar. |
| **Error: DB read failed** | Error card `"Couldn't load your accounts."` with **Try again** button. Bottom nav remains usable. |

#### P2.3 Add / Edit account form — Slice 7 (Req 66–69, 94.2, 94.3)

```text
┌─────────────────────────────────┐
│ ←  Add account                  │
│ Account name *                  │
│ ┌─────────────────────────────┐ │
│ │ Maybank Savings             │ │
│ └─────────────────────────────┘ │
│ Account type *                  │
│ ┌─────────────────────────────┐ │
│ │ Savings                   ▾ │ │
│ └─────────────────────────────┘ │
│ Bank / Provider *               │
│ ┌─────────────────────────────┐ │
│ │ Maybank                   ▾ │ │  ← dropdown + custom typing
│ └─────────────────────────────┘ │
│ Last 4 digits (optional)        │
│ ┌─────────────────────────────┐ │
│ │ **** │ 1234                 │ │
│ └─────────────────────────────┘ │
│ Current balance *               │  ← varies by family; hidden on Edit
│ [ + / − ] ┌───────────────────┐ │
│           │ RM │ 3,850.00     │ │
│           └───────────────────┘ │
│ Starting balance as of now.     │
│ No transaction is written.      │
│ ─────────────────────────────── │
│ NOTIFICATION ALIASES (optional) │
│ Linked apps: (MAE ✕) [+ Apps]   │
│ Keywords:    (M2U ✕)            │
│ ┌───────────────────┐ [ Add ]   │
│ └───────────────────┘           │
│       [ Cancel ]  [  Save  ]    │
└─────────────────────────────────┘
```

**Dynamic fields by account family**
- **Asset (Add):** `Current balance` (required; allows negative, zero, or positive via `+/−` toggle, Req 66.3). Stored as anchor with `balance_as_of = now`; no transaction is written (Req 66.4).
- **Revolving — Credit card / BNPL (Add, Req 68):**
  - `Credit limit` (required, > 0).
  - Mode toggle: `[ Enter outstanding ][ Enter available credit ]` + amount input (Req 68.1). Live computed counterpart shown below (e.g. `"Available credit: RM 3,800.00"`, or `"In credit RM 120.00"` when available exceeds limit).
  - Billing cycle (optional): `Statement date` (opens Material 3 `DatePickerDialog` + clear `✕`, helper `"Repeats monthly on this day. Does not change balances."`, Req 68.4–68.5); `Payment due day` (`1–31` picker or None, helper `"Falls on the last day in shorter months."`); `Due reminder` (`Off`, `1 day before`, `2 days before`, `3 days before` — defaults to `3 days before` when due day is set, Req 94.2).
- **Loan (Add, Req 69):**
  - `Outstanding amount` (required, ≥ 0).
  - `Original principal` (optional, > 0). **No credit limit or available credit field.**
  - Billing cycle (optional): Same `Statement date`, `Payment due day`, and `Due reminder` as Revolving.
- **Edit mode constraints (Req 66.5, 66.6):**
  - Balance / Outstanding / Available credit inputs are **not shown**. An info note reads: `"Use Adjust Balance on the account screen to change the balance."`
  - Credit limit (revolving), original principal (loan), billing dates, reminder, name, provider, last 4 digits, and aliases remain editable.
  - While the account has ≥1 transaction, the Account type picker only permits types in the **same family** (asset ↔ asset, revolving ↔ revolving; loan fixed). With no transaction and a stored balance that is not zero, it permits the same side only (asset ↔ asset, or revolving and loan with each other); with a zero stored balance, any type. The helper is `"Account type can't switch between asset, credit, and loan while transactions exist."` with transactions, and `"To switch between money you have and money you owe, delete this account and add it again."` for the balance-only limit.
  - Name, bank or provider, and keywords with 8 or more digits in a run (single space, non-breaking space, hyphen, or dot between digits do not break it) show `"Don't enter a full account or card number. Use Last 4 digits."` on the field; a keyword is refused when added (Req 67.2).
- **Linked apps picker (Req 66.2):** Opens a searchable installed-apps multi-select sheet (same pattern as Settings › Payment apps, sorted alphabetically with selected apps first).
- **Reminder permission (Req 94.2, 94.3):** Setting a `Payment due day` automatically turns the `3 days before` reminder on and **requests `POST_NOTIFICATIONS` permission at that moment** (and likewise whenever `Due reminder` is changed from `Off` to `1–3 days before`). If refused, saving still works and an inline notice reads `"Reminders are off because notification permission was denied."`

**States**

| State | What shows |
|---|---|
| **Empty (Add)** | Blank name, type unselected (or `Savings`), blank provider, blank last 4, blank balance, no aliases. Validation runs on Save. |
| **Filled** | Valid inputs; live revolving counterpart preview. Tapping Back/Cancel when dirty asks `"Discard changes?"`. |
| **Error: validation** | Inline under each invalid field: `"Enter an account name"`, `"Choose an account type"`, `"Enter a bank or provider"`, `"Enter exactly 4 digits"`, `"Enter the current balance"`, `"Enter a credit limit greater than 0"`, `"Enter the outstanding amount"`, `"Enter available credit"`, `"Original principal must be greater than 0"`, `"Amount is too large"`. |
| **Error: write failed** | Low-storage snackbar (§2): `"Couldn't save. Your phone is out of storage. Nothing was changed."` Draft stays on screen. |

#### P2.4 Account detail, Adjust Balance & Archive/Delete — Slice 7 (Req 66–73)

```text
┌─────────────────────────────────┐
│ ←  CIMB Cash Rebate    ✎    ⋮   │  ← ⋮ has Archive/Restore, Delete
│ ┌─────────────────────────────┐ │
│ │ CIMB · Credit card · ****5678│ │
│ │ Available credit            │ │
│ │ RM 3,800.00                 │ │  ← displaySmall (main figure)
│ │ Used: RM 1,200.00 / RM 5,000.00 (24%) │
│ │ ████░░░░░░░░░░░░░░░░        │ │
│ │ Next statement 15 Jan · Due day 5 │
│ │ Reminder: 3 days before     │ │
│ │ Balance anchored 8 Dec, 10:15│ │
│ │       [ Adjust Balance ]    │ │
│ └─────────────────────────────┘ │
│ Aliases: MAE · CIMB Clicks      │  ← shown only if aliases exist
│ ─────────────────────────────── │
│ TRANSACTIONS                    │
│ 🛒 Grocery           −RM 42.10  │
│    Tue 8 Dec · Groceries · ⓝ    │
│ ⇄  Card payment      RM 500.00  │
│    Mon 7 Dec · Maybank → CIMB   │
│ ⚖  Balance Adjustment +RM 10.00 │
│    Sun 6 Dec · Read-only        │
│ 🛒 Old shop          −RM 15.00  │
│    Fri 4 Dec · History only     │
└─────────────────────────────────┘
```

**Detail states**

| State | What shows |
|---|---|
| **Filled** | Family-specific summary card (for revolving accounts, `Available credit` is the main figure; when overpaid, shows `"In credit RM x"` instead of positive debt, with `Available credit = limit − outstanding` and `0%` bar) + optional alias strip + chronological (newest-first) list of all transactions touching this account (source or destination). Rows before the anchor or marked `history_only` on this account display a `"History only"` tag. |
| **Empty transactions** | Summary card + `"No transactions on this account yet."` |
| **Archived account** | Top banner `"This account is archived. It is excluded from net worth, pickers, and matching."` with **Restore** button. **Adjust Balance** is hidden. Transactions remain readable. |
| **Error: not found** | `"This account no longer exists."` with **Back to Accounts** button. |
| **Error: DB read failed** | `"Couldn't load this account."` with **Try again**. |

##### P2.4.1 Adjust Balance dialog (Req 71)
- Opened via **Adjust Balance** on Account Detail.
- Displays current computed value (`Current balance` / `Current outstanding` or `In credit RM x` / `Available credit`).
- Input:
  - Asset: `Actual balance` (supports negative, zero, or positive).
  - Revolving: `[ Outstanding ][ Available credit ]` toggle + amount field (available credit may exceed credit limit when overpaid, yielding negative outstanding shown as `"In credit RM x"`).
  - Loan: `Actual outstanding`.
- **Live preview:**
  - When entered value differs from computed: `"Writes a Balance Adjustment of {+ / − diff}. Excluded from monthly Income and Expenses."`
  - When entered value equals computed: `"Matches current balance. Updates the anchor time with no adjustment entry."`
  - When same-day statement rows exist on/after today (Req 71.6): `"Statement rows from today on this account will be marked history only so your balance matches."`
- **States:**
  - *Empty:* Input blank (current value displayed above for reference); Save validates on tap.
  - *Filled:* Valid amount + live preview; Save runs atomic DB transaction, closes dialog, updates balance immediately, snackbar `"Balance adjusted"`.
  - *Error:* Inline `"Enter a valid amount"` / `"Amount is too large"`; write error snackbar `"Couldn't adjust balance. Nothing was changed."`

##### P2.4.2 Balance Adjustment entry (read-only detail, Req 71.4–71.5)
- Tapping a Balance Adjustment row opens Transaction Detail with:
  - Top bar: **Delete (`🗑`) only — no Edit (`✎`) button**, and no `Convert to Transfer`.
  - Badge: `[ Balance Adjustment ]`.
  - Notice card: `"Read-only entry. Excluded from monthly Income and Expenses. Deleting it will not change any account balance."`
  - Delete dialog: `"Delete this balance adjustment? Your account balance and monthly totals will not change."` with **Cancel** and **Delete**.

##### P2.4.3 Archive & Delete dialogs (Req 73)
- **Zero transactions (Req 73.1, 73.4):**
  - `ConfirmDialog`: `"Delete {Account name}?"`
  - If balance ≠ 0: `"Its balance of {balance} will be removed from your net worth totals."`
  - Buttons: **Cancel**, **Delete** (error colour).
- **One or more transactions (Req 73.2, 73.4, 73.5):**
  - Dialog: `"Retire {Account name}?"`
  - If balance ≠ 0: `"Current balance: {balance}. Archiving or deleting removes it from your net worth totals."`
  - Body: `"Archive (recommended) keeps your {N} transactions and removes this account from pickers, matching, and net worth. You can restore it anytime."`
  - Actions: **Archive** (primary default), **Delete and unassign transactions** (secondary destructive), **Cancel**.
  - Choosing **Delete and unassign transactions** shows a second confirmation: `"Delete {Account name} and unassign {N} transactions? Its balance adjustments and aliases will be deleted, and its recurring bills will be paused. This can't be undone."` with **Cancel** and **Delete & unassign** (error colour).
- **Archive from overflow menu:** Confirm dialog showing non-zero balance warning if applicable + **Cancel** / **Archive**.
- **Error:** Write failure shows snackbar `"Couldn't update account. Nothing was changed."`

#### P2.5 Home screen updates — Slices 8, 9, 10 (Req 76–77, 85, 88, 92, 93)

```text
┌─────────────────────────────────┐
│ Alex                            │
│ ‹   December 2026   ›   [Today] │
│ ┌─────────────────────────────┐ │
│ │ Net Balance                 │ │  ← Phase 1 "Balance" when 0 accounts
│ │ RM 2,450.00                 │ │  ← displaySmall, fixed across months
│ │ Liquid Cash   Total Debt    │ │  ← stacks vertically at large text
│ │ RM 8,650.00   RM 6,200.00   │ │
│ │ ─────────────────────────── │ │
│ │ Income        Expenses      │ │  ← selected month; no transfers/adj
│ │ +RM 3,200.00  −RM 1,450.00  │ │
│ └─────────────────────────────┘ │
│ ┌─────────────────────────────┐ │
│ │ Upcoming bills · 2 due soon ›│ │ ← Slice 10, shown when ≥1 bill exists
│ │ • Unifi Fibre    Due in 2d  │ │
│ │   −RM 129.00 · Maybank      │ │
│ │ • Netflix        Overdue 1d │ │
│ │   −RM 55.00 · CIMB Card     │ │
│ └─────────────────────────────┘ │
│ ⚠ 2 notifications need review › │  ← Phase 1 (Android, count > 0)
│ ⇄ 1 transfer suggestion       › │  ← Slice 9, when suggestions > 0
│ ⚠ 1 possible duplicate bill   › │  ← Slice 10, when duplicates > 0
│ [All][Income][Expenses][Unassigned (2)] │ ← sticky; Unassigned when ≥1 acc
│ ─────────────────────────────── │
│ ⇄  TNG Top-up        RM 100.00  │  ← Transfer: neutral, no sign
│    Tue 8 Dec · Maybank → TNG · ⓝ│
│ ┌─────────────────────────────┐ │  ← Inline suggestion on newer row
│ │ Possible transfer with      │ │
│ │ Maybank (Transfer, 14:02)   │ │
│ │ [ Merge ]  [ Not a transfer ]│ │
│ └─────────────────────────────┘ │
│ 🛒 Coffee             −RM 12.00 │
│    Mon 7 Dec · Unassigned · ⓝ   │
│ ┌─────────────────────────────┐ │  ← Inline duplicate banner
│ │ Possible duplicate of paid  │ │
│ │ bill "Netflix" on 7 Dec     │ │
│ │ [ Delete this one ] [Keep both]│ │
│ └─────────────────────────────┘ │
├───────┬──────────┬─────┬────────┤
│ Home  │ Accounts │ Add │Settings│
└───────┴──────────┴─────┴────────┘
```

**Headline & totals rules (Req 76, 77)**
- **0 accounts exist:** Shows Phase 1 all-time cashflow `Balance` (leaving out transfers and adjustments), plus monthly `Income` and `Expenses`. Filter bar has `[ All ][ Income ][ Expenses ]`.
- **≥1 account exists:** Summary headline switches to **Net Balance** (`Total Liquid Cash − Total Debt`), with **Liquid Cash** and **Total Debt** underneath. Changing months **never** changes these three figures; it only updates monthly `Income`, `Expenses`, and the transaction list.
- **Filter semantics (Req 76.2, 85.3, 85.4):**
  - `All`: Income, Expenses, Transfers (neutral, no sign), Balance Adjustments (neutral).
  - `Income`: Income only (excludes transfers and adjustments).
  - `Expenses`: Expenses only, including loan instalments (excludes transfers and adjustments).
  - `Unassigned (N)`: Shown once ≥1 account exists. Lists the selected month's rows with a missing account (or a transfer missing one side). Badge count `N` counts unassigned rows in the selected month **excluding** transactions created before the first account was added; badge is omitted when `N = 0`. Tapping a row in `Unassigned` opens the **Assignment Sheet** (§P2.8).
- **Upcoming bills card (Req 93.1):** Hidden when 0 bills exist. Shown when ≥1 recurring bill exists: displays up to 3 overdue/due-in-7-days items with status badges (`Overdue`, `Due today`, `Due in Nd`, `Logged`) and taps through to **Bills** (§P2.9). When bills exist but none are due in 7 days, collapses to a single-line card `"Upcoming bills · Nothing due in the next 7 days ›"`.
- **Banners (Req 88.3, 92.4–92.5):**
  - **Suggestion banner:** Inline on the newer row (and its Detail screen) with **[ Merge ]** and **[ Not a transfer ]** buttons. A compact top summary bar on Home (`"N transfer suggestion(s) ›"`) jumps to the first flagged row when count > 0.
  - **Duplicate banner:** Inline on the flagged row (and its Detail screen) with **[ Delete this one ]** and **[ Keep both ]** buttons (or `"Matches more than one bill — please review"` on a tie, Req 92.3). A compact top summary bar on Home (`"N possible duplicate(s) ›"`) jumps to the first flagged row when count > 0.

**New Home states (in addition to Phase 1 §3)**

| State | What shows |
|---|---|
| **0 accounts** | Identical to Phase 1 summary and 3-tab filter. |
| **≥1 account, negative Net Balance** | `Net Balance` shows `−RM 1,850.00` with normal colour and `−` sign; Liquid Cash and Total Debt displayed underneath. |
| **Empty Unassigned filter** | `"All transactions this month are assigned."` with **Show all** button. |
| **Banner action error** | Snackbar `"Couldn't update. Nothing was changed."`; banner remains so the person can retry. |

#### P2.6 Transaction form & detail additions — Slices 7, 8 (Req 72, 74, 75)

##### P2.6.1 `TransactionForm` (Add, Edit, Save… from Needs review)
- **Type selector (Req 74.1):** 3-way `SegmentedButton`: `[ Expense ][ Income ][ Transfer ]`.
- **Expense / Income fields (Req 72.1, 72.4, 74.6):**
  - **Account (optional):** Dropdown with `"Unassigned"` + all **active** accounts (`Name · **** 1234`). On Edit, if the row currently belongs to an archived account, that account stays shown as `{Name} (Archived)` until changed.
  - **Repays loan (optional, Expense only):** Shown when ≥1 active `Loan` account exists. Lists `None` + active Loan accounts. Helper: `"Counts as an expense and lowers this loan's outstanding balance."` (Req 74.6)
  - **Before-anchor notice (Req 72.4):** When transaction date/time is not after the selected account's `balance_as_of`, inline info banner reads: `"Dated before {Account}'s balance date ({date}). Saving won't change its balance."`
- **Transfer fields (Req 74.2–74.6):**
  - If fewer than 2 eligible accounts exist for a manual transfer (at least one source and a different non-loan destination): inline card `"Add at least two active accounts to record a transfer."` with **Add account** button; Save disabled.
  - **From account** (required on manual Add; active accounts).
  - **To account** (required on manual Add; active **asset and revolving accounts only — never includes Loan accounts**, and must differ from From). A loan repayment is always recorded as an Expense with **Repays loan** so it counts as spending (Req 74.6).
  - When editing a captured/imported transfer with one unassigned side (Req 74.3): allows keeping one side as `"Unassigned"` while the other is set.
  - **Category section is hidden** (Req 74.5).
  - Before-anchor notice shown for whichever side(s) are dated before their anchor.

**New form error states**

| Error | Inline message |
|---|---|
| Manual transfer with insufficient eligible accounts | `"Add at least two active accounts to record a transfer."` |
| Transfer missing From or To (manual) | `"Choose a source account"` / `"Choose a destination account"` |
| Transfer From == To | `"Source and destination must be different accounts"` |
| Transfer edit with both sides unassigned | `"A transfer must have at least one account"` |
| Loan repayment where Paying == Loan | `"Paying account and loan must be different"` |

##### P2.6.2 Transaction Detail additions (Req 72.2, 74, 75, 88.3, 92.5)
- **Expense / Income detail:**
  - Gains **Account** row showing `{Account name} · **** 1234` (or `"Unassigned"`) with an inline **Assign** / **Change** link opening the Assignment Sheet (§P2.8) — allowing assign, change, or clear right from Detail (Req 72.2).
  - Shows **Repays loan** row when set.
  - Shows `"History only — does not affect balance"` chip when `history_only = true`.
  - Shows **Convert to Transfer** tonal button whenever ≥1 eligible active account exists (Req 75.1; not offered on an Income whose account is a Loan, since a Transfer destination can never be a Loan).
  - Shows inline **Merge suggestion** or **Possible duplicate** banner at top when flagged.
- **Transfer detail:**
  - Headline amount shows **no sign** (`RM 200.00`) in neutral colour; badge `[ Transfer ]`.
  - Shows **From** and **To** rows (with **Assign** link if one side is Unassigned, and `History only` tag per side if applicable). No Category row.
  - Shows **Split transfer** outlined button (Req 75.4).
- **Convert to Transfer sheet (Req 74.6, 75.1–75.3):**
  - Displays current side (e.g. `From: Maybank Savings` for Expense, or `To: Maybank Savings` for Income).
  - Asks for the **other account** (`To account` for Expense — **excluding Loan accounts** and the current source; `From account` for Income — active accounts excluding the current destination). If the current transaction is Unassigned, optionally lets the user pick the first side too (still never allowing a Loan as destination).
  - **Merge offer (Req 75.3):** When the chosen other account holds an opposite transaction of the same amount within ±1 day (never offering a Loan account as destination), shows a highlighted card:
    - `"Matching {income/expense} on {Other account}: \"{Title}\" · {Date, time} · {Amount}"`
    - Primary button: **Merge into one transfer**; secondary button: **Convert without merging**.
  - When no matching row exists: single primary button **Convert to Transfer**.
- **Split transfer dialog (Req 75.4):**
  - `ConfirmDialog`: `"Split this transfer? Restores an Expense on {From / Unassigned} and an Income on {To / Unassigned}. They won't be paired automatically again."` with **Cancel** and **Split**.
- **Error states:** Convert, Merge, or Split failure shows snackbar `"Couldn't update transaction. Nothing was changed."`

#### P2.7 Statement import preview additions — Slices 8, 10 (Req 78–81, 92.6)

When **0 active accounts exist**, Import Preview works identically to Phase 1 (§5.3). Once **≥1 active account exists**, Preview adds:

```text
┌─────────────────────────────────┐
│ ✕  Review 42 rows  [Change cols]│
│ Target account *                │
│ ┌─────────────────────────────┐ │
│ │ CIMB Cash Rebate · ****5678▾│ │  ← preselected if unique last-4 match
│ └─────────────────────────────┘ │
│ Matched by **** 5678            │
│ Outstanding: RM 1,200 → RM 1,420│  ← live before & after
│ History only (all)     [ ══○ ]  │  ← off by default
│ 36 selected · 4 duplicates      │
│ [Select all]  [Select none]     │
│ ─────────────────────────────── │
│ ☑ 01 Nov  GRAB*FOOD  −RM 12.50  │
│   Expense · History only        │  ← locked (before balance date)
│   (before balance date)         │
│ ☑ 09 Nov  PAYMENT    RM 500.00  │  ← Credit card repayment auto-tag
│   Transfer (auto-tagged)        │
│   ☐ Link Maybank expense (8 Nov)│  ← starts unticked; turns asset tx into transfer
│ ☐ 10 Nov  UNIFI      −RM 129.00 │  ← Slice 10 bill match (unchecked)
│   ⓘ Matches auto-logged bill    │
│     "Unifi Fibre" — saving      │
│     marks it Paid               │
│ ☐ 11 Nov  COFFEE     −RM 14.00  │
│   ⚠ Possible duplicate of       │
│     captured tx on 11 Nov       │
│ ┌─────────────────────────────┐ │
│ │    Save 36 transactions     │ │
│ └─────────────────────────────┘ │
└─────────────────────────────────┘
```

**Preview rules**
- **Target account picker (Req 78.1–78.2):** Required before Save is enabled. Preselected automatically when a long account number in the statement ends with the last 4 digits of **exactly one** active account (helper `"Matched by **** 1234"`; full number is never stored or shown). Changing the target account re-runs planning (duplicates, history-only defaults, repayment tags, bill matches, and before/after balance).
- **Before & after balance (Req 79.5):** Live summary right under the target picker (`Balance: X → Y` for assets; `Outstanding: X → Y` or `In credit X` for overpaid revolving accounts). Shows `(no change)` when selected rows are all history only.
- **History only controls (Req 79.1–79.4):**
  - Rows dated **before** target `balance_as_of` date are locked as `History only (before balance date)` and never mutate the balance.
  - Rows dated **on or after** the anchor date affect the balance by default. A global `History only` switch (off by default) toggles all eligible rows at once; each eligible row also has a per-row `History only` switch inside its row-edit bottom sheet.
- **Card repayment tagging & linking (Req 80.1–80.3):**
  - When target is a Credit card and a credit row contains `PAYMENT`, `THANK YOU`, `IBG`, or `DUITNOW`, Preview auto-tags it as `Transfer` (editable back to `Income`/`Expense` in the row sheet without altering source hash).
  - When an unpaired Expense of the same amount on an asset account lies within ±3 days, the row shows a checkable `"Link {Asset account} expense ({Date})"` option that **starts off (unticked)**, with helper `"Turns that expense into this transfer; no duplicate row added."`
- **Duplicate flags (Req 81):** Flagged rows start **unchecked** with specific reason text:
  - Phase 1 duplicate on target or unassigned: `"⚠ Possible duplicate of \"{Title}\" on {Date}"`
  - Captured tx on target (same amount, direction, date): `"⚠ Possible duplicate of captured transaction on {Date}"`
  - Transfer touching target (same amount, direction, ±1 day): `"⚠ Possible duplicate of transfer on {Date}"`
- **Bill match flag (Req 92.6, Slice 10):** A row matching a logged, unconfirmed bill cycle starts **unchecked** with `"Matches auto-logged bill \"{Bill title}\" ({Due date}) — saving marks it Paid"`. Saving the import marks that cycle Paid without creating a duplicate row.
- **Row edit bottom sheet:** Edits **Type** (`Expense` / `Income` / `Transfer`), **Title**, **Category** (hidden for Transfer), **History only** toggle (when date ≥ anchor date), and **Link asset expense** toggle (when available, starting off).

**New Preview states**

| State | What shows |
|---|---|
| **No target account selected** | Target picker shows `"Choose an account"` (required); bottom button disabled reading `"Choose an account to save"`. |
| **Target selected, re-planning** | Brief inline progress indicator while duplicate/repayment plan recomputes; Save disabled until ready. |
| **All rows history only** | Balance line shows `"Balance: X → X (no change)"`; Save remains enabled. |
| **Error: save failed** | Phase 1 rollback dialog `"Import failed. Nothing was saved."` with **Try again** and **Cancel**. |

#### P2.8 Unassigned assignment sheet — Slice 9 (Req 85.3–85.4, 86)

Opened by tapping a row in Home's `Unassigned` filter, or tapping **Assign / Change** on Transaction Detail.

```text
┌─────────────────────────────────┐
│ Assign account    [View details]│
│ Coffee · −RM 12.00 · Mon 7 Dec  │
│ Captured from Maybank MAE       │
│ ─────────────────────────────── │
│ ( ) Maybank Savings   **** 1234 │
│ (•) TNG eWallet                 │
│ ( ) CIMB Cash Rebate  **** 5678 │
│ ( ) Unassigned (clear)          │  ← Detail "Change" mode only
│ ─────────────────────────────── │
│ ☐ Always use this account for   │  ← captured rows only; starts unticked
│   Maybank MAE                   │
│   Links this app to the account.│
│   Notification text isn't saved.│
│ ⚠ Maybank MAE is already linked │  ← shown when ticked & linked elsewhere
│   to Maybank Savings. Both will │
│   need last 4 digits or a       │
│   keyword alias to tell apart.  │
│ ─────────────────────────────── │
│ ⇄ Convert to Transfer        ›  │
│        [ Cancel ]  [  Assign  ] │
└─────────────────────────────────┘
```

**Rules & states**
- **Before-anchor notice (Req 72.4):** When the selected account's `balance_as_of` is after the transaction date, shows `"Dated before {Account}'s balance date. Assigning won't change its balance."`
- **App linking (Req 86.2–86.4):** Checkbox `"Always use this account for {App name}"` appears **only** when the row was captured (`source_package != null`) and **starts off (unticked)**. Never keeps notification text. When `{App name}` is already linked to another active account, displays the warning above.
- **Convert to Transfer (Req 86.1):** Tapping `Convert to Transfer ›` switches directly into the Convert to Transfer sheet (§P2.6.2).

| State | What shows |
|---|---|
| **Empty (no selection yet)** | Active accounts listed unselected; **Assign** button disabled until an account is picked. |
| **No active accounts** | `"All accounts are archived. Restore or add an account to assign."` with **Open Accounts**. |
| **Filled** | Account selected; optional app-link checkbox (starting unticked) & warning shown when applicable; **Assign** saves, updates balance and Unassigned badge live, snackbar `"Assigned to {Account}"`. |
| **Error: write failed** | Snackbar `"Couldn't assign account. Nothing was changed."`; sheet stays open. |

#### P2.9 Recurring bills & reminders — Slice 10 (Req 89–95)

##### P2.9.1 Bills screen (Upcoming & All)

```text
┌─────────────────────────────────┐
│ ←  Bills                     +  │
│ ┌─────────────────────────────┐ │
│ │ Monthly commitment          │ │
│ │ RM 1,184.00 / mo            │ │  ← active bills only
│ │ 4 active bills · 1 paused   │ │
│ └─────────────────────────────┘ │
│ ⚠ Reminders are off. Allow      │  ← only if reminder set & perm denied
│   notifications to get alerts.  │
│                    [ Turn on ]  │
│                                 │
│ DUE SOON (NEXT 7 DAYS)          │
│ ┌─────────────────────────────┐ │
│ │ 🎬 Netflix          −RM 55.00│ │
│ │ Overdue 1d · Manual · CIMB  │ │
│ │    [ Skip ]  [ Confirm paid ]│ │
│ └─────────────────────────────┘ │
│ ┌─────────────────────────────┐ │
│ │ ⚡ Unifi Fibre     −RM 129.00│ │
│ │ Due in 2d · Logged · Maybank│ │
│ │ Logged, not yet confirmed   │ │
│ │    [ View ]     [ Confirm ] │ │
│ └─────────────────────────────┘ │
│ ┌─────────────────────────────┐ │
│ │ 🚗 Car Loan       −RM 850.00│ │
│ │ Due in 5d · Maybank → Car   │ │
│ │    [ Skip ] [Mark paid early]│ │
│ └─────────────────────────────┘ │
│                                 │
│ ALL BILLS                       │  ← tap any bill to edit, pause/resume, or delete
│ • Unifi Fibre · Monthly (15th) ›│
│   RM 129.00 · Auto-Log · Next 15 Jan │
│ • Netflix · Monthly (12th)     ›│
│   RM 55.00 · Manual · Next 12 Jan│
│ • Gym · Monthly · [Paused]     ›│
│   RM 150.00                     │
└─────────────────────────────────┘
```

- **Managing a bill:** Tapping any bill in `ALL BILLS` opens **Edit bill** (§P2.9.2), where **Pause** (or **Resume** when paused) and **Delete** live.
- **Confirm payment / Mark paid early dialog (Req 90.4, 91.2):** Shows bill title, paying account, due date, and an editable **Amount** input prefilled with the bill's amount (`Confirm` writes/confirms the transaction and advances the next due date).
- **Skip cycle dialog (Req 90.4):** `"Skip {Title} for {Due date}? No transaction will be recorded. Next due date will move to {Next date}."` with **Cancel** and **Skip**.

**Bills screen states**

| State | What shows |
|---|---|
| **Empty (0 bills, ≥1 eligible account)** | Commitment card `RM 0.00 / mo`, plus `"No recurring bills yet."`, helper `"Track subscriptions, rent, utilities, and loan instalments."`, primary button **Add bill**. |
| **Empty (0 eligible accounts)** | `"Add an asset, credit card, or BNPL account first to set up recurring bills."` + **Add account** button. |
| **Empty due soon, has bills** | Commitment card + `"Nothing due in the next 7 days."` + All bills list below. |
| **Filled** | Commitment card + Due soon & overdue cards + All bills list (active, paused, ended). |
| **Reminders off** | Warning banner when ≥1 bill has a reminder set and `POST_NOTIFICATIONS` is denied; bills continue to function normally (Req 94.3). |
| **Error: DB read failed** | `"Couldn't load your bills."` with **Try again**. |
| **Error: action failed** | Snackbar `"Couldn't update bill. Nothing was changed."` |

##### P2.9.2 Add / Edit bill form (Req 89, 90, 94.1, 94.3)
- **Fields:**
  - **Title** (required)
  - **Amount type:** `[ Fixed ][ Variable ]` + **Amount** (`Amount` for Fixed, `Estimated amount` for Variable; required, > 0)
  - **Frequency:** Dropdown (`Daily`, `Weekly`, `Every 2 weeks`, `Monthly`, `Yearly`, `Custom`). Choosing `Custom` reveals `Every [ N ]` + unit (`Days`, `Weeks`, `Months`, `Years`).
  - **Next due date:** DatePicker (required; today or later on Add, Req 89.2). Helper for monthly/yearly days 29–31: `"Falls on the last day in shorter months."`
  - **Ends (optional):** `Never`, `On date` (DatePicker ≥ next due), `After N cycles` (integer ≥ 1).
  - **Paying account** (required): Active asset or revolving accounts only (excludes Loans and archived accounts).
  - **Repays loan (optional):** Shown when ≥1 active Loan exists (`None` + active Loans). Helper: `"Counts as an expense and lowers this loan's outstanding balance."`
  - **Category** (required): Expense category chips including **Subscriptions** and **Insurance** (Req 89.4).
  - **Mode:** `(•) Manual Confirm` (default; waits for confirmation with editable amount) or `( ) Auto-Log` (writes expense on due date as `Logged, not yet confirmed`, then reconciles with incoming notification/statement).
  - **Reminder (optional):** `Off`, `1 day before`, `2 days before`, `3 days before`. Selecting `1–3 days before` for the first time requests `POST_NOTIFICATIONS` (Req 94.3). If denied, shows inline notice `"Reminders are off because notification permission was denied. Your bill will still work."`
- **Manage bill actions (Edit mode only, Req 89.1, 90.5):**
  - Top bar / management section provides **Pause** (or **Resume** when paused) and **Delete (`🗑`)**:
    - **Pause:** Immediately pauses the bill (writes nothing and stops reminders); shows paused banner on the form and returns or updates state with snackbar `"Bill paused"`.
    - **Resume:** Shows brief confirmation `"Resume {Title}? Starts from the next upcoming due date. Missed cycles won't be filled in."` with **Cancel** and **Resume**; snackbar `"Bill resumed"`.
    - **Delete:** Opens `ConfirmDialog` `"Delete {Title}? Past transactions will be kept."` with **Cancel** and **Delete** (error colour); pops back to Bills with snackbar `"Bill deleted"`.

**Add / Edit bill states**

| State | What shows |
|---|---|
| **Empty (Add)** | Blank title, Fixed, blank amount, Monthly, Next due = today, Ends = Never, Paying account unset (preselected if only 1 eligible), Category unset, Manual Confirm, Reminder = Off. |
| **Filled** | Valid inputs; Edit mode includes Pause/Resume and Delete actions; Back/Cancel when dirty asks `"Discard changes?"`. |
| **Error: validation** | Inline: `"Enter a bill title"`, `"Enter an amount greater than 0"`, `"Amount is too large"`, `"Enter a number of 1 or more"`, `"Next due date must be today or later"`, `"End date must be on or after the next due date"`, `"Enter at least 1 cycle"`, `"Choose a paying account"`, `"Choose a category"`. |
| **Error: write failed** | Low-storage snackbar (§2); draft stays on screen. |

##### P2.9.3 Settings & reminder notifications additions (Req 89, 94)
- **Settings** gains a **BILLS & REMINDERS** section (below `CATEGORIES`):
  - **Recurring bills:** `"{N} active · RM X/mo ›"` (or `"None set up ›"`) → opens **Bills**.
  - **Reminders status:**
    - *No reminders enabled yet:* `"Off · Set a reminder on a bill or debt account to turn on."` (never prompts for permission here, Req 94.3).
    - *Permission granted & active:* `"On · {N} bills, {M} debt accounts"` + helper `"Reminders run daily in the background and may not arrive at an exact time. Amounts are hidden on a locked screen."` (Req 94.4–94.5).
    - *Permission denied:* Inline warning `"Reminders are off. Bills still track normally."` + **[ Allow notifications ]** button.
- **Categories (`UI.md §6.3`):** Expense tab now includes `Subscriptions` and `Insurance`.
- **Lock-screen notification copy (Req 94.4):** Private notification shows bill/account name and due date (with amount only when unlocked); locked-screen public version reads `"Upcoming payment reminder"` with **no amounts**.

#### P2.10 State coverage checklist (Phase 2)

| Screen / Sheet / Dialog | Empty | Filled | Error |
|---|---|---|---|
| **Accounts tab** | No accounts · archived-only | Asset, Revolving (incl. overpaid `"In credit"`), Loan cards + Archived collapsible | DB read failed |
| **Add / Edit account** | Blank form | Asset / Revolving / Loan fields + aliases + live counterpart + due-day auto-reminder prompt | Inline field errors · family-change locked · permission denied · storage full |
| **Account detail** | No transactions | Family card (incl. overpaid `"In credit"`) + aliases + history-only tags + list · archived banner | Account not found · DB read failed |
| **Adjust Balance dialog** | Blank input + current shown | Live diff preview + same-day statement notice | Invalid/large amount · write failed |
| **Archive / Delete dialogs** | 0-tx delete · ≥1-tx archive/unassign | Non-zero balance net worth warning | Write failed |
| **Home (Phase 2)** | 0 accounts (Phase 1 view) · empty Unassigned · 0 bills (card hidden) | Net Balance + Liquid/Debt · Upcoming card · Unassigned badge · banners | DB read failed · banner action failed |
| **Transaction form (Phase 2)** | Unassigned default · insufficient accounts on Transfer | Account picker · Transfer From/To (no Loan destination) · Loan repay · before-anchor notice | Missing/same accounts · storage full |
| **Transaction detail (Phase 2)** | Unassigned account · read-only Adjustment | Transfer detail · Convert/Merge sheet (no Loan destination) · Split dialog · banners | Convert/merge/split failed |
| **Import preview (Phase 2)** | 0 accounts (Phase 1 view) · target unset · all history only | Preselected target · before/after balance · unticked repayment link · unchecked bill match | Target missing · save rollback |
| **Assignment sheet** | No selection · no active accounts | Account pick · unticked app-link checkbox + duplicate-link warning · before-anchor notice | Write failed |
| **Bills screen** | 0 bills · 0 eligible accounts · none due in 7d | Commitment card · Due soon/overdue · All bills (tap to edit/manage) · Confirm/Skip | DB read failed · action failed · reminders denied |
| **Add / Edit bill** | Blank form (Manual Confirm default) | Fixed/Variable · Custom interval · End/Cycles · Auto-Log/Manual · Reminder · Pause/Resume/Delete (Edit) | Inline validation · permission denied · storage full |
| **Settings (Phase 2)** | No bills · no reminders enabled | Bills summary · Reminders on + background/privacy note · new categories | Permission denied · setting write failed |

#### P2.11 Decisions

- **Home bills card with no bills:** Hidden when 0 bills exist (`Settings › Recurring bills` remains available to add the first bill).
- **Default bill execution mode:** A new bill defaults to **Manual Confirm**.
- **Revolving credit headline figure:** Credit card and BNPL accounts show **available credit** as the main figure (with `"Used: {outstanding} / {limit} ({percent}%)"` or `"In credit RM x"` when overpaid underneath).
- **Import preview bill match (Req 92.6):** A statement row matching an auto-logged, unconfirmed bill starts unchecked, and saving the import marks that cycle paid without adding a duplicate row.
