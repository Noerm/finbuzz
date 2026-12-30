Here are the settled decisions for all open points. Please proceed to draft `phase-2.md`, the new spec folder, requirements starting at `REQ-66`, and the roadmap update.

### Settled Decisions

1. **Tier 1 Matching (Directionality & App Scoping)**
   - Scope candidate accounts by the notification's **source app package** first, then parse directional context around the last 4 digits:
     - Source patterns (`from ... XXXX`, `card ending XXXX`, `charged to ... XXXX`) → bind as **source account**.
     - Destination patterns (`to ... XXXX`, `into ... XXXX`, `credited to ... XXXX`) → bind as **destination account** (never deduct from it).
   - If a transfer notification only shows destination digits and multiple accounts exist under that bank, leave the source unassigned.

2. **Automatic Transfer Pairing**
   - Use a **±15 minute sliding window**: when a credit/income arrives, check for an opposing debit/expense with the **exact same amount** on a **different account**.
   - **Auto-merge into `Transfer`** if transfer/reload keywords (`top up`, `reload`, `DuitNow`, `transfer`, `TNG`, `payment`) are present; otherwise **prompt/suggest merge**.
   - Always support a manual **"Convert to Transfer"** action on any transaction.

3. **Statement Import**
   - Require selecting (or auto-detecting) a **Target Account** during import.
   - Use each account's `balance_as_of` anchor timestamp (set at creation or `Adjust Balance`):
     - Rows dated **before** `balance_as_of` import as **history only** (no balance mutation).
     - Rows dated **after** `balance_as_of` update the balance (include a *History Only* toggle in preview).
   - In import preview, auto-tag credit rows on Credit Card accounts matching repayment keywords (`PAYMENT`, `THANK YOU`, `IBG`, `DUITNOW`) as `Transfer` instead of `Income`.

4. **Existing Data & Home Balance**
   - Keep existing transactions as `account_id = NULL` (displayed as *Unassigned / Legacy*); do not force-migrate them.
   - Compute account balances as: `Current Balance = Anchor Balance + sum(Account Transactions after Anchor Timestamp)`.
   - **Home Screen:** Show the existing all-time cashflow balance when 0 accounts exist; switch the hero metric to **Net Balance** (`Total Liquid Cash - Total Debt`) once 1+ accounts exist. Monthly Income/Expense totals continue aggregating all transactions (assigned + legacy).

5. **"Needs Review" vs. Unassigned**
   - Keep `Needs Review` strictly for unclear/unparsed notifications **outside the ledger** (excluded from totals).
   - Tier 3 unmatched-account notifications record into the ledger immediately with `account_id = NULL` and are surfaced via an **`Unassigned` filter/badge** on the Transactions list.

6. **Loans vs. Revolving Credit**
   - **Revolving (`credit_card`, `bnpl`):** Track `credit_limit` and `outstanding_balance`; compute `available_credit = credit_limit - outstanding_balance` (repayments restore available credit).
   - **Installment (`loan`):** Track `outstanding_balance` and optional `original_principal`; **no credit limit or available credit** (show a *Paid Off %* progress bar instead).

### Smaller Gaps

- **Permissions & `verifyManifestPermissions`:** Use **WorkManager** for daily bill reminders/auto-log to avoid exact-alarm permissions. Only add minimal required permissions (e.g., `POST_NOTIFICATIONS` if missing) to the `verifyManifestPermissions` allowlist and document the diff in the spec.
- **Account Numbers:** Store **last 4 digits only** in Phase 2 (drop full-number storage and encryption overhead).
- **Deleting Accounts:** Default to **Archive (soft delete)** when an account has transactions; allow hard delete only if transaction count is 0 (or offer *"Delete & unassign transactions"*).
- **Recurring Bills & Duplicates:**
  - *Similar amount:* Exact match for fixed bills; **±10% within ±3 days** of due date for variable bills.
  - *Duplicates:* **Flag, don't silently merge**—except when an incoming notification matches a pending recurring bill, in which case link it and mark the bill `Paid` instead of creating a second row.
- **Budgets Reference:** Remove all references to budgets; refer only to **monthly spending reports and cashflow totals**.

### Build Order & Repo Conventions
Approved—structure the spec around the 4 incremental milestones:
1. **M1:** Accounts, anchor-based balances (with Loan vs. Revolving split), & Adjust Balance
2. **M2:** Transfers, Statement Import account-binding, & Net Worth Summary
3. **M3:** Directional Notification Matching, Transfer Auto-Pairing, & Unassigned filter
4. **M4:** Recurring Bills & Duplicate Prevention

Go ahead and generate `phase-2.md`, the spec folder, `REQ-66+` requirements, and the roadmap update.