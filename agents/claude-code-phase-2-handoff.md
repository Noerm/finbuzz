# Phase 2 handoff: slice 7 done, slice 8 next

For the next Claude Code session, which leads Kiro and Antigravity (agy). Written 2026-12-31 at commit `2925508`.

This is about where the work stands. The code contracts between Kiro and agy are in [`phase-2-handoff.md`](phase-2-handoff.md).

## Where things stand

- Slice 7 (accounts, anchored balances, Adjust Balance) is complete, tasks 7.0 to 7.8, and merged into `main`.
- `main` is 17 commits ahead of `origin/main`, counting the commit that adds this file. **Nothing has been pushed.** Push only when the person asks.
- Slices 8 to 10 are not started.
- The release APK was built from `2925508`: `app/build/outputs/apk/release/app-release.apk`. It has not been installed on the person's phone. It still says version 1.0, and installing it upgrades the database to schema 4, which the Phase 1 app can't open.

Folders and branches:

| What | State |
|---|---|
| Main folder | `main`, where Kiro works, on a branch per slice |
| `../finbuzz-agy` | agy's worktree, still on `phase-2/slice-7-ui` (`de3cec1`), which is behind `main` |
| `phase-2/slice-7`, `phase-2/slice-7-ui`, `phase-2/slice-7-fixes`, `phase-2/screen-plan` | Merged and kept |

## Last results

At `2925508`: 548 unit tests pass (1 skipped), with lint, `verifyManifestPermissions`, and `assembleRelease`. The device tests passed on `finbuzz_test`.

`CaptureFlowTest.accessGrantedAllowsTurningCaptureOnAndOff` failed in two full runs and passed on rerun. It asserts the switch right after the setting is saved, before the screen may have redrawn. Slice 7 did not change it or the capture code.

Tried on the emulator: add, edit, and list accounts; Adjust Balance; assign a transaction; archive and restore; delete and unassign; upgrade from the Phase 1 build; the full-number refusal in a name; the type limit. Covered by tests only: loan and BNPL accounts, assigning from Needs review, and the currency warning when only accounts exist.

## Next: slice 8

Tasks are in [`.kiro/specs/phase-2-money-accounts/tasks.md`](../.kiro/specs/phase-2-money-accounts/tasks.md), Requirements 74 to 81.

1. Kiro, on a new branch `phase-2/slice-8`: 8.1, 8.2a, 8.3a, 8.4a, 8.5a, 8.6, and a "Slice 8" section in `phase-2-handoff.md`.
2. Check the work, then merge into `main`.
3. In `../finbuzz-agy`, start `phase-2/slice-8-ui` from the new `main`.
4. agy: 8.2b, 8.3b, 8.4b, 8.5b.
5. Merge, then 8.7, the checkpoint.

Keep in mind:

- 8.1 adds `TxType.TRANSFER`. Every existing use of `TxType` needs checking, `ui/` included.
- Unassigning on account delete must not leave a transfer with both sides empty (74.3).
- Adding transfers changes the totals queries. Adjustment rows (`is_adjustment = 1`) must stay out of them.

## Decisions made while finishing slice 7

The person can reverse any of these.

| Decision | Where |
|---|---|
| A stated balance counts from the start of its minute, so a row entered in that minute is included. On Adjust Balance, earlier rows become history only | 71.2, 71.6, `AccountRules.anchorInstant` |
| With a balance and no transactions, the type can't move between asset and debt | 66.6 |
| Names, providers, and keywords with 8 or more digits in a run are refused. A date such as 2026-12-31 in a name is refused too; `1234  5678` with two spaces is not | 67.2 |
| Changing the currency asks first when only accounts exist | 66.7 |
| Adjust Balance is hidden on an archived account | UI.md |
| Bottom-bar label text stops growing at 150% | `AppNavHost.kt` |

## Still open from slice 7

- 73.5, pausing recurring bills, waits for slice 10. The net-worth and matching parts of 73.3 wait for slices 8 and 9.
- Account list subtotals and the due reminder field wait for slices 8 and 10.

## Running the agents

Both run headless and read and write files only. Run them in the background, then build, test, and commit yourself, one commit per task.

```bash
# Kiro, from the main folder
kiro-cli chat --no-interactive --trust-tools=fs_read,fs_write,grep,glob "<task>"

# agy, from ../finbuzz-agy
"$LOCALAPPDATA/agy/bin/agy" --mode accept-edits -p "<task>"
```

Their briefs are [`kiro-phase-2.md`](kiro-phase-2.md) and [`antigravity-phase-2.md`](antigravity-phase-2.md). Treat their reports as claims to check: in slice 7, some new tests were wrong and some code had gaps that only an audit found.

The person's permission to decide the agents' questions alone ("i give u full permission to complete this task") was given for slice 7. Ask again before assuming it for slice 8.

## Checks and traps

The build commands, the test emulator, and the known traps are in [`docs/architecture.md`](../docs/architecture.md). In addition:

- Set `JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"` and `ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"`.
- Wrap Gradle in `timeout 580`. A test run that never goes idle hangs instead of failing.
- `finbuzz_test` is the only emulator to test on. Don't use the person's other AVDs.
- [`claude-code-handoff.md`](claude-code-handoff.md) is the old slice 3 note. The Pixel 3a AVD it names no longer exists.
