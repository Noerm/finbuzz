# Phase 2 handoff: Kiro to agy

The contract between the two agents. Kiro adds one section per slice. agy builds that slice's screens from it.

## Order and merging

1. **Screen plan (task 7.0).** agy works in its own git worktree on the branch `phase-2/screen-plan`, changing `UI.md` only. Kiro can build slice 7 at the same time.
2. **Kiro's part of a slice.** Kiro works on the branch `phase-2/slice-N` in this folder: every Kiro task of the slice except the checkpoint, plus the section below. It is merged into `main` once the checks pass and the person accepts it.
3. **Before any screen code for slice 7,** both are on `main`: the approved screen plan and Kiro's slice 7.
4. **agy's part.** agy starts `phase-2/slice-N-ui` from that `main`, so the screens are built on the real code. It is merged into `main` once the checks pass and the person accepts it.
5. **Checkpoint.** Kiro runs the slice checkpoint on `main`, then may start the next slice. Kiro does not start it earlier: task 8.1 edits `ui/`, and would collide with screens still being built.

Where a merge conflicts on two ticks in `tasks.md`, keep both.

## What every section must contain

A summary is not enough. "Call `getAccounts()`" does not tell agy what comes back. Copy declarations from the committed source, with every name and type as written.

- **Commit:** the hash the declarations were copied from.
- **Repository functions:** file path, then each signature with parameter names, types, defaults, `suspend`, and return type.
- **Models:** the full declaration of every type those functions take or return, with each property's name, type, and nullability.
- **Enums and sealed types:** every case, with its properties.
- **Errors:** which results each function can return, what causes each, and what the person should see.
- **Screen rules:** what the screen must enforce itself, with requirement numbers.
- **Not ready:** anything the spec asks of this slice that the code does not offer yet.

Balances, available credit, utilization, paid-off percent, net worth, and before-and-after figures are properties of Kiro's models. agy does no money arithmetic.

A change to a declared signature updates this file in the same commit.

agy uses only names that appear here or in the source. If one is missing or differs from the source, agy stops and asks the person.

## Section template

````markdown
## Slice N: <name>

Commit: <hash>

### <path to repository file>

```kotlin
// signatures, copied
```

### Models, enums, and sealed types

```kotlin
// declarations, copied
```

### Errors

| Function | Result | Cause | What the person sees |
|---|---|---|---|

### Screen rules

### Not ready
````
