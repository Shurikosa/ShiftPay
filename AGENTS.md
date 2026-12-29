# ShiftPay global instructions

This is a monorepo for ShiftPay.

Main modules:
- backend: Spring Boot API and Vaadin admin UI
- mobile: React Native app
- webadmin/web-admin: historical or placeholder admin dashboard directories; do not use for MVP unless explicitly requested
- docs: specifications and architecture
- infra: Docker and deployment

Do not make unrelated changes across modules.
If working in one module, avoid changing other modules unless the task explicitly requires it.
Update docs when public API or business rules change.

## Canonical Docs Workflow

Canonical product documentation lives in `/home/oleksandr/Projects/ShiftPay/docs`
on the root `main` worktree. Treat it as the single source of truth for product
specs, API contracts, architecture, mobile UX, and task coordination.

Before starting feature, business-rule, or API work, update the canonical docs
first. Backend, Mobile, and Designer must read these canonical files from the
root `main` worktree before implementation:

- `/home/oleksandr/Projects/ShiftPay/docs/API.md`
- `/home/oleksandr/Projects/ShiftPay/docs/SPEC.md`
- `/home/oleksandr/Projects/ShiftPay/docs/ARCHITECTURE.md`
- `/home/oleksandr/Projects/ShiftPay/docs/MOBILE_UX.md`
- `/home/oleksandr/Projects/ShiftPay/docs/UI_DESIGN_SYSTEM.md`
- `/home/oleksandr/Projects/ShiftPay/docs/TASKS.md`

Do not use `rsync docs/` between worktrees as a normal workflow. If an agent
worktree has docs that differ from canonical docs, pull `main` with git when it
is safe to do so. If there are uncommitted changes or conflicts, report the
situation to the coordinator or user instead of overwriting docs.

Production work follows Docs → Backend → Mobile for features, business rules,
and APIs, and Docs → Mobile for approved visual-only changes. Independent
review and owner integration of the applicable canonical docs precede
implementation. The scoped Design in Code exception in
[DOCS_POLICY.md](docs/DOCS_POLICY.md) applies after those process rules are
reviewed and integrated. Other exceptions require explicit coordinator approval.

Backend owns backend, API, and business-rule implementation docs during a
backend PR only when implementation reveals a required correction. Mobile must
not duplicate backend contract docs; it reads canonical docs read-only and
changes only mobile-owned docs or tasks when needed. If implementation requires
an API or business-rule change, the agent must explicitly report "docs change
required" and must not silently diverge from canonical docs.

## Design in Code

- Architect defines experiment boundaries, resolves conflicts, assigns work,
  and coordinates handoffs. Report conflicting sources to Architect.
- UI/UX Designer Agent (Designer) works in `/home/oleksandr/Projects/design`
  on `feature/ui-prototype`. Within the approved task, Designer prepares
  concepts, interactive prototypes, shared presentation components and typed
  scenarios, checks them on device, and submits composition, interactions,
  accessibility and visual evidence for approval. Keep prototype changes in
  design through the approved revision handoff. Designer must not independently
  change product requirements, API, backend, calculations, authorization,
  production navigation or integrated screens in the Mobile worktree.
- Docs records approved decisions in canonical docs on root main.
- Mobile integrates the approved components with real data and actions.
  Backend participates only for separately approved API or business-rule work.
- QA independently reviews the integrated code and verifies the app on device.
  In independent review, record discrepancies and return findings to the
  responsible author for correction. Keep code and docs read-only.
- The product owner separately approves the prototype and the integrated
  screen. Only the owner commits, pushes and merges. After prototype approval,
  Docs records the decision, an independent reviewer checks consistency,
  and the owner integrates the docs before transferring the approved UI SHA
  to Mobile. See [the workflow](docs/DOCS_POLICY.md#design-in-code).

Use the project Skills in this order within the assigned scope. Check the
applicable instructions, canonical revision and local changes first.

1. `evour-ui-designer` — requirements, references, scenarios and experiment limits.
2. `evour-design-system` — semantic tokens, shared components and affected screens.
3. `evour-prototyping` — Expo, Gallery, Mock Data, interactions, production
   isolation and handoff preparation.
4. `evour-visual-qa` — ADB evidence, states and accessibility on the approved device.
5. `evour-design-fidelity` — compare equivalent states against the applicable
   reference and document discrepancies. After each author correction, repeat
   steps 4–5 with fresh captures, including affected shared states.

Skills support the workflow within existing authority. ShiftPay prioritizes
React Navigation, `StyleSheet.create`, AppIcon / Ionicons and the existing
React Native architecture. Propose stack changes separately for approval.

Web admin work for the MVP should be done inside the backend Spring Boot application using Vaadin.
Do not create a separate web-admin React, Vue, or Angular project for the MVP unless the user explicitly changes direction.
If admin UI work changes backend services, REST API behavior, security, or business rules, update the relevant docs and tests.
