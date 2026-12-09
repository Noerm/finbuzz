# Claude Code — payment notification instructions

Role: implement live capture from payment-app notifications on Android.  
Start only after the ledger and Settings screens exist.  
Read `PRD.md` sections 8.2, 10, 11, and the notification rows in section 12. Follow the existing Room models and Compose screens.

## What you are good at here

Write and prove the Android `NotificationListenerService`: background delivery, permission state, duplicate updates, and on-device parsing.

## Instructions

Implement only live capture from payment-app notifications.

Build an Android `NotificationListenerService`:

- It runs only after the person turns capture on, grants system notification access, and selects at least one app.
- It reads title and body for selected packages only, on device.
- One amount plus a direction writes one transaction immediately. Direction words: paid, sent, spent, deducted, or successful payment means expense. Received, refund, credited, or incoming means income.
- Title is the merchant or counterparty when the text has one, otherwise the payment app name. Time is the notification post time. Category is empty. `source` is `notification`.
- The same notification key updates the existing row. The same app, amount, and normalized title within two minutes also updates that row instead of inserting another.
- No amount, more than one amount, or no direction goes to a local Needs review queue and does not change the balance. Raw notification text is kept only for that queue item and deleted when the person saves or dismisses it. Delete review items older than 30 days without writing them to the ledger.
- Capture off, or notification access revoked, stops new rows and keeps rows already saved.
- Notifications posted while the listener was not running are not backfilled.
- iOS is out of this slice. Do not add a listener for iOS.

Settings additions, Android only:

- Capture toggle, default off
- List of installed apps the person can select. Empty selection captures nothing
- A row that opens the system notification-access screen
- Show that access is off when the system permission is missing

## Tests

Use fake notification payloads, not a live bank app.

- “Payment of RM 12.50 succeeded” creates one expense of 1250 minor units
- Posting that same notification again leaves a single row
- A notification with two amounts creates a review item and leaves the balance unchanged
- A package the person did not select is ignored
- The service does not open a socket and does not log amounts, titles, or notification text

Do not add SMS permission, `INTERNET` permission, a bank API, or cloud parsing. When you finish, walk through each acceptance bullet in PRD section 8.2 and point to the test that proves it.
