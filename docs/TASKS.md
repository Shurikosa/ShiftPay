# ShiftPay Tasks

This file is the development backlog for the MVP.

Do not work on many tasks at the same time.

Each Codex session should take one small task from this file.

## Milestone 0: Project Setup

- [x] Create monorepo structure
- [x] Add root `README.md`
- [x] Add root `AGENTS.md`
- [x] Add `docs/SPEC.md`
- [x] Add `docs/API.md`
- [x] Add `docs/ARCHITECTURE.md`
- [x] Add `.gitignore`
- [x] Create initial Git commit

## Milestone 1: Backend Foundation

- [x] Create Spring Boot project in `backend/`
- [x] Use Java 21
- [x] Use Maven
- [x] Add Spring Web
- [x] Add Spring Data JPA
- [x] Add PostgreSQL driver
- [x] Add Flyway
- [x] Add Validation
- [x] Add Lombok
- [x] Add Spring Security
- [x] Add basic health endpoint
- [x] Add test that application context starts

## Milestone 2: Database Foundation

- [x] Add Docker Compose for PostgreSQL
- [x] Configure backend database connection
- [x] Create Flyway migration for users
- [x] Model roles in the users migration with enum/check constraint
- [x] Create Flyway migration for companies
- [x] Create Flyway migration for shift sessions
- [x] Create Flyway migration for attendance

## Milestone 3: Authentication

- [x] Implement user registration
- [x] Hash passwords
- [x] Implement login
- [x] Generate JWT access token
- [x] Add role-based authorization
- [x] Add current user endpoint
- [x] Add authentication tests

## Milestone 4: Shift Sessions

- [x] Implement shift creation
- [x] Generate join code
- [x] Implement shift status
- [x] Implement start shift
- [x] Implement close shift
- [x] Add validation rules
- [x] Add tests for shift lifecycle

Short-shift correction tasks:

- [x] Add `DISCARDED` ShiftStatus for active short shifts the foreman chooses not to save
- [x] Update close shift to return `SHORT_SHIFT_REQUIRES_DECISION` when backend actual duration is 0 or less than 15 minutes and `saveShortShift` is not true
- [x] Support close shift request body `{ "saveShortShift": true }` so the foreman can explicitly save a short shift
- [x] Add `POST /api/v1/shifts/{shiftId}/discard` for owner FOREMAN to discard ACTIVE shifts whose backend actual duration is 0 or less than 15 minutes
- [x] Persist discardedAt, discardedBy, discardReason, and audit actualEndTime for DISCARDED shifts
- [x] Ensure DISCARDED shifts do not calculate salary, initialize payroll, appear as payable attendance, or return shift summary
- [x] Add lifecycle tests for short close warning, explicit save, discard, non-owner/role rejection, non-short discard conflict, pause auto-end audit behavior, and payroll exclusion

## Milestone 5: Attendance

- [x] Worker joins shift by code
- [x] Foreman approves worker
- [x] Store hourly rate
- [x] Store attendance status
- [x] Add attendance tests

## Milestone 6: Salary Calculation

- [x] Implement worked minutes calculation
- [x] Implement break deduction
- [x] Implement salary calculation
- [x] Prevent negative salary
- [x] Prevent invalid break duration
- [x] Use BigDecimal for money
- [x] Add unit tests for salary calculation

## Milestone 6.1: Payroll Requests MVP

Backend tasks:

- [x] Add attendance payment status: UNPAID, PAYMENT_REQUESTED, PAID
- [x] Initialize APPROVED CLOSED attendance as UNPAID during close flow
- [x] Add payout_requests table/entity with worker, company, manager foreman, status, totals, requestedAt, approvedAt, paidAt
- [x] Add payout_request_items table/entity with attendance snapshots, exact amount, rounded minutes, whole-number payout amount, and paidAt
- [x] Add payroll rounding service: round raw payable minutes to nearest 5 minutes with half-up midpoint behavior and round item payout amount up to whole money units
- [x] Implement `GET /api/v1/me/payable-attendances`
- [x] Implement `POST /api/v1/me/payout-requests/preview`
- [x] Implement `POST /api/v1/me/payout-requests`
- [x] Implement `GET /api/v1/me/payout-requests`
- [x] Implement `GET /api/v1/me/managed-payout-requests`
- [x] Implement `POST /api/v1/me/managed-payout-requests/{requestId}/approve`
- [x] Enforce worker ownership, company scope, CLOSED shift, APPROVED attendance, UNPAID payment status, and same-manager-foreman request validation
- [x] Reject duplicate attendanceIds with 400 Bad Request for preview and create
- [x] Prevent PAID or PAYMENT_REQUESTED attendance from being added to a new pending request
- [x] Enforce foreman approval only for own company and own managed shifts
- [x] Add transactional locking for payout request creation and approval
- [x] Add backend tests for payroll authorization, conflicts, transactional status updates, privacy, and rounding edge cases
- [x] Update OpenAPI/Swagger docs for payroll endpoints after implementation

Mobile tasks:

- [x] Add payroll API client methods and TypeScript DTOs
- [x] Add Worker Payroll screen with selectable CLOSED unpaid attendance days
- [x] Add backend preview call for selected payout totals
- [x] Add payout request creation flow using explicit attendanceIds
- [x] Show worker payout request history with PENDING and APPROVED status badges
- [x] Add Foreman Payroll Requests screen for pending/approved requests
- [x] Add foreman approve action and refresh behavior
- [x] Display backend `paymentStatus`, raw payable time, and whole-number `payoutAmount` on payroll cards
- [x] Hide `payoutRoundedMinutes` and exact calculated amount on payout request cards unless a later detailed audit view is added
- [x] Ensure mobile formats time only and does not calculate or sum salary, rounded payroll minutes, payout amounts, or selected totals
- [x] Add short-shift close decision flow: handle `SHORT_SHIFT_REQUIRES_DECISION`, save with `{ "saveShortShift": true }`, or call discard

## Milestone 6.2: Configurable Pay Rules / Premium Pay

Phase dependencies:

- Phase 1 must finish and pass review before Phase 2A starts.
- Phase 2A must finish and pass review before Phase 2B starts.
- Phase 2B must finish and pass review before Phase 2C starts.
- Phase 2C backend work must finish and pass review before Phase 2D starts.
- Backend/mobile agents must not redefine business rules. If a phase exposes a spec gap, report "docs change required".

Phase 1 - Pay policy configuration foundation:

- [x] Add Company.timeZone with IANA timezone validation and configured backend timezone default for existing companies
- [x] Add default/current PayPolicy initialization for every company after creation and migration
- [x] Add PayPolicy/PayPolicyVersion and PayPolicyRule migrations/entities
- [x] Store PayPolicy as immutable company-owned versions; updating policy creates a new version and does not mutate old versions
- [x] Add active/default policy initialization with weekStartsOn MONDAY, stackingStrategy ADD, no default premium percentages, and migration/onboarding backfill for companies missing a current policy
- [x] Add PayPolicy rule persistence
- [x] Add PayPolicy validation for rule condition configs, premiumPercent 0.0000..1000.0000 with max scale 4, time ranges, overtime thresholds, weekdays, and manual holidays
- [x] Implement `GET /api/v1/me/pay-policy`
- [x] Implement `PUT /api/v1/me/pay-policy`
- [x] Implement `GET /api/v1/me/pay-policy/versions` for audit if included in the backend scope
- [x] Freeze current PayPolicyVersion id on ShiftSession at shift start and return PAY_POLICY_REQUIRED if the current policy invariant is broken
- [x] Do not integrate premium calculation into closeShift in Phase 1
- [x] Do not change calculatedSalary or payout behavior in Phase 1
- [x] Update OpenAPI/Swagger docs for pay policy endpoints after implementation

Phase 2A - Premium calculation foundation, no production salary change:

- [x] Add internal premium calculation service
- [x] Add explainable PayCalculation/PaySegment result objects with seconds/exact minutes audit fields, display-oriented payableMinutes, segment base/premium/total amounts, and applied rule snapshots, without production persistence
- [x] Implement TIME_OF_DAY rule evaluation
- [x] Implement DAY_OF_WEEK rule evaluation
- [x] Implement HOLIDAY rule evaluation
- [x] Implement ADD and HIGHEST_ONLY stacking strategies through PayPolicy.stackingStrategy
- [x] Build segmentation for payable interval start/end, dynamic pause removal by timestamp, earliest-first static break deduction, company timezone day boundaries, midnight, TIME_OF_DAY boundaries, DAY_OF_WEEK boundaries, HOLIDAY boundaries, and DST-safe real instants/durations
- [x] Add unit tests for acceptance scenarios A, B, C, F, G, and H from SPEC/API
- [x] Add unit tests for holiday and day-of-week rule evaluation
- [x] Add unit tests for static break placement: 20:00-04:00 with static break 60 removes 20:00-21:00, and dynamic pause 22:00-22:30 is removed before earliest-first static break deduction
- [x] Do not integrate the premium calculation service with closeShift in Phase 2A
- [x] Do not change calculatedSalary or payout behavior in Phase 2A

Phase 2B - Overtime calculation context:

- [x] Implement DAILY_OVERTIME rule evaluation
- [x] Implement WEEKLY_OVERTIME rule evaluation
- [x] Add previous finalized payable intervals context for the same worker/company and policy timezone period
- [x] Use frozen policy version plus previous finalized payable minutes for MVP overtime context when closing a shift
- [x] Implement deterministic chronological overtime allocation by company/policy timezone payable interval order
- [x] Tie-break chronological allocation by payable interval/piece start, attendancePayableStartTime fallback, required stable DB/test id, then current flag only as final deterministic fallback
- [x] Document and test MVP chronological-close limitation for overtime allocation; teams should close shifts chronologically until batch recalculation exists
- [x] Add tests for acceptance scenarios D and E from SPEC/API
- [x] Add tests for weekly overtime boundary behavior
- [x] Do not integrate overtime premium calculation into production closeShift in Phase 2B unless the phase is explicitly promoted to Phase 2C
- [x] Do not change calculatedSalary or payout behavior in Phase 2B unless the phase is explicitly promoted to Phase 2C

Phase 2C - Production salary integration and persisted breakdown:

- [x] Add PayCalculation and PaySegment persistence/snapshot model
- [x] Add and expose PayCalculation/PaySegment snapshotStatus (`COMPLETE` or `UNAVAILABLE`); invalid/unreadable appliedRulesSnapshot JSON must produce `UNAVAILABLE` with `appliedRules: null`, never an empty list, and must be logged/observed as persistence corruption
- [x] Integrate premium calculation into closeShift using the frozen PayPolicyVersion
- [x] Make worker calculatedSalary the premium-included worker total for approved attendance
- [x] Persist PayCalculation/PaySegment base, premium, and total audit amounts at decimal scale 8; compute each segment once from seconds/exact duration without independent currency rounding, persist headers as segment sums, and enforce all four audit identities
- [x] Round ShiftAttendance.calculatedSalary once from PayCalculation.totalAmount to scale 2 with HALF_UP; keep detailed audit components separate from currency-settlement salary and payout totals
- [x] Persist calculation breakdown/snapshot data needed to explain historical calculations after policy changes
- [x] Keep foreman premium pay deferred; foreman salary remains separate and base-rate only
- [x] Ensure CANCELLED/DISCARDED shifts remain non-payable and excluded from premium/payroll calculations
- [x] Ensure short saved CLOSED shifts can persist zero payable, premium, and total amounts
- [x] Expose worker pay breakdown in shift summary for owner FOREMAN
- [x] Expose own read-only pay breakdown in worker history/details after close
- [x] Expose premium totals/breakdown in payout/payable detailed DTOs according to API docs while keeping mobile cards simple
- [x] Ensure payout requests use stored premium-included salary/backend payroll service amounts, expose aggregate totalBaseAmount/totalPremiumAmount/totalCalculatedSalary or exact total naming, and keep rounded minutes informational for premium-aware salary
- [x] Apply the legacy CLOSED APPROVED attendance fallback consistently in worker history/details, foreman summary/details, and payout preview/create/list/approve: persisted calculatedSalary is final, totalBaseAmount equals it, totalPremiumAmount is 0, optional payCalculation is null/absent, and no snapshot is backfilled or salary recalculated
- [x] Add regression tests for earliest-first static break placement, dynamic pauses, late join payableStartTime, discard, cancellation, and privacy
- [x] Add tests for historical policy snapshot/version immutability
- [x] Add acceptance tests that legacy summary and payout fallback totals/basis remain consistent
- [x] Add acceptance tests that corrupt applied-rule JSON is explicit `UNAVAILABLE` with `appliedRules: null`, never empty rules
- [x] Add acceptance tests for a one-second or other sub-minute premium segment, no independent segment currency rounding, exact persisted header-to-segment audit identities, once-only final calculatedSalary rounding from header total, and payout using that stored final salary
- [x] Add production close-flow tests for premium calculation, frozen policy immutability, daily/weekly overtime, pause/static-break placement, DST, payout integration, and privacy
- [x] Add acceptance scenario tests A-I from SPEC/API against production close salary behavior
- [x] Update OpenAPI/Swagger docs for pay breakdown DTOs after implementation

Phase 2C backend follow-up:

- [x] Enforce role-aware payCalculation omission for `GET /api/v1/shifts/{shiftId}/attendance` and `GET /api/v1/me/shifts`, and add privacy (including ADMIN omission), finalized-state, legacy-absence, and UNAVAILABLE snapshot tests

Phase 2D - Mobile pay rules and breakdown UI:

- [x] Add pay policy API client methods and TypeScript DTOs
- [x] Add Foreman Pay Rules settings screen
- [x] Add policy API integration for load/save/version display
- [x] Add stacking strategy segmented control for ADD/HIGHEST_ONLY
- [x] Add enable/disable toggles and percentage inputs for premium rules
- [x] Add TIME_OF_DAY start/end inputs
- [x] Add DAILY_OVERTIME and WEEKLY_OVERTIME threshold inputs
- [x] Add DAY_OF_WEEK multi-select
- [x] Add manual HOLIDAY local date list with optional labels
- [x] Add pay policy loading, validation, error, and save states
- [x] Display read-only worker pay breakdown after close for own attendance
- [x] Display foreman-managed worker premium breakdown in summary/detail views
- [x] Keep payroll cards limited to raw payable time, final payout amount, status, and selected days/items
- [x] Ensure mobile does not calculate premium pay, overtime, effective rates, rule matches, payroll totals, or pay breakdown totals
- [x] Prevent stale overlapping `ForemanShiftDetailsScreen` loads from rendering an older attendance/payCalculation response
- [x] Align mobile payroll DTOs with required totalBaseAmount and totalPremiumAmount fields without expanding payroll-card presentation

Phase 2E - Company settings, rate defaults, currency labels, and Pay Rules clarity:

Dependencies:

Required Phase 2E workflow gates, in order:

1. Canonical docs update.
2. Independent canonical docs review with no findings.
3. The user commits and pushes the canonical docs.
4. Backend implementation.
5. Independent backend review with no findings.
6. The user commits and pushes the backend.
7. Mobile implementation.
8. Independent mobile review with no findings.
9. The user commits and pushes the mobile.
10. Android smoke test on Expo Go.

The user-owned commit/push checkpoints above are workflow gates, not agent checkboxes. Backend implementation cannot start until the reviewed canonical docs have been committed and pushed by the user. Mobile implementation cannot start until reviewed backend work has been committed and pushed by the user. The Expo Go smoke test cannot start until reviewed mobile work has been committed and pushed by the user.

Documentation:

- [x] Independently review the canonical Company Settings/default-rate/currency-history/Pay Rules documentation with no findings before the user commits and pushes the canonical docs

Backend:

- [x] Add nullable Company.defaultWorkerHourlyRate/defaultForemanHourlyRate and nullable legacy Company.currencyLabel persistence; validate new/settings labels with the exact shared boundary-White_Space trim set, blank rule, and post-trim 64-code-point limit
- [x] Add nullable ShiftSession.currencyLabel snapshots for new shifts without backfilling legacy shifts; preserve nullable legacy labels in reads and require a company label before new shift creation
- [x] Add FOREMAN-only `GET /api/v1/me/company` and `PUT /api/v1/me/company` with `CompanySettingsResponse` and `UpdateCompanySettingsRequest`; allow name, currency label, and both optional defaults to change while join code/timezone remain read-only
- [x] Extend company creation/current-user/company-join DTOs with the current nullable currencyLabel while keeping default rates private to Company Settings; reject WORKER/ADMIN Company Settings access
- [x] Make create-shift worker/foreman rates optional request overrides resolved independently from company defaults: omitted and explicit-null properties fall back, numeric zero remains an override, a missing resolved rate returns its field-validation error, and resolved rate/currency snapshots are preserved
- [x] Expose nullable snapshotted currencyLabel on monetary shift, attendance, summary, history, and payable-attendance DTOs without read-time backfill of legacy rows
- [x] Add one persisted PayoutRequest currencyLabel snapshot; reject null-label legacy attendance and mixed-label preview/create selections, retaining `MIXED_CURRENCY_LABELS` for different non-null labels without duplicating the label on PayoutRequestItem
- [x] Add migration, authorization, validation (including the exact boundary trim set, blank rule, and post-trim code-point limit), omitted/null/zero fallback-override, immutability, legacy-unknown, mixed-currency, DTO, and OpenAPI tests for Company Settings/defaults/currency behavior

Independent backend review:

- [x] Independently review the Phase 2E backend migration, authorization, API/OpenAPI contract, historical-snapshot behavior, and automated tests with no findings before the user commits and pushes backend work

Mobile:

- [x] Add typed company-settings API support and a FOREMAN-only Company Settings screen; keep it absent from WORKER/ADMIN navigation and place Pay Rules inside it
- [x] Let FOREMAN edit company name, free-form currency label, and optional worker/foreman default hourly rates while showing join code/timezone read-only
- [x] Update company onboarding to collect currencyLabel and optional default rates with clear free-form currency copy
- [x] Prefill Create Shift rates from Company Settings, preserve per-shift overrides, and allow omission only when the matching company default exists
- [x] Render backend currencyLabel beside monetary values while preserving historical shift/request labels and keeping compact payroll cards otherwise unchanged
- [x] Replace Pay Rules enum/ambiguous copy with explanations for week start, stacking, time of day, daily/weekly overtime, weekday, and manual holiday behavior; show overtime thresholds as hours
- [x] Add the non-authoritative single-rule percentage preview from Company.defaultWorkerHourlyRate and currencyLabel, never defaultForemanHourlyRate, without calculating rule applicability, stacking, overtime, salary, payroll, payout, or totals
- [x] Add mobile tests for role-only navigation, settings validation/save, default/override shift behavior, free-form labels, historical labels, Pay Rules copy/preview, and mixed-label payout handling

Independent mobile review:

- [x] Independently review Phase 2E mobile role visibility, Company Settings nesting, typed API use, historical-label display, compact payroll-card constraints, Pay Rules copy, preview boundaries, and automated tests with no findings before the user commits and pushes mobile work

Android Expo Go smoke test:

- [x] Run and record an Android Expo Go smoke test after the reviewed mobile work has been committed and pushed by the user: FOREMAN Company Settings/Pay Rules, default-prefilled shift creation, free-form currency label display, historical-label handling, and compact payroll cards
  Evidence: 2026-09-23 — Motorola g86; Android 16; Expo Go 57.0.0; backend d086d01; mobile 82c55c0; all listed Phase 2E smoke scenarios passed.

Future hardening:

- [ ] Add batch recalculation/reopening of affected closed pay calculations when out-of-order shift closure would change overtime allocation

## Milestone 6.5: Backend API Contract Stabilization

- [x] Implement worker shift history endpoint
- [x] Implement foreman/admin shift summary endpoint
- [x] Document implemented backend API contract
- [x] Add backend local run instructions
- [x] Add Swagger/OpenAPI documentation for backend MVP
- [x] Decide whether managed foreman-created shifts should appear in a separate foreman history endpoint
- [x] Decide whether ADMIN user management is needed before or after mobile MVP

Decisions:

- Managed foreman-created shifts use a separate history contract.
  `GET /api/v1/me/shifts` remains the legacy worker-attendance array only.
- The implemented legacy managed array is `GET /api/v1/me/managed-shifts`; it
  now remains unchanged solely for installed-mobile compatibility. New
  dashboards and Shifts use the additive `/page` endpoints documented below.
- ADMIN user management is deferred until after the mobile MVP and should be implemented as part of the Vaadin admin dashboard work.

Follow-up backend tasks:

- [x] Implement the legacy `GET /api/v1/me/managed-shifts` array used by the
  currently deployed Foreman mobile dashboard
- [x] Implement company creation
- [x] Implement company join by code
- [x] Enforce company membership before worker joins shift
- [x] Attach shifts to foreman company
- [x] Remove Default Company fallback for real MVP shifts
- [x] Remove planned time inputs from create shift API/mobile contract
- [x] Generate shift title automatically from date/time and company name
- [x] Add `foremanHourlyRate` to shift creation and ShiftSession
- [x] Calculate private foreman salary on close and summary
- [x] Keep foreman salary separate from worker attendance; do not create ShiftAttendance for foreman salary
- [x] Implement shift cancel endpoint and lifecycle rules
- [x] Make `defaultBreakMinutes` optional and default it to 0
- [x] Implement pause system for active shifts
- [x] Allow late worker join/approval for ACTIVE shifts with payable-start salary calculation
- [x] Set default JWT expiration to 8 hours

Follow-up mobile tasks:

- [x] Add foreman company onboarding
- [x] Add worker company join
- [x] Show company name in dashboards/menu
- [x] Update `CreateShiftScreen` after backend create-shift contract changes
- [x] Update shift details to show generated title, backend actual times, and owner-foreman rate visibility
- [x] Update summary screen to show worker summary plus private owner-foreman salary fields
- [x] Implement shift cancel UI after backend endpoint is ready
- [x] Make `defaultBreakMinutes` optional and default it to 0 in mobile forms
- [x] Implement pause UI and API client calls using backend pause endpoints
- [x] Update join/approval UI copy for ACTIVE late joins and backend `payableStartTime`

## Milestone 7: Mobile Foundation

- [x] Add mobile MVP UX plan
- [x] Create React Native / Expo project in `mobile/`
- [x] Add TypeScript
- [x] Add navigation
- [x] Add API client structure
- [x] Add environment configuration
- [x] Create login screen
- [x] Create register screen

## Milestone 8: Mobile MVP Screens

- [x] Worker dashboard
- [x] Foreman dashboard
- [x] Join shift screen
- [x] Create shift screen
- [x] Shift details screen
- [x] Shift summary screen
- [x] My shift history screen

## Milestone 8.1: Mobile UI Design System and Screen Migration

This milestone records the earlier redesign and its remaining acceptance
checks. Apply the historical requirements at `af205fb` to those checks.
The restriction on API changes applies to Milestone 8.1. Verify changed
Evour surfaces and the approved weekly summary API under
[Design in Code stages 7–9](#7-backend-component-handoff-and-mobile-integration).
The original migration used `docs/DesignExample.png` as its reference.
Use `UI_DESIGN_SYSTEM.md` §8 at `af205fb` for the original composition.
The second FOREMAN tile is `My shift history`, Company Settings remains under
Settings, and timezone appears in Settings. Preserve the documented reason
for any unchanged composition or hierarchy.

The frozen mobile commit `ec75bbd` is not visually approved and must not be
used as acceptance evidence. Its correct behavior/accessibility work may be
retained and evolved after the canonical docs gate passes.

Original phase order for Milestone 8.1:

1. Complete this canonical UI documentation update, including the new
   navigation/dashboard/profile contract.
2. Complete an independent read-only canonical Docs Review, correct all
   findings, and repeat until the reviewer reports `NO FINDINGS`.
3. The user commits and pushes the reviewed canonical docs. This is a
   user-owned workflow gate, not an agent checkbox.
4. Implement and independently review the own-name API, verified email-change
   flow, password change, credential-version revocation, and additive cursor-
   paged history APIs. Keep both existing history array endpoints compatible
   for the installed mobile during this backend-first stage.
5. Complete the shared visual-foundation correction stage.
6. Complete Own Settings, FOREMAN Shifts, WORKER Shifts, empty More, and the
   bottom shell as five separate sequential stages, each with its own code,
   device, and user acceptance gates. Both Shifts stages must pass before the
   shell stage; already completed and accepted earlier migrations stay closed.
7. Migrate and approve each remaining affected screen through its
   code/device/user gates.
8. Complete navigation/header consistency and final regression/smoke review.

The user-owned documentation commit/push checkpoint is a workflow gate, not an
agent task. Mobile implementation must not start before that gate passes.

Common contract for Milestone 8.1:

- Sources: `docs/UI_DESIGN_SYSTEM.md`, `docs/MOBILE_UX.md`, `docs/SPEC.md`,
  relevant `docs/API.md` sections and the applicable screen reference at
  `af205fb`, plus implementation and tests for the original scope.
- Scope: mobile work implements the documented role shell, profile client/UI,
  and presentation interactions in `mobile/` after the separate backend API
  gate. It does not independently change backend contracts, permissions, pay
  calculations, or canonical docs. If another contract change is genuinely
  required, report `docs change required` or `backend change required`.
- Boundaries: keep React Navigation native stacks, WORKER/FOREMAN gates,
  existing routes/back/transitions, and Company Settings -> Pay Rules nesting.
  Keep the documented four bottom tabs and both-role visible Settings button;
  do not infer an independent hamburger, legal route, fabricated data, client
  pay calculation, substituted currency label, or missing-as-zero behavior.
- Visual contract: use the light cool canvas, slate type, teal/emerald accents,
  clear title hierarchy, layered cards, semantic chips, compact icon metadata,
  primary/secondary/tertiary actions, section headers, grouped forms/settings,
  subtle depth, intentional whitespace, responsive wrapping, and font scaling.
  Use one icon system and no Unicode emoji production icons.
- Behavior contract: preserve typed API/context ownership, role/privacy
  boundaries, accessibility behavior, validation, lifecycle actions, and all
  existing async/stale-response/concurrency coordinators.

Per-screen acceptance gate, in order:

1. Implement without commit or push.
2. Run `npm run typecheck`, `npm run lint`, focused Jest tests, relevant
   regressions, and `git diff --check`.
3. Obtain an independent read-only review, correct all findings, and repeat
   until the reviewer reports `NO FINDINGS`.
4. Review the real screen on Android. Check every relevant initial/content,
   loading, empty, error/retry, mutation-disabled, long-text, keyboard,
   font-scale-1.5, narrow-viewport, and real-returned-status/data state; record
   device/OS, viewport/orientation, font scale, and comparison screenshots.
5. Obtain explicit user visual approval.
6. The owner commits and pushes the approved screen before the next screen.

Android is the current visual-validation platform. Record iOS as unavailable
for each affected gate until the platform is available; Android approval does
not imply iOS approval.

Documentation gates:

- [x] Canonicalize the global reference-driven visual/composition contract,
  full current screen scope, Login hero contract, shared-foundation correction,
  navigation/product boundaries, migration order, and acceptance workflow in
  `UI_DESIGN_SYSTEM.md`, `MOBILE_UX.md`, and `TASKS.md` without changing API or
  business rules
- [x] Independently review the canonical mobile UI documentation with `NO
  FINDINGS` before the user commits and pushes it; confirm `API.md`, `SPEC.md`,
  `ARCHITECTURE.md`, and `DOCS_POLICY.md` remain unchanged

New navigation, dashboard, and own-profile change (current gate):

This is a targeted revision of the earlier redesign. Prior approvals for
unaffected screens remain valid; the changed dashboard/navigation/profile/card
surfaces require fresh review. A prior Android visual pass for Join Shift does
not by itself close the user's outstanding visual acceptance decision.

Progress audit (2026-11-04): the documentation checkpoint and the backend and
mobile implementations below are complete in their respective worktrees.
Checked implementation and code-gate items record code completion only. The
Android device and explicit user visual gates remain open where listed; partial
smoke evidence does not close a gate. The separate forgot-password feature is
now specified in canonical docs but has not been implemented or accepted.

Forgot password release gate (separate from authenticated own-password change):

- [x] Obtain independent read-only review of the canonical Forgot password
  contract in `API.md`, `SPEC.md`, `ARCHITECTURE.md`, `MOBILE_UX.md`, and
  `UI_DESIGN_SYSTEM.md`; resolve findings before the docs/spec checkpoint.
- [ ] Backend: implement public reset request and confirm endpoints, dummy
  state for unknown/ineligible addresses, keyed code digest, generic delivery
  behavior, cooldown/rolling limits with `Retry-After`, expiry/attempt/replay
  rules, BCrypt storage, and atomic `credentialVersion` revocation. Preserve
  authenticated `PUT /api/v1/users/me/password` and its current-password rule.
- [ ] Backend security tests and independent security/API review: cover email
  and role enumeration including delivery failure and timing, all limits and
  exact status/error/`Retry-After` behavior, five attempts, expiry, resend,
  replay, concurrent email/password/reset mutation, and old-JWT rejection.
- [ ] Mobile: add Login Forgot password and the public email/code/new-password
  flow for both roles, with conditional messaging, resend, validation, busy
  states, accessible Back, keyboard handling, narrow viewport, font scale 1.5,
  secret clearing, and explicit return to Login without automatic sign-in.
- [ ] Mobile tests and independent code review: cover both roles, field and
  server errors, cooldown/429, terminal fifth attempt, 410 expiry/replay,
  network ambiguity, no secret persistence, and no session after reset.
- [ ] Configure and prove real email delivery in the release environment;
  current SMTP delivery is disabled by default. Verify a real code reaches an
  eligible inbox and delivery failures are monitored privately. A screen and
  generic 202 response alone do not close this release gate.
- [ ] Run a focused Android/Fabric device pass for the Forgot password flow,
  including keyboard, Back, resend, narrow viewport, safe areas, and font
  scale 1.5; record device/OS/Expo evidence and iOS availability.
- [ ] Obtain explicit user visual and interaction approval for Login's Forgot
  password action and both recovery steps before release acceptance.

Registration email verification and unique-address release gate:

- [ ] Backend: add persisted verification state with existing users migrated as
  verified; detect historical normalized-email collisions and stop migration
  with operator diagnostics for manual resolution, without merging accounts or
  arbitrarily changing addresses; enforce normalized-email uniqueness for
  verified and unverified accounts under concurrent registration; return
  address-free 409 `EMAIL_ALREADY_IN_USE` and the choose-another message.
- [ ] Backend: add six-digit confirmation and public generic resend endpoints,
  keyed code digest, expiry, per-code five-attempt cycles renewed by successful
  resend, address cooldown/rolling limits hidden behind the same 202, and a
  public 429 with `Retry-After` only for trusted-client-IP throttling. Failed
  or blocked resend preserves the current cycle. Use provider-neutral delivery
  and deny unverified login after a correct password. Keep password reset and
  authenticated email change aligned with their separate contracts.
- [ ] Backend tests and security review: cover duplicate races, migration,
  wrong/expired/reused codes, repeated exhausted-cycle 409 without
  `Retry-After` or extra attempt use, non-exhausted expiry 410, fifth-attempt
  recovery by successful resend, failed and address-limited resend preserving
  state, address enumeration and public status/`Retry-After` behavior, rate
  limits, and no JWT before verification.
- [ ] Mobile: add verification step after Register and from
  `EMAIL_NOT_VERIFIED` Login, clear password input, show duplicate-email
  guidance, conditional 202 resend copy, local countdown without a delivery
  claim, expiry/attempt exhaustion and resend recovery states, and return to
  Login after success.
- [ ] Mobile focused tests and Android/Fabric manual pass for both roles,
  keyboard, Back, narrow viewport, font scale 1.5, and user visual acceptance.
- [ ] Prove real verification email delivery in release configuration; a
  generic response alone does not close this gate.

Monthly overtime release gate:

- [ ] Backend: accept `MONTHLY_OVERTIME` with positive integer
  `thresholdMinutes`; segment by company-local calendar-month boundary and
  threshold crossing; allocate approved payable time for the same worker and
  company in chronological order using the frozen policy on close.
- [ ] Backend tests: threshold crossing (including 180-hour example), month
  reset, cross-month and DST work, prior finalized context, stacking,
  immutable historical snapshots, payout totals, and role privacy.
- [ ] Mobile FOREMAN Pay Rules: add Monthly overtime rule and hours threshold
  alongside Daily/Weekly, while keeping money calculation backend-owned.
- [ ] Mobile tests, focused Android/Fabric manual pass, and user visual
  acceptance for the new Pay Rules control and displayed breakdown.

- [x] Update the canonical API, product, architecture, mobile UX, visual, and
  task docs for four role tabs, both-role Settings before/after onboarding,
  name/email/password updates, latest-five dashboards, cursor-paged histories,
  expandable shift cards, and visible Full view; preserve all existing
  role/privacy/pay/status contracts.
- [x] Independently review these canonical docs read-only, correct findings,
  and repeat until `NO FINDINGS`.
- [x] User commits and pushes the reviewed canonical docs. Agents do not
  perform this checkpoint or begin dependent backend/mobile implementation
  before it.
- [x] Backend: implement `PUT /api/v1/users/me` for authenticated WORKER and
  FOREMAN with complete firstName/lastName validation, rejection of unknown
  fields, and `UserResponse`; verify only names change, ADMIN is forbidden, and
  GET/session behavior remains intact.
- [x] Backend: add pending email-change persistence and a provider-neutral
  delivery boundary; implement read/start/confirm/resend/cancel with current-password
  verification, normalized uniqueness checks, 30-minute pending and 10-minute
  code lifetimes, 60-second cooldown, three resends, five confirmation attempts,
  the documented per-user/per-target throttles, delivery-failure semantics,
  idempotent cancellation, secret redaction, and security/API tests. Assert
  that the fifth failed confirmation returns terminal 409
  `EMAIL_VERIFICATION_ATTEMPTS_EXHAUSTED` with no `Retry-After`, while only
  temporary 429 throttles include `Retry-After`; exhausted per-pending resends
  return 409 `EMAIL_VERIFICATION_RESENDS_EXHAUSTED` without it.
- [x] Backend: add `User.credentialVersion` initialized to 0, include it in new
  JWTs, interpret a missing rollout-era claim as 0, and compare it with the
  persisted user on every protected request. Implement transactional version
  increments and replacement `LoginResponse` for confirmed email/password
  change; test that every old token receives `SESSION_REVOKED`, the returned
  current-phone token works, role checks remain intact, and committed changes
  recover through login when the response or mobile storage fails. Add a
  concurrency test that launches two credential mutations with the same old
  version and proves exactly one commits/receives a usable replacement token;
  the loser must make no credential/pending-state change and return 409
  `CREDENTIAL_VERSION_CONFLICT` without `Retry-After`. Keep the concrete DB
  serialization/locking mechanism an implementation choice.
- [x] Backend: implement current-password-confirmed
  `PUT /api/v1/users/me/password` with the documented validation, shared
  credential-failure throttle, BCrypt handling, version increment, secret
  redaction, and no implied password-recovery flow.
- [ ] Confirm the independent security/API review record for the own-profile,
  email-change, and password-change backend flows. Their implementation and
  tests are present, but this audit did not find the separate review handoff.
- [x] Backend: add `GET /api/v1/me/shifts/page` and
  `GET /api/v1/me/managed-shifts/page` with opaque cursor envelopes,
  deterministic tie-break ordering, `limit` 1..20, endpoint-specific invalid-
  cursor errors, and the exact legacy item DTOs. Test traversal to the oldest
  row with concurrent newer inserts and independently review it.
- [x] Backend compatibility gate: do not modify the response shape, default
  contents, ordering, authorization, or field visibility of existing
  `GET /api/v1/me/shifts` and `GET /api/v1/me/managed-shifts`. Run the current
  mobile typed-client/integration expectations against the backend-stage API
  before merge so the installed mobile works until the mobile migration.
- [x] Mobile dashboards: three near-square action tiles in a row, latest five
  backend-ordered shifts from the role `/page` endpoint with `limit=5`, View all
  to the matching `/page` Shifts flow with `limit=20` and Load more,
  inline returned-field expansion, visible Full view action, and semantic icon
  colors. Code tests cover accessibility, role/privacy boundaries, and no local
  pay math; narrow viewport and font scale 1.5 remain in the device gates.
- [x] Obtain independent mobile code review for the affected screens and final
  code-level integration; the recorded reviews reported `NO FINDINGS`.
- [ ] Complete Android/Fabric visual review and obtain explicit user visual
  acceptance for each affected screen/flow. Record iOS as unavailable until it
  can be reviewed.
- [x] Mobile session-storage security gate: remove token writes/reads through
  the unprotected AsyncStorage fallback; store login/replacement tokens only in
  OS-backed protected storage. Delete a legacy fallback-only token and require
  login instead of using or copying it; delete a duplicate legacy copy when a
  protected session exists; clear both locations on logout during transition;
  and test protected-storage unavailable/read/write failures with no fallback
  or false success. Passwords, verification codes, and their hashes/digests
  never enter persistence; access tokens remain allowed only in documented
  auth responses and protected session storage.

Shared visual-foundation correction, before screens:

- [x] Re-audit `theme.ts`, status/format helpers, and shared components against
  the new global visual contract; preserve existing accessibility/behavior;
  strengthen composition primitives and the unified icon approach; evolve
  `Screen`, buttons, fields, badges, feedback/empty state, segments, and cards;
  add action tiles, identity/company summaries, section headers, metrics, and
  redesigned card shells only where genuinely reusable; do not automatically
  discard already-correct technical work
- [x] Create and bundle `mobile/assets/images/login-hero.png` locally under the
  canonical hero contract; keep it decorative/accessibility-hidden and verify
  a responsive portrait crop.
- [ ] Record explicit user approval of the exact Login hero visual. The asset
  is integrated, but the available handoff does not establish this approval.

Milestone 8.1 screen migration order and remaining checks:
Отже, враження зі стосунку таке, що все працює добре, усі функції працюють, але перед релізом треба ще дещо поправити. Перше, коли користувач бачить сторінку логіна, в нас немає функції Forgot Password. Тобто, якщо клієнт забув пароль, він ніяк не може його відновити. Треба додати цю функцію.
- [x] Login (`LoginScreen.tsx`, route `Login`) — build the compact brand,
  `Welcome back`, product sentence, bundled hero, overlapping elevated form,
  icon fields, password visibility, primary Log in, `or`, and secondary Create
  account; preserve auth/session/errors/input and add no Terms/Privacy route
- [x] Register (`RegisterScreen.tsx`, route `Register`) — use the shared branded
  auth shell, intro, elevated grouped account/role form, and action hierarchy;
  preserve WORKER/FOREMAN-only registration, validation, and navigation
- [x] Restore Session (`RestoreSessionScreen.tsx`) — use the branded system
  shell and intentional loading feedback; preserve token validation/clearing and
  role routing without adding a route or fake progress
- [x] Unsupported Role (`UnsupportedRoleScreen.tsx`) — use the branded system
  shell and existing recovery/logout behavior; do not create an ADMIN flow
- [x] Join Company (`JoinCompanyScreen.tsx`, WORKER company gate) — use branded
  onboarding, elevated join-code form, explanations, and clear feedback/action;
  preserve company join validation, role gate, and visible Settings open/return
  with retained join-code input
- [x] Create Company (`CreateCompanyScreen.tsx`, FOREMAN company gate) — use
  branded onboarding and grouped company/currency/default-rate surfaces;
  preserve exact validation, optional defaults, create/refresh behavior, role
  gate, and visible Settings open/return with retained form state

Milestone 8.1 navigation/profile stages and sequential acceptance gates:

- [x] Stage A implementation — Own Settings for both roles: expose a visible button labelled
  `Settings` from `JoinCompany`, `CreateCompany`, and the joined role flows;
  edit only name/email/password, show applicable timezone, return to the exact
  opener, and expose Company Settings/Pay Rules only to a FOREMAN with a
  company. Implement pending-state restore plus verified email
  start/confirm/resend/cancel, password change, replacement-session storage,
  secret clearing, and revoked/conflicting-session recovery only after the
  documented backend contracts are available. This stage includes the session-
  storage security gate above; it must not retain the existing AsyncStorage
  token fallback.
  - [x] Code gate: typed clients/context/token storage as applicable,
    onboarding-return and authorization tests, pending restore/ambiguous
    network recovery, terminal fifth-attempt 409 without `Retry-After`, email
    expiry/resend/delivery/temporary-rate-limit states, protected replacement-
    storage failure with no fallback, legacy-token deletion/forced login, and
    `CREDENTIAL_VERSION_CONFLICT`/`SESSION_REVOKED` reconciliation; then
    typecheck, lint, focused Jest, relevant regressions, `git diff --check`, and
    independent read-only review.
  - [ ] Device gate: Android/Fabric review for both roles before/after company,
    return with retained onboarding input, validation/error/saving states,
    keyboard, narrow viewport, font scale 1.5, and iOS availability recorded.
  - [ ] User gate: explicit visual and interaction approval for both role flows.
- [x] Stage B implementation — FOREMAN Shifts: use
  `GET /api/v1/me/managed-shifts/page?limit=20` for the distinct managed-history
  screen with Load more/retry, returned-field expansion, visible Full view, and
  no personal-history endpoint, legacy array endpoint, or search/date filter.
  - [x] Code gate: pagination/order/duplicate protection, role/privacy and
    detail-navigation tests, typecheck, lint, focused Jest, regressions,
    `git diff --check`, and independent read-only review.
  - [ ] Device gate: Android/Fabric review of first/next/last page, continuation
    error, empty/refresh/all statuses, expansion/Full view, narrow/font-scale
    states, and iOS availability recorded.
  - [ ] User gate: explicit visual and interaction approval.
- [x] Stage C implementation — WORKER Shifts (`MyShiftHistoryScreen`): use
  `GET /api/v1/me/shifts/page?limit=20` for personal attendance, with Load
  more/retry, returned-field expansion, visible Full view, and no managed-shift
  endpoint, legacy array endpoint, or search/date filter.
  - [x] Code gate: pagination/order/duplicate protection, personal-history
    privacy and detail-navigation tests, typecheck, lint, focused Jest,
    regressions, `git diff --check`, and independent read-only review.
  - [ ] Device gate: Android/Fabric review of first/next/last page, continuation
    error, empty/refresh/status and nullable-data states, expansion/Full view,
    narrow/font-scale states, and iOS availability recorded.
  - [ ] User gate: explicit visual and interaction approval.
- [x] Stage D implementation — Empty More: build the selectable destination with intentionally
  empty content and no explanatory copy, action, or promised feature.
  - [x] Code gate: role routing/selected-state/back tests, typecheck, lint,
    focused Jest, regressions, `git diff --check`, and independent review.
  - [ ] Device gate: Android/Fabric safe-area, selection/restoration, both
    roles, narrow/font-scale states, and iOS availability recorded.
  - [ ] User gate: explicit approval of the intentionally empty presentation.
- [x] Stage E implementation — Bottom shell: integrate Dashboard, the
  WORKER Shifts and FOREMAN Shifts, Payroll, and More for
  WORKER/FOREMAN without weakening onboarding gates, native-stack details,
  Android back, or the separate Settings button.
  - [x] Code gate: typed navigation and both-role route/back/restore tests,
    typecheck, lint, focused Jest, regressions, `git diff --check`, and
    independent read-only review.
  - [ ] Device gate: Android/Fabric both-role tab switching, selected state,
    nested details/back, safe areas, narrow/font-scale states, and iOS
    availability recorded.
  - [ ] User gate: explicit bottom-shell visual and interaction approval.

Stages A through E add acceptance boundaries for new work only; they do not
reopen or cancel any previously completed and accepted screen migration.

- [x] Worker Dashboard (`WorkerDashboardScreen.tsx`, route `WorkerDashboard`) —
  add identity/role and returned-company summary, Settings, three near-square
  Join shift/My shift history/Payroll tiles, latest five backend-ordered cards,
  View all, and inline card expansion; preserve refresh, logout, detail access,
  and separate real states
- [x] Join Shift (`JoinShiftScreen.tsx`, route `JoinShift`) — add strong header,
  elevated code card, contextual help, feedback surface, and keyboard-safe
  action; preserve all join validation/lifecycle outcomes
- [x] Worker Payroll (`WorkerPayrollScreen.tsx`, route `WorkerPayroll`) — add
  surfaced selection, compact payable cards, backend-preview metrics, primary
  request action, segmented history, and redesigned request cards; preserve
  exact IDs, latest preview, null/mixed-label blocks, conflicts, and no local
  totals
- [x] Worker Shift Details (`WorkerShiftDetailsScreen.tsx`, route
  `WorkerShiftDetails`) — add status summary, grouped timing/work/pay cards,
  metrics/breakdown, and contextual pause action; preserve permissions,
  lifecycle, returned calculation states, and no client calculation
- [x] Foreman Dashboard (`ForemanDashboardScreen.tsx`, route
  `ForemanDashboard`) — add identity/role and returned-company/join-code
  summary, separate visible Settings button, three near-square Create shift/My
  shift history/Payroll tiles, latest five backend-ordered managed cards, View
  all, and inline expansion; fabricate no counts or money
- [x] Create Shift (`CreateShiftScreen.tsx`, route `CreateShift`) — add strong
  header and grouped shift/rate cards with company/currency context and
  keyboard-safe action; preserve settings sequencing, edit guards, fallback/
  override rules, zero, validation, and routing
- [x] Foreman Shift Details (`ForemanShiftDetailsScreen.tsx`, route
  `ForemanShiftDetails`) — add lifecycle/status summary, grouped shift/pause/
  attendance/rate cards, metrics, and clear contextual/destructive hierarchy;
  preserve approvals, pause/lifecycle actions, short-shift decision, privacy,
  and stale-response protection
- [x] Shift Summary (`ShiftSummaryScreen.tsx`, route `ShiftSummary`) — add result
  header, closed/status summary, returned-total metrics, grouped worker cards,
  and layered breakdown; preserve read-only backend values, privacy, legacy and
  unavailable snapshot behavior
- [x] Foreman Payroll Requests (`ForemanPayrollRequestsScreen.tsx`, route
  `ForemanPayrollRequests`) — add a surfaced PENDING/APPROVED segment and compact
  icon-supported request cards with semantic chips; preserve filtering,
  approve-only-pending, mutation lock, stale conflict, persisted labels, and
  distinct approval/payment facts
- [x] Company Settings (`ForemanCompanySettingsScreen.tsx`, route
  `ForemanCompanySettings`) — add grouped identity/localization/default/read-only
  cards, explained Pay Rules row, and visible dirty/save feedback; preserve
  FOREMAN-only access, exact Unicode rules, independent nullable defaults,
  sequencing/unmount guards, notices, and nested navigation
- [x] Pay Rules shell/state (`ForemanPayRulesScreen.tsx`, route
  `ForemanPayRules`) — add policy/version summary and grouped settings/feedback;
  preserve the coherent-pair/focus/freshness/queued-load/stale-callback
  coordinator and immutable-version behavior; do not approve the screen yet
- [x] Pay Rules editor implementation (`PayPolicyRuleEditor.tsx` within `ForemanPayRules`) — add
  structured rule cards and reference-like action hierarchy; preserve all six
  rule types (`TIME_OF_DAY`, `DAILY_OVERTIME`, `WEEKLY_OVERTIME`,
  `MONTHLY_OVERTIME`, `DAY_OF_WEEK`, and `HOLIDAY`), exact
  validation/conversion, manual holidays, weekdays, and the worker-default-only
  illustration.
- [ ] Complete the Pay Rules screen acceptance gate and obtain one explicit
  user visual approval after integration.

Final integration:

- [x] Verified code-level navigation/header consistency — inspect `AppNavigator.tsx`,
  `types/navigation.ts`, role tests, and every header/back action; preserve
  native-stack details, gates, Company Settings -> Pay Rules, Android hardware
  back, and transitions; verify documented bottom Dashboard/Shifts/Payroll/More
  for both roles and separate Settings. Add no independent hamburger, admin, or
  legal destination
- [x] Final code-level regression and independent review — run full typecheck,
  lint, Jest, and `git diff --check`; audit behavior/privacy/status/null/
  currency/timezone/calculation and visual-system consistency across screens;
  obtain final independent `NO FINDINGS`.
- [ ] Complete the final Android/Fabric smoke and user visual review for both
  role flows and system/auth states. Record remaining FOREMAN paged
  Shifts/Details/CLOSED Summary coverage, exact WORKER Details narrow/font-scale
  coverage, keyboard/safe-area evidence, device/OS/Expo metadata, and iOS
  unavailability before declaring the redesign accepted.

## Design in Code

This cycle covers the approved Worker Dashboard, Evour mobile name and
backend weekly summary. Milestone 8.1 retains its history, approvals and
open checks, including separate Shifts and empty More acceptance before
the original shell's final acceptance. The new WORKER Settings action has
its own verification. Keep the existing release gates open.

QA-01–03 in the Mobile worktree are deferred. They do not block prototype
preparation. Keep tab labels readable, wrap at word boundaries without
splitting words, and verify WCAG AA contrast in the new design.

### 1. Design environment

- [x] Confirm `/home/oleksandr/Projects/design` on `feature/ui-prototype`
  at `65b4300` with the five project Skills listed in `AGENTS.md`.
- [x] Obtain independent read-only review of the Design in Code rules,
  resolve findings and repeat until `NO FINDINGS`. Owner integrates the
  reviewed canonical docs before prototype work. Integrated at `af205fb`.
- [x] Architect assigns the scoped experiment. Designer checks root main docs,
  worktree revision, local changes, Expo and React Native versions, lockfile,
  shared dependencies, Metro configuration, CLI flags and port 8082. Record
  the experiment under [DOCS_POLICY.md](DOCS_POLICY.md#design-in-code).

### 2. Minimal Expo Prototype

- [x] Follow the [prototype architecture](ARCHITECTURE.md#design-in-code-prototype).
  Start `npm run prototype` from design/mobile. Show one shared component with
  a visible local action and Reset in Android Expo Go. Verify Metro access to
  `mobile/src`, one React instance, Fast Refresh and independence from the API.
  Isolated Expo entry and smoke screen at `0781219`.
- [x] Inspect production module dependencies, source map and Android export
  assets in a temporary directory. Resolve isolation issues before proceeding.

### 3. Design Gallery and Design System Playground

- [x] Add role, screen and typed scenario selection, full-screen preview,
  local transitions, Back and Reset. Identify incomplete transitions.
- [x] Expose the same components, colors, typography and states in the
  Playground. Check shared changes against affected screens. Gallery and
  Playground at `2e6b3f4`.

### 4. Worker Dashboard Prototype

- [x] Build A3 Current API and A3 Demo with identical synthetic history.
  Label independent weekly Mock Data “Демо-дані”. Preserve all actions and
  states in [Worker UX](MOBILE_UX.md#workerdashboardscreen). Record the
  proposed alternative to three tiles and actual visible shift counts.

### 5. Design Fidelity Review and prototype approval

- [x] Designer compared both variants against A3 and baseline, corrected
  discrepancies and repeated capture. Independent prototype review returned
  `NO FINDINGS`.
- [x] Owner approved A3 Demo, Evour for the mobile app and a backend weekly
  block. Record the [approved local revision and evidence](UI_DESIGN_SYSTEM.md#worker-dashboard).
  The owner confirmed the financial rules and two-row criterion in stage 6.

### 6. Screen specification and independent docs review

- [x] Docs records the screen, navigation and branding decisions and the
  [weekly rules](SPEC.md#46-worker-dashboard-weekly-summary) and
  [API contract](API.md#get-my-weekly-summary).
- [x] Owner approved the period, whole-record attribution by `actualEndTime`,
  metrics, incomplete data, currency handling and weekly summary contract.
- [x] Owner approved the requirement for two complete collapsed shifts with
  all actions before scrolling in “Останні п’ять змін” at 411.43 × 891.43 dp
  and font scale 1.0. Narrow screens have no row quota.
- [ ] Independent read-only review against the approved prototype, current
  behavior, Pay Rules, Payroll and API. Docs resolves findings and repeats
  review until `NO FINDINGS`.
- [ ] Owner integrates the reviewed canonical docs before Backend work.

### 7. Backend, component handoff and Mobile integration

- [ ] Backend implements the approved WORKER-only read. Verify isolation by
  role, worker and company, full history beyond five rows, week boundaries,
  DST, policy changes, status transitions, exact settlement sums, zero,
  missing fields, mixed labels and concurrent reads. Review the API, tests
  and security independently. Owner integrates Backend before Mobile.
- [ ] Owner transfers `Button.tsx` and `__tests__/Button.test.tsx` in a
  separate commit. Verify focus, blur, disabled and loading states and
  regressions across affected screens.
- [ ] Owner transfers `WorkerDashboardView.tsx`, `WorkerDashboardShift.tsx`
  and `evour-mark.png` by approved SHA. Verify against the source manifest.
  Move the mark to production assets. Keep Gallery, Playground,
  `DashboardPreview`, fixtures and launch files in design.
- [ ] Mobile connects real data and actions, independent summary/history
  refresh and retry, reduced motion and role-specific navigation. Update
  Evour copy, accessible names and Expo display name across the app.
  Run typecheck, lint, focused tests, regressions and `git diff --check`.
  Verify Android production graph, source map and assets for isolation.

### 8. Independent code review and Visual QA

- [ ] QA reviews the integrated code read-only. Mobile corrects findings.
  Repeat until `NO FINDINGS`.
- [ ] Compare the integrated screen against the approved reference on
  Android with matching states. Check Settings from every WORKER tab,
  Back, touch, keyboard and TalkBack focus, retained onboarding drafts,
  FOREMAN navigation, Evour branding and shared Button states. Verify
  narrow layouts, accessibility, independent failures and real currency data.
- [ ] Verify 550 ms expansion and collapse, reduced motion and rapid
  reversal on Android. Check final height, accessibility and scroll position
  after repeated toggles. Run the [last five shifts production scenario](UI_DESIGN_SYSTEM.md#production-scenario-last-five-shifts).
  Verify the returned period, weekly values, ⓘ help and at least two complete
  collapsed shifts with all actions before scrolling at 411.43 × 891.43 dp
  and font scale 1.0. Record the count. Check other states and narrow screens
  for readability, accessible actions and scrolling without a row quota.
  Repeat after corrections. Record unavailable platforms separately.

### 9. Final owner acceptance

- [ ] Obtain explicit owner acceptance of the integrated screen and
  interactions with the review results and native evidence. The owner
  commits, pushes and merges the accepted integration.

## Milestone 9: Infrastructure

- [x] Add Docker Compose for PostgreSQL
- [ ] Add backend Dockerfile
- [x] Add local development compose file
- [x] Add README instructions for running locally

## Milestone 10: Web Admin

This is optional for first MVP.

Admin dashboard is planned as Vaadin UI inside the backend Spring Boot application.
A separate `web-admin/` project is no longer planned for the MVP.

- [ ] Add Vaadin dependency to `backend/`
- [ ] Configure Vaadin routes and ADMIN role security
- [ ] Create admin layout
- [ ] Add admin login/access behavior if needed
- [ ] Add users admin view
- [ ] Implement ADMIN user management after mobile MVP
- [ ] Add shifts admin view
- [ ] Add reports/admin summary view
