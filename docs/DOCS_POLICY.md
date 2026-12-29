# ShiftPay Docs Policy

This document defines the canonical documentation workflow for all ShiftPay
agents and worktrees.

## Canonical Source

`/home/oleksandr/Projects/ShiftPay/docs` on the root `main` worktree is the
canonical documentation location and the single source of truth for:

- product specifications
- API contracts
- architecture decisions
- mobile UX expectations
- mobile visual and interaction design
- task coordination

The canonical docs are:

- `/home/oleksandr/Projects/ShiftPay/docs/API.md`
- `/home/oleksandr/Projects/ShiftPay/docs/SPEC.md`
- `/home/oleksandr/Projects/ShiftPay/docs/ARCHITECTURE.md`
- `/home/oleksandr/Projects/ShiftPay/docs/MOBILE_UX.md`
- `/home/oleksandr/Projects/ShiftPay/docs/UI_DESIGN_SYSTEM.md`
- `/home/oleksandr/Projects/ShiftPay/docs/TASKS.md`

[UI_DESIGN_SYSTEM.md](UI_DESIGN_SYSTEM.md) identifies the visual direction,
historical reference and screen-specific approval criteria. Images guide
presentation only. Canonical Markdown governs product behavior, routes, roles,
statuses, data and calculations.

## Start With Docs

For new features, business rules and APIs, follow Docs → Backend → Mobile.
For approved visual-only changes, follow Docs → Mobile. In both paths, an
independent reviewer checks the applicable canonical docs read-only. Docs
addresses findings and repeats review until `NO FINDINGS`. The owner integrates
the reviewed docs before production implementation starts. For backend changes,
complete independent backend review and owner integration before Mobile.
The owner performs all commits, pushes and merges. Other exceptions require
explicit coordinator approval.

## Design in Code

Once these process rules have passed independent review and the owner has
integrated them, Designer may explore composition in
`/home/oleksandr/Projects/design` on `feature/ui-prototype` before production
docs adopt a new layout. This exception covers only the experiment approved
in Architect's assignment. The existing production specification applies in
full until the corresponding canonical changes are reviewed and integrated.
Use [TASKS.md](TASKS.md#design-in-code) for the new cycle.

Record each proposal in the task or Designer's report, without a second
specification. Include:

- screen, role, current requirement and source;
- proposed change, functional invariants and where each action remains available;
- available fields and sources, demonstration values, missing data and limits;
- scenarios, checks, variant, revision, local changes and approval status.

Designer submits the prototype and evidence under
[Design Fidelity Review](UI_DESIGN_SYSTEM.md#design-fidelity-review). The
owner approves a specific variant and revision, including any accepted
adaptations. Docs records the decision in the affected canonical documents,
including `SPEC.md` where a product requirement changes. An independent
reviewer checks consistency against the approved revision, including API
availability and existing behavior. After corrections and repeat review, the
owner integrates the docs and transfers the approved UI-only commit by SHA
to Mobile as described in [ARCHITECTURE.md](ARCHITECTURE.md#design-in-code-prototype-planned).
Mobile then connects the components to the existing screens. QA independently
reviews the integration and returns findings to the author. The owner separately
accepts the integrated screen.

A demo approval covers only the agreed presentation. Identify the portions
supported by the current contract before handoff. Any new financial metric
requires a separate owner decision, business requirements and API contract
through Docs → Backend → Mobile.

## Agent Responsibilities

Designer, Backend and Mobile must read the canonical docs from the root `main`
worktree before implementation. Agent-local or worktree-local docs are not the
authority if they differ from canonical docs.

[AGENTS.md](../AGENTS.md) defines role boundaries. Architect coordinates the
experiment and resolves conflicts. Designer owns the prototype and its evidence.
Docs owns canonical decisions. Mobile owns production integration. Independent
reviewers report findings to the author and leave corrections to that author.

Backend owns backend, API, and business-rule implementation docs during a
backend PR only when implementation reveals a required correction.

Mobile must not duplicate backend contract docs. Mobile reads canonical docs as
read-only source material and changes only mobile-owned docs or tasks when
needed.

If implementation requires a change to an API contract or business rule, the
agent must explicitly report "docs change required" and must not silently
diverge from canonical docs.

## Worktree Sync Rules

Do not use `rsync docs/` between worktrees as a normal workflow.

If an agent worktree has docs that differ from canonical docs:

1. Pull `main` with git when the worktree is clean and it is safe to update.
2. If there are uncommitted changes, conflicts, or uncertainty about overwriting
   docs, report the situation to the coordinator or user.
3. Do not overwrite canonical docs with agent-local copies unless explicitly
   instructed.

Designer reads root main directly. Keep prototype work in design and follow
the approved SHA handoff without copying dependencies between worktrees.

## Definition of Aligned Work

An implementation is aligned with the docs workflow when:

- required canonical docs were read before implementation
- feature or contract changes were documented before code work, unless an
  approved exception exists
- any design experiment stayed within its recorded scope and production work
  followed the reviewed, integrated screen decision and approved SHA handoff
- implementation does not silently change API or business rules away from
  canonical docs
- backend and mobile documentation ownership boundaries were respected
