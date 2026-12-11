# Documentation

Start here. The project is built in **phases**. Each phase has its own page, its own spec folder, and its own section in the PRD, so a new phase never means rewriting an old one.

| Document | What it answers |
|---|---|
| [ROADMAP.md](ROADMAP.md) | Which phases exist, what each one covers, and what could come next |
| [phases/phase-1.md](phases/phase-1.md) | What Phase 1 delivered, which requirements and code it maps to, and how to check it still works |
| [architecture.md](architecture.md) | Where things live in the code, and the rules every phase keeps |
| [phases/phase-template.md](phases/phase-template.md) | A page to copy when you start the next phase |
| [../PRD.md](../PRD.md) | What the product is and why (product-level, all phases) |
| [../UI.md](../UI.md) | Every screen and its states, with a change log per phase at the end |
| [../.kiro/specs/finance-tracker/](../.kiro/specs/finance-tracker/) | Phase 1 requirements, design, and tasks (Requirements 1–65) |
| [../agents/](../agents/) | Instructions given to each coding agent |

## Starting a new phase

1. Copy `phases/phase-template.md` to `phases/phase-N.md` and fill in the goal, scope, and non-goals.
2. Add the phase to [ROADMAP.md](ROADMAP.md).
3. Add a short "Phase N" section to `PRD.md` (§14) with the new behaviour and acceptance lines. Leave the earlier phases' text alone.
4. Create a new spec folder, `.kiro/specs/phase-N-<name>/`, with its own `requirements.md`, `design.md`, and `tasks.md`. Number new requirements from 66 upward and slices from 7 upward, so references like "Requirement 52" always mean the same thing.
5. Add a "Phase N" entry to the change log at the end of `UI.md` for any screen that changes.
6. Build slice by slice. Each slice ends with the checks in [architecture.md](architecture.md#checks-every-slice-must-pass).
7. When the phase is done, tick its tasks, update its phase page and the ROADMAP, update `README.md`, and tag it `phase-N`.

Do not edit the Phase 1 spec to add new work. If a new phase changes an old rule, say so in the new phase's page and requirements, and note it in the old requirement.
