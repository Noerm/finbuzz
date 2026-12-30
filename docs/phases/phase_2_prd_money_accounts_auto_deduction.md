# Product Requirements Document (PRD): Phase 2 – Money Accounts, Auto-Deduction & Recurring Expenditures

## 1. Overview

Phase 2 introduces **Money Accounts**, **Automated Notification-Based Transaction Tracking**, and **Recurring Expenditures** to the finance tracking app. Users will be able to manage all their financial accounts (bank accounts, e-wallets, cash, credit cards, loans, and BNPL services) in one place. The app's notification listener will be upgraded to automatically match incoming transaction notifications to the right account, update balances or credit limits in real time, handle inter-account transfers without double-counting expenses, track recurring bills/subscriptions, and provide a net worth overview.

## 2. Objectives

* Provide users with a centralized view of their liquid cash, debt/payables, and net balance across multiple banks, e-wallets, and BNPL providers.
* Automate balance and credit limit updates upon receiving transaction notifications using a reliable 3-tier matching engine.
* Track recurring expenditures (subscriptions, utilities, rent, and installments) with upcoming due alerts and duplicate-prevention against incoming notifications.
* Prevent expense inflation by distinguishing inter-account transfers from actual spending.
* Keep account balances accurate over time through a review inbox for unmatched notifications and quick manual reconciliation.
* Ensure user privacy by allowing flexible display options for sensitive account numbers.

## 3. Functional Requirements

### 3.1. Account Management (Add, Edit, Delete)

Users must be able to create, view, edit, and delete money accounts. Each account must include the following fields:

| Field | Required | Description / Options |
| ----- | ----- | ----- |
| **Account Name** | Yes | Custom display name for the account (e.g., *"My Main Savings"*, *"TNG eWallet"*, *"Shopee BNPL"*). |
| **Account Type** | Yes | Dropdown selection: `Savings Account`, `Current Account`, `Cash`, `E-Wallet`, `Credit Card`, `Loan`, `BNPL (Buy Now Pay Later)`. |
| **Bank / Provider** | Yes | Selectable list with custom entry option (e.g., *Maybank, CIMB, Public Bank, Touch 'n Go (TNG), Shopee / SPayLater, Atome, GrabPay, Boost, etc.*). |
| **Account / Card Number** | Optional | Users can store either the **Full Account/Card Number** or just the **Last Digits** (e.g., last 4 digits) for notification matching. *Optional for e-wallets like TNG that do not use account numbers.* |
| **Display Masking Toggle** | Yes (if number provided) | Privacy toggle to display either the **Full Account Number** or **Last Digits Only** (e.g., `**** 1234`) in the UI. Defaults to *Last Digits Only*. |
| **Available Balance** | Yes (for Asset types) | Current available funds in the account (applies to *Savings, Current, Cash, E-Wallet*). |
| **Custom Notification Aliases** | Optional | Tags/keywords or Android app package names (e.g., `MAE`, `M2U`, `Maybank2u`) attached to the account to improve Tier 2 name-based notification matching. |

### 3.2. Credit Card, Loan & BNPL Tracking

When the selected Account Type is `Credit Card`, `Loan`, or `BNPL`, the account form and detail card must dynamically display and track:

* **Total Credit Limit:** The maximum credit/loan limit granted by the provider.
* **Available Credit Limit:** The remaining credit available to spend (automatically updated when transactions or repayments occur).
* **Credit Utilization Indicator:** A visual progress bar and percentage showing used credit vs. total limit (e.g., `Used: RM1,200 / RM5,000 (24%)`).
* **Statement Date & Payment Due Date:** Optional date fields that trigger **Billing Cycle Reminder Alerts** a configurable number of days before payment is due (e.g., 3 days before due date).

### 3.3. Notification Listener & 3-Tier Auto-Matching Logic

Whenever the app intercepts a transaction notification from a banking, e-wallet, or BNPL app, it records the transaction and attempts to link it to an existing Money Account using the following **3-tier fallback logic**:

1. **Tier 1: Match by Account/Card Number (Last Digits)**
   * The parser scans the notification text for account/card number patterns (e.g., `ending in 1234`, `****1234`, `x1234`).
   * If a match is found against a saved account's last digits, the transaction is linked to that account.
   * **Action:** Deduct the transaction amount from the account's `Available Balance` (or `Available Credit Limit` for Credit/Loan/BNPL).

2. **Tier 2: Match by Account Name, Provider, or Custom Alias**
   * If no account/card digits are detected in the notification (common for e-wallets like **Touch 'n Go eWallet**, **GrabPay**, or **ShopeePay**), the parser checks the notification's source app package name, title, and text body.
   * It matches against the user's saved `Account Name`, `Bank / Provider`, or `Custom Notification Aliases`.
   * **Action:** Deduct the transaction amount from the matched account's `Available Balance` (or `Available Credit Limit`).

3. **Tier 3: Unmatched Fallback (Unassigned Inbox)**
   * If neither the last digits nor the provider/account name/aliases match any saved account:
   * **Action:** Record the transaction normally without altering any account balance, and route it to the **Unassigned Transaction Inbox ("Needs Review")**.

### 3.4. Inter-Account Transfers (Prevent Double-Counting)

Moving money between a user's own accounts (e.g., topping up TNG eWallet from Maybank, or paying off a Credit Card/BNPL bill) must not be counted as an expense.

* **Transfer Transaction Type:** Introduce `Transfer` alongside `Expense` and `Income`.
* **Dual-Account Update:** A transfer requires a **Source Account** (deducted) and a **Destination Account** (added/credit limit restored).
* **Reporting Exclusion:** Transfers are excluded from monthly spending reports and cashflow totals so reports remain accurate.

### 3.5. Recurring Expenditures (Subscriptions & Scheduled Bills)

Users must be able to set up and track recurring expenses such as rent, utilities, internet, streaming subscriptions, insurance, and loan installments.

| Field | Required | Description / Options |
| ----- | ----- | ----- |
| **Title / Merchant** | Yes | Name of the recurring expense (e.g., *"Netflix"*, *"Unifi"*, *"House Rent"*, *"Car Installment"*). |
| **Amount Type & Value** | Yes | `Fixed` (exact amount, e.g., RM55) or `Variable` (estimated amount, editable upon payment, e.g., electricity bill). |
| **Frequency** | Yes | `Daily`, `Weekly`, `Bi-Weekly`, `Monthly`, `Yearly`, or `Custom Interval` (e.g., every 3 months). |
| **Start Date / Next Due Date** | Yes | The next scheduled billing date; automatically advances after each cycle. |
| **End Date / Total Cycles** | Optional | Useful for fixed-term installments (e.g., 12-month BNPL or phone installment) so the recurring rule stops automatically. |
| **Linked Account** | Yes | The Money Account that pays for this recurring expenditure. |
| **Category** | Yes | Expense category (e.g., *Subscriptions, Utilities, Housing, Insurance*). |
| **Execution Mode** | Yes | `Auto-Log` (automatically creates the transaction and deducts from the linked account on the due date) or `Manual Confirm` (prompts the user to confirm/edit the amount before deducting). |
| **Reminder Alert** | Optional | Push notification reminder (e.g., 1–3 days before the due date). |

* **Upcoming Bills View:** Display a dedicated list/widget showing upcoming recurring payments (e.g., *"Due in next 7 days"*) and the **Total Monthly Recurring Commitment**.
* **Pause / Skip / Mark as Paid:** Users can pause a subscription, skip a single billing cycle, or manually mark an upcoming bill as paid early.

### 3.6. Unassigned Transaction Inbox ("Needs Review")

* **Review Queue:** A dedicated section or badge displaying all Tier 3 unmatched transactions waiting for account assignment.
* **Quick Assignment:** Users can tap an unmatched transaction to assign it to an existing account (or convert it into a `Transfer`), which immediately updates the corresponding account balance.
* **Smart Learning Toggle:** Include a *"Remember this sender/keyword for this account"* toggle during assignment. When enabled, the app automatically saves the notification's sender/keyword to that account's **Custom Notification Aliases** for future Tier 2 auto-matching.

### 3.7. Quick Balance Reconciliation

Because notifications can occasionally be missed (e.g., offline device, silent auto-debits, or OS battery restrictions), users need a frictionless way to resync balances.

* **Adjust Balance Action:** Each account detail view includes an **"Adjust Balance"** button.
* **Auto-Difference Calculation:** The user enters the actual real-world balance (or available credit limit). The app calculates the difference and automatically creates a labeled `Balance Adjustment` transaction entry so the audit trail remains intact without skewing regular spending categories.

### 3.8. Net Worth & Cash vs. Debt Summary

Add a top-level summary widget on the main dashboard that aggregates all active accounts into three clear metrics:

* **Total Liquid Cash:** Sum of `Available Balance` across all `Savings`, `Current`, `Cash`, and `E-Wallet` accounts.
* **Total Debt / Payables:** Sum of used balances/outstanding amounts across all `Credit Card`, `BNPL`, and `Loan` accounts.
* **Net Balance:** Calculated as $\text{Total Liquid Cash} - \text{Total Debt / Payables}$.

## 4. User Stories

* **As a user**, I want to add my savings accounts, e-wallets, and credit cards so I can track my liquid cash, debt, and net worth in one place.
* **As a privacy-conscious user**, I want to toggle between showing my full account number or only the last 4 digits so sensitive details stay hidden in public.
* **As a credit card / BNPL user**, I want to see my available credit limit, utilization percentage, and upcoming payment due dates so I don't overspend or miss a bill.
* **As a TNG eWallet user**, I want to attach custom aliases (or rely on app name matching) so notifications without account numbers still deduct from my TNG balance automatically.
* **As a person tracking my spending**, I want e-wallet top-ups and credit card repayments recorded as transfers so they don't inflate my monthly expenses.
* **As a subscriber**, I want to register my monthly bills and subscriptions so I get reminded before they are due and know my total monthly recurring commitments.
* **As a user**, I want an inbox for unrecognized notifications where I can assign them and teach the app to recognize that sender next time.
* **As a user**, I want a quick "Adjust Balance" option so I can easily fix my balance if a bank notification was missed.

## 5. Edge Cases & Considerations

* **Duplicate Prevention (Recurring vs. Notification):** If a recurring expenditure is set to `Auto-Log` and a bank/e-wallet notification arrives for the same linked account and similar amount within a short window (e.g., $\pm 2$ days of the due date), the app should flag or merge them as a single reconciled transaction rather than deducting the balance twice.
* **Duplicate Last Digits:** If a user has two different bank accounts ending in the same 4 digits (e.g., Maybank `1234` and CIMB `1234`), Tier 1 matching should cross-check both the **last digits** AND the **Bank/Provider or app package name**.
* **Incoming Funds & Refunds:** If a notification indicates a credit/deposit (e.g., *"You received RM50"* or *"Refund"*), the app must **add** to the `Available Balance` (or restore the `Available Credit Limit`) rather than deduct.
* **Multiple Accounts Under Same Provider:** If a user has two accounts under the same provider without account numbers, the matcher should prioritize accounts with matching custom aliases, default to the primary account, or route to the Unassigned Inbox if ambiguous.
* **Data Security:** Full account/card numbers stored in the app must be encrypted at rest (local encrypted storage or encrypted database fields).

## 6. Acceptance Criteria (Phase 2)

* [ ] User can add, edit, and delete accounts with all required fields, including custom notification aliases.
* [ ] Toggling number visibility switches cleanly between full number and masked last digits.
* [ ] Selecting `Credit Card`, `Loan`, or `BNPL` reveals Total Credit Limit, Available Credit Limit, utilization indicator, and Statement/Due Date fields with reminder alerts.
* [ ] Tier 1 (last digits) and Tier 2 (name/provider/alias) notifications automatically record transactions and accurately update the matched account's balance or credit limit.
* [ ] Tier 3 (unmatched) notifications are safely recorded and placed into the Unassigned Transaction Inbox without modifying balances.
* [ ] Assigning an unmatched transaction updates the target account balance and optionally saves the sender/keyword as a custom alias.
* [ ] Recording a `Transfer` deducts from the source account, adds to the destination account, and excludes the amount from expense totals.
* [ ] User can create, edit, pause, skip, and delete recurring expenditures with fixed or variable amounts, custom frequencies, linked accounts, and due-date reminders.
* [ ] Recurring expenditures set to `Auto-Log` deduct from the linked account on the due date and prevent duplicate deductions if a matching bank notification arrives.
* [ ] Using "Adjust Balance" updates the account to the entered amount and logs a `Balance Adjustment` entry.
* [ ] Dashboard accurately displays Total Liquid Cash, Total Debt / Payables, Net Balance, and Upcoming Recurring Bills.