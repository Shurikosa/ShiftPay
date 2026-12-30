# ShiftPay Mobile UX

This document defines the UX of Evour, the ShiftPay mobile app. Use Evour
wherever the app name appears, including visible text, accessible names,
hints, errors and Expo display metadata. Check both roles, all auth states,
recovery, verification, onboarding, dashboards and remaining screens. See
[brand placement](UI_DESIGN_SYSTEM.md#2-product-direction).

This is the canonical mobile description of roles, routes, actions, states,
validation, business constraints and accessibility. See [UI_DESIGN_SYSTEM.md](UI_DESIGN_SYSTEM.md)
for visual direction, components and composition, [SPEC.md](SPEC.md) for product
requirements, [API.md](API.md) for data and [TASKS.md](TASKS.md) for sequencing.

## 1. Mobile UX Goal

The mobile app should help workers and foremen complete shift workflows quickly
on a phone.

The app should prioritize:

- clear login and registration
- company onboarding for foremen and workers
- fast shift joining for workers
- clear managed-shift visibility for foremen
- clear cancellation status
- readable shift status, salary, and premium pay information
- clear payroll request status for closed unpaid work
- simple forms with obvious success and error states

The MVP should feel like a practical workforce tool, not a marketing site.
Use the approved screen hierarchy to make current tasks and results easy to scan.

## 2. Target Users

### Worker

Workers use the app to join a shift, see their attendance status, and review
worked time and salary after a shift closes.

Worker tasks:

- register and log in
- join a company by company join code
- join a shift with a join code
- see current and past joined shifts
- review this week’s finalized worked time, earnings and unpaid earnings
- see company name in the dashboard or main menu
- see shift status, attendance status, worked minutes, and calculated salary
- see own read-only pay breakdown after close
- pause and resume themselves during an active joined shift
- see closed unpaid attendance records
- select unpaid work days and create a payout request
- track own pending and approved payout requests
- open Settings before or after company join and update their own name, email, and password

### Foreman

Foremen use the app to create and manage shifts, approve worker attendance, and
review worker and private foreman salary summary after closing a shift.

Foreman tasks:

- register and log in
- create a company if they do not have one
- create a shift
- manage company pay rules
- manage company name, worker/foreman default rates, and currency label
- see shifts they created and manage
- see company name in the dashboard or main menu
- share the join code with workers
- approve joined workers
- start, cancel, and close shifts
- pause themselves or pause everyone during an active shift
- see closed-shift summary
- review worker premium pay breakdowns for managed shifts
- review worker payout requests for their company and managed shifts
- approve pending payout requests
- open Settings before or after company creation, update their own name, email, and password, and reach Company Settings with nested Pay Rules only after a company exists

Admin users are not a mobile MVP target. Admin user management is deferred to
the Vaadin admin dashboard.

## 3. Design Principles

- Use a mobile-first layout.
- Use large touch targets and readable text.
- Follow the visual hierarchy and component contracts in `UI_DESIGN_SYSTEM.md`.
- Group related fields and settings. Keep actions and their consequences clear.
- Make shift status visible wherever a shift appears.
- Show loading, empty, error, and success states for network workflows.
- Use whitespace intentionally without creating large accidental empty zones.
- Hide decorative icons from accessibility services. Keep essential text
  visible and give every icon-only action an accessible name.
- Keep the Login hero decorative and follow its separate approval gate in
  `UI_DESIGN_SYSTEM.md` §8.
- Do not put business logic in UI components.
- Render returned monetary amounts with the applicable backend currencyLabel as plain text, for example `20.00 EUR` or `20.00 грн`. Do not assume ISO codes, apply exchange rates, or replace historical labels with the current company label.
- Format numeric text and date language with the device locale. Use the returned
  Company/PayPolicy timezone for company-domain date/time display where it is
  available; use the authenticated current-company timezone for records in that
  company. If a view has no applicable timezone, fall back to device timezone
  for display only and never use that fallback to infer pay boundaries.
- Missing values use field-specific pending/unavailable copy, never numeric
  zero. A backend-returned zero remains zero.
- Screens should use the typed API client rather than calling `fetch` directly.
- Support responsive wrapping, narrow viewports, keyboard-safe reachability,
  and system font scale 1.5 without clipping critical content.

## 4. Navigation Model

### Unauthenticated Flow

- `LoginScreen`
- `RegisterScreen`

The app opens in this flow when no valid session is available.

On app start:

1. Load the stored token through the session storage abstraction.
2. If a token exists, call `GET /api/v1/users/me`.
3. If the token is valid, route by user role.
4. If the token is missing or invalid, clear the session and show login.

JWT/session expiration stays enabled. For the MVP, the backend default
session lifetime should be 8 hours. The app should restore valid sessions
automatically through `GET /api/v1/users/me`.

Future biometric unlock or refresh-token/long-lived session support can be
added later.

### Worker Flow

- without a company, the role gate renders route/screen `JoinCompany`
- worker tab route `WorkerDashboard`
- worker stack route `JoinShift`
- worker tab route `MyShiftHistory`
- worker tab route `WorkerPayroll`
- worker stack route `WorkerShiftDetails`
- worker stack route `OwnSettings`, opened by the bottom `Settings` action

Worker navigation is centered on joining a shift and reading personal attendance
history from `GET /api/v1/me/shifts/page`; the legacy endpoint without `/page`
remains only for installed-client compatibility. A worker who does not belong to a company
should be routed to company join before shift join.

The `JoinCompany` gate still exposes a visible button labelled `Settings`.
Closing Settings returns to `JoinCompany` and preserves its in-progress form
state; Settings does not bypass the company requirement for shift features.

Worker payroll navigation is centered on backend-owned payroll data from
`GET /api/v1/me/payable-attendances`,
`POST /api/v1/me/payout-requests/preview`, and
`GET /api/v1/me/payout-requests`.

### Foreman Flow

- without a company, the role gate renders route/screen `CreateCompany`
- foreman tab route `ForemanDashboard`
- foreman stack route `CreateShift`
- foreman stack route `ForemanShiftDetails`
- foreman stack route `ShiftSummary`
- foreman tab route `ForemanPayrollRequests`
- foreman stack route `ForemanCompanySettings`, with `ForemanPayRules` nested
  from Company Settings
- foreman full managed-shifts view and own Settings screen

The foreman shift details screen keeps attendance in its current section. A
dedicated attendance destination does not exist and must not be added during
this presentation redesign.

Foreman navigation is centered on managed shifts from
`GET /api/v1/me/managed-shifts/page`; the legacy endpoint without `/page`
remains only for installed-client compatibility. A foreman who does not have a company should
be routed to company creation before shift creation or shift start.
The `CreateCompany` gate still exposes the same visible `Settings` button.
Closing Settings returns to `CreateCompany` and preserves its in-progress form
state. Company Settings and Pay Rules are hidden and inaccessible until the
FOREMAN has created a company.
Foreman payroll navigation shows payout requests from
`GET /api/v1/me/managed-payout-requests`.
Company Settings navigation uses `GET/PUT /api/v1/me/company`. Pay Rules is opened from Company Settings and uses `GET /api/v1/me/pay-policy`,
`PUT /api/v1/me/pay-policy`, and optionally
`GET /api/v1/me/pay-policy/versions`.

Both roles use React Navigation bottom tabs for `Dashboard`, `Shifts` and
`Payroll`. Preserve typed native-stack details, auth/company gates, existing
actions and Android hardware-back behavior. WORKER Shifts opens the full
personal attendance list
from `GET /api/v1/me/shifts/page` (the existing `MyShiftHistory` item behavior
inside the new page envelope). FOREMAN Shifts opens a full managed-shift list
from `GET /api/v1/me/managed-shifts/page`, not the personal attendance
endpoint. Payroll uses each role's existing payroll screen.

For WORKER, the fourth bottom control is a visible `Settings` action. It
opens `OwnSettings` above the current tab from Dashboard, Shifts or Payroll.
Keep the active tab selected. Close, header Back and Android Back return to
the opener without resetting tab history. After touch, clear the Settings
outline. After keyboard or TalkBack activation, restore focus to Settings
and show the appropriate focus indication. Verify each input mode separately.

FOREMAN keeps empty selectable More without content, actions or messages
and a separate visible Settings button on Dashboard. Both onboarding gates
retain visible Settings and the draft on return. Foreman Settings links
to the existing Company Settings and nested Pay Rules only when a company
exists. There is no independently specified hamburger menu destination.
ADMIN continues to use the unsupported-role state and has no mobile MVP flow.

Both dashboards use their role's `/page` endpoint with `limit=5` and show at most the five newest returned
shifts. `View all` opens the full Shifts view, whose first request uses
`limit=20`; a visible `Load more` requests the opaque `nextCursor` until no
older page remains. Loaded items retain backend order. Search and filtering,
including by date, are explicitly deferred.

Each shift card has a separate accessible chevron that expands or collapses
inline details for that one record on both dashboard and full history. A
separate visible `Full view` action (localized as `Повний перегляд` when the UI
is Ukrainian) opens the existing role detail screen; the chevron never
navigates. Inline content uses only the returned fields enumerated under the
history screens below and keeps shift, attendance, and payment statuses
distinct.

### Shared presentation and state contract

Use the shared components in `UI_DESIGN_SYSTEM.md` §4. Check the impact on
existing screens before changing a shared component. Preserve accessibility
and behavior across affected states.

Every redesigned network screen must preserve:

- a blocking first load for the affected content and a non-destructive
  refresh state where content already exists. On WORKER Dashboard, each
  first load blocks only its own section;
- a specific empty state and current next action when one exists;
- safe backend/field errors, generic network fallback, and retry/recovery;
- disabled/busy controls that prevent duplicate mutations;
- success or conflict feedback that remains visible for the current operation;
- current focus/unmount and stale-response protections.

Status badges use the canonical copy dictionary in `UI_DESIGN_SYSTEM.md`.
Shift, attendance, attendance payment, payout request, PayCalculation snapshot,
and pause states must not be collapsed into one label.

### Screen scope and actions

See `UI_DESIGN_SYSTEM.md` §8 for production composition. The session,
unsupported-role and company gates are conditional flows. The table covers
production behavior. Prototype scenarios may use synthetic data only within
the approved experiment in [DOCS_POLICY.md](DOCS_POLICY.md#design-in-code).

| Screen/component | Required behavior |
| --- | --- |
| `LoginScreen` (`Login`) | Email and password, password visibility, Log in, visible Forgot password and Create account. |
| Forgot password | Public email request, six-digit code and new-password confirmation, then Login. Keep Back reachable and require explicit sign-in. |
| `RegisterScreen` (`Register`) | Account and role selection, registration and email verification. |
| `RestoreSessionScreen` | Loading feedback while restoring the protected session. |
| `UnsupportedRoleScreen` | Explain the unsupported role and offer only existing recovery/logout actions. |
| `JoinCompanyScreen` | Explain joining by code. Keep Settings visible and return to the same draft on close. |
| `CreateCompanyScreen` | Explain company, currency and default-rate inputs. Keep Settings visible and return to the same draft on close. |
| `WorkerDashboardScreen` (`WorkerDashboard`) | Identity, role, company, weekly summary, Join shift, latest five shifts, View all, inline expansion, Full view, refresh/retry and logout. Shifts and Payroll use the bottom bar. |
| `JoinShiftScreen` (`JoinShift`) | Code entry, eligibility guidance, accessible feedback and keyboard-safe join action. |
| `MyShiftHistoryScreen` (`MyShiftHistory`; WORKER Shifts) | Cursor-paged personal attendance history, first 20 plus Load more, inline expansion, visible Full view and separate dates/duration/amount/status. |
| `WorkerPayrollScreen` (`WorkerPayroll`) | Payable work selection, backend preview, request creation and request history by status. |
| `WorkerShiftDetailsScreen` (`WorkerShiftDetails`) | Status, timing, work, returned pay breakdown and applicable pause action. |
| `ForemanDashboardScreen` (`ForemanDashboard`) | Identity, role, company and join code, separate Settings, Create shift, My shift history, Payroll, latest five managed shifts, View all, inline expansion, Full view, refresh/retry, logout and bottom navigation. |
| Foreman managed Shifts view | Cursor-paged managed-shift list, first 20 plus Load more, expandable cards, visible Full view, and existing foreman shift details. |
| Worker/Foreman Settings | Own name, email, and password areas plus read-only applicable company timezone; available during company onboarding; FOREMAN gets Company Settings navigation only after company creation. |
| Bottom bar | WORKER Settings opens `OwnSettings` from the active tab. FOREMAN More is selectable and intentionally empty. |
| `CreateShiftScreen` (`CreateShift`) | Explain shift and rate inputs with company/currency context. Keep create reachable with the keyboard open. |
| `ForemanShiftDetailsScreen` (`ForemanShiftDetails`) | Status, shift, pause, attendance, rates, returned metrics and lifecycle actions. Separate destructive decisions. |
| `ShiftSummaryScreen` (`ShiftSummary`) | Closed status, returned totals and per-worker attendance/pay breakdown. |
| `ForemanPayrollRequestsScreen` (`ForemanPayrollRequests`) | PENDING/APPROVED filters, request status and details, conditional approve action. |
| `ForemanCompanySettingsScreen` (`ForemanCompanySettings`) | Identity, localization, defaults, read-only details, Pay Rules link, visible dirty/save feedback and keyboard-safe actions. |
| `ForemanPayRulesScreen` (`ForemanPayRules`) | Policy version, week, stacking, rule editor, explanations, visible async/save state. |

Production uses only fields, statuses and actions available to each screen.

## 5. Screens

### LoginScreen

Purpose:

- authenticate an existing user
- restore role-based navigation after successful login

Fields:

- email
- password

Actions:

- log in
- open Forgot password for WORKER and FOREMAN
- navigate to register

API calls:

- `POST /api/v1/auth/login`
- after login, store the returned token and user
- restore later sessions through `GET /api/v1/users/me`

States:

- loading while submitting
- field validation error
- invalid credentials error
- generic network error

Rules:

- retain entered values and field errors after a rejected attempt
- block duplicate submit while authentication is in flight
- provide an accessible password-visibility action
- keep submit reachable with the keyboard and increased system text size
- Follow the Login asset and composition contract in `UI_DESIGN_SYSTEM.md` §8.
  Keep the hero decorative, accessibility-hidden and clear of keyboard/form
  interaction. Do not add Terms/Privacy copy or legal routes.

### Forgot password

Purpose: recover a WORKER or FOREMAN account from Login without an existing
session. Use `POST /api/v1/auth/password-reset/request` for the initial send
and every resend, then `POST /api/v1/auth/password-reset/confirm` with the
returned opaque `requestId`, six-digit code, and new password. This route is
available from unauthenticated Login and has a labelled Back action to Login
on both steps; Android hardware Back follows the same route. Back never
submits or silently signs in.

- Email step: trim email for submission, require a well-formed address and the
  255-character limit, disable duplicate submit, and show progress. After
  202, show the API's conditional copy: “If this address can be recovered,
  check your email for a code.” Do not state that an account or message exists.
  Keep the `requestId` only in active navigation state, never persistent
  storage. A network timeout leaves delivery uncertain; allow retry, without
  claiming a code was sent. A fresh accepted request replaces the active id.
- Code/new-password step: require six ASCII digits and a nonblank 8-to-72-
  character new password before submit. Provide accessible password visibility
  and keyboard type/return behavior. Keep confirm disabled while submitting;
  clear both secret fields on Back, screen exit, success, or reset restart.
  Never log, persist, or send them to analytics. Do not repopulate secrets from
  navigation state or after a rejected request.
- Resend uses the request endpoint with the same email. Disable it during a
  successful 60-second local cooldown and while submitting. Honor 429
  `Retry-After` for a server cooldown/rolling limit; show a retry countdown
  without asserting whether the address is eligible. The 429 response has no
  new id, so keep the previous id and any unexpired code. A 202 replaces the
  id and starts a new 10-minute window and five-attempt budget. Delivery
  failure is not publicly distinguishable; explain that users can retry after
  the cooldown if no email arrives.
- Wrong code before the fifth failure: show the generic invalid-code error and
  `attemptsRemaining`; clear the code input. The fifth failure is terminal 409
  `PASSWORD_RESET_ATTEMPTS_EXHAUSTED`, with no `Retry-After`; offer a new request.
  An expired, reused, or superseded request is 410
  `PASSWORD_RESET_REQUEST_EXPIRED`, with no `Retry-After`; clear secrets and
  offer a new request. Password validation errors do not consume an attempt.
  Use a generic network error for transport failures, keep nonsecret email/id
  in active memory for retry, and do not claim the reset succeeded.
- On 204, clear transient code, password, id, and email, show a brief success
  state, and return to Login. Do not create, restore, or persist a session; the
  user enters the new credentials in Login. An ambiguous confirm timeout may
  mean the server committed; explain that the user can try logging in with
  the new password or request a new code, without asserting success.
- Keep the branded form scrollable above the keyboard, with safe-area insets,
  reachable Back, resend, and submit controls on a narrow viewport and at
  system font scale 1.5. Long translated text wraps without clipping. The
  code entry, countdown, errors, busy state, and password visibility have
  accessible labels and announcements; disabled actions remain understandable.

### RestoreSessionScreen

Purpose:

- resolve an existing stored session before role routing

Presentation:

- use the same branded system-state shell as other app-level states
- show intentional, accessible loading feedback without fabricated progress
- avoid a blank screen, a dashboard preview, or actions that bypass session
  validation

Rules:

- load access tokens only from OS-backed protected session storage, then use
  `GET /api/v1/users/me` for restore, invalid-session clearing, and role routing
- remove the current unprotected `AsyncStorage` token fallback. Never write or
  copy a token there when protected storage is unavailable. During transition,
  delete a legacy fallback-only token without authenticating with it and route
  to Login; if protected and legacy copies both exist, delete the legacy copy
  and restore only the protected session. Logout clears both the protected
  session and the legacy fallback key while migration support remains
- if protected storage cannot be read or written, do not treat login or a
  replacement session as complete, do not retain a transient token, and show a
  safe session-storage error followed by Login/retry when protected storage is
  available
- apart from the required safe-login transition above, do not add unrelated
  navigation or domain behavior

### UnsupportedRoleScreen

Purpose:

- explain that the authenticated role has no mobile MVP flow

Presentation:

- use the branded system-state shell and reference-like surface hierarchy
- present the role limitation clearly and expose only the existing
  recovery/logout action

Rules:

- do not create an ADMIN mobile flow or new destination
- preserve existing session/logout behavior

### RegisterScreen

Purpose:

- create a `WORKER` or `FOREMAN` account

Fields:

- first name
- last name
- email
- password
- role selection: `WORKER` or `FOREMAN`

Actions:

- register
- return to login
- after successful registration, confirm the six-digit email code or request a resend

API calls:

- `POST /api/v1/auth/register`
- `POST /api/v1/auth/email-verification/confirm`
- `POST /api/v1/auth/email-verification/resend`
- after confirmation, return to Login for explicit sign-in; registration and
  verification do not create a session

Rules:

- use the shared branded auth/onboarding shell, clear intro, elevated grouped
  form surface, and primary/secondary action hierarchy in `UI_DESIGN_SYSTEM.md` §8
- do not allow `ADMIN` registration in the mobile UI
- after FOREMAN registration/login, prompt company creation if no company exists
- after WORKER registration/login, prompt company join if no company exists
- show backend validation and duplicate-email errors clearly
- map 409 `EMAIL_ALREADY_IN_USE` to “This email address is already registered.
  Please choose another.”; offer verification resend for an owner whose account
  is still unverified
- show a dedicated code-entry step after registration, with address context,
  six-digit input, resend countdown, expiry and attempt feedback, disabled busy
  actions, Back, keyboard-safe layout, and accessible error announcements
- after registration or a 202 resend response, use conditional copy such as
  “If verification is pending, check your email for a code.” Do not claim that
  a new message was sent: the same 202 covers unknown/verified addresses,
  address cooldown and rolling limits, and delivery failure. A local 60-second
  countdown only guides when to try again; it does not prove delivery or that
  the server accepted a new code. A resend blocked by an address limit leaves
  any current code and its remaining attempts unchanged. Only trusted-client-IP
  throttling produces a public 429 with `Retry-After`; invalid email is 400.
- on the fifth wrong code, show 409 `EMAIL_VERIFICATION_ATTEMPTS_EXHAUSTED`
  without a `Retry-After` countdown and make that code unusable. Offer resend
  when allowed by the local countdown; a successfully accepted new delivery
  starts a new code and five-attempt cycle, while a failed or internally
  blocked resend leaves the exhausted cycle exhausted. Do not suggest that
  waiting alone restores attempts or that registering the same email again is
  the recovery path
- when Login returns `EMAIL_NOT_VERIFIED` after a correct password, route to
  the same verification step; never retain the password there

### CreateCompanyScreen

Purpose:

- let a foreman create their company before creating shifts

Fields:

- company name
- currency label
- optional default worker hourly rate
- optional default foreman hourly rate

Actions:

- create company

API calls:

- `POST /api/v1/companies`
- refresh `GET /api/v1/users/me` after success

Rules:

- use the shared branded onboarding shell and grouped elevated company form
  in `UI_DESIGN_SYSTEM.md` §8. Keep the final action keyboard-safe
- only FOREMAN uses this screen
- FOREMAN cannot create or start shifts before company creation
- currency label is required free-form display text; examples such as `EUR`, `€`, `USD`, `долар`, `грн`, or `元` are hints, not a closed list. Use the exact shared boundary algorithm: remove only leading/trailing code points in this set, U+0009–U+000D, U+0020, U+0085, U+00A0, U+1680, U+2000–U+200A, U+2028, U+2029, U+202F, U+205F, and U+3000; reject a blank result; then limit it to 64 Unicode code points, not UTF-8 bytes or UTF-16 code units. Preserve all non-boundary Unicode/case without normalization. Do not rely on JavaScript `trim()`; backend validation is authoritative, and the screen must display a backend field-validation response if rejected
- default rates may be left empty and configured later in Company Settings, but shift creation then requires explicit rates until defaults exist
- show company join code after creation so it can be shared with workers
- keep a visible `Settings` button available before company creation; closing
  Settings returns to this form without clearing its in-progress values

### JoinCompanyScreen

Purpose:

- let a worker join a company before joining shifts

Fields:

- company join code

Actions:

- join company

API calls:

- `POST /api/v1/companies/join`
- refresh `GET /api/v1/users/me` after success

Rules:

- use the shared branded onboarding shell, elevated join-code surface, and
  action/feedback hierarchy in `UI_DESIGN_SYSTEM.md` §8
- only WORKER uses this screen
- normalize company join code visually as uppercase if practical
- WORKER cannot join a shift before joining that shift's company
- keep a visible `Settings` button available before company join; closing
  Settings returns to this form without clearing its in-progress join code

### WorkerDashboardScreen

Use the [approved A3 Demo reference](UI_DESIGN_SYSTEM.md#worker-dashboard).
Show the Evour mark and name with the worker's name, role and company
right-aligned. Follow with This week and one primary `Join shift` action for code entry. Follow
with Current and recent shifts, `View all` and logout with busy/error
feedback. Keep history and payroll in the bottom bar without duplicate
shortcuts. Settings is a bottom action. Without a company, show JoinCompany
with Settings and retain the join-code draft on return.

- Use the authenticated `GET /api/v1/users/me` context and
  `GET /api/v1/me/shifts/page?limit=5`. Show at most five records in backend
  order, without continuation. View all opens the full Shifts list.
- Show returned hours and salary before expansion, with the historical
  label. Distinguish zero, null, pending and non-payable states. Keep shift,
  attendance, payment, personal/crew pause and breakdown states distinct.
  Show active pause or Not paused when supplied. Preserve empty history
  guidance and access to Join shift.
- A chevron toggles returned details inline. A separate visible Full view
  opens `WorkerShiftDetails`. Use 550 ms for expansion and collapse, with
  immediate transitions for reduced motion. Keep actions reachable at 1.5
  font scale and on narrow screens.

#### Weekly summary states

Follow the approved [business rules](SPEC.md#46-worker-dashboard-weekly-summary)
and [read contract](API.md#get-my-weekly-summary). Display the returned
current-week results from `GET /api/v1/me/weekly-summary` independently of
history. Never derive them from the five rows or Payroll. Demo values and
“Демо-дані” stay in prototype.

- On focus and pull to refresh, request both the weekly summary and recent
  shifts for the current worker and company. Each first load blocks only
  its own section. Keep the other section, available history, Join shift,
  View all, navigation and logout usable.
- Show errors and Retry in the affected section. Each Retry repeats only
  that section's request. Retain prior content during refresh
  for the same scope, marking an unsuccessful refresh as stale. Clear stale
  totals on a known week change and discard responses from obsolete requests,
  users, companies or sessions. Apply existing auth recovery for 401.
  On missing company, refresh the profile and follow the company gate.
- Beside This week, show the inclusive local date range from `weekStart`
  through the day before `weekEndExclusive` in the returned `timeZone`.
  Keep the company timezone in Settings. Use a named ⓘ button to open
  [contextual help](UI_DESIGN_SYSTEM.md#progressive-disclosure) explaining
  that Unpaid includes `UNPAID` and `PAYMENT_REQUESTED` until paid, and
  that each finalized shift counts in full in the week of its `actualEndTime`.
- Show Earnings prominently and Worked and Unpaid below. Format Worked
  as hours and minutes.
  Use two decimals and the exact label for each amount. For multiple
  labels show separate Earnings and Unpaid pairs and one Worked value.
  Warn about unknown currency. Use unavailable copy for null metrics and
  preserve true zero. An empty week shows no finalized shifts and zero
  worked time without a currency. An empty history is a separate state.

### JoinShiftScreen

Purpose:

- let a worker join an OPEN shift before start or an ACTIVE shift as a late worker by join code

Fields:

- join code

Actions:

- submit join code

API calls:

- `POST /api/v1/shifts/join`
- refresh `GET /api/v1/me/shifts/page?limit=20` after success

Rules:

- normalize user input visually as uppercase if practical
- worker never enters or edits hourly rate
- worker must already belong to the shift's company
- backend accepts joins only for `OPEN` and `ACTIVE` shifts
- show duplicate join, unknown code, forbidden, and `CLOSED`/`CANCELLED`/`DISCARDED` shift errors

### MyShiftHistoryScreen

Purpose:

- list shifts where the current user has a worker attendance record

Content:

- shift title
- location
- company name
- shift status
- attendance status
- payment status when present: `UNPAID`, `PAYMENT_REQUESTED`, or `PAID`
- pause status when active
- actual date/time when available
- salary when calculated
- premium totals indicator when backend returns one

API calls:

- first page: `GET /api/v1/me/shifts/page?limit=20`
- continuation: `GET /api/v1/me/shifts/page?limit=20&cursor=<nextCursor>`

Rules:

- this screen is worker attendance history
- do not use it as foreman managed-shift history
- append each page in returned order; keep already loaded items during a
  continuation error and expose retry. Show `Load more` only when `nextCursor`
  is non-null. Do not add search or date filtering in this phase
- the chevron expands inline on this screen as on the dashboard. The
  expanded area may show returned company name, location, shift status,
  attendance status, payment status, actual start/end, payable start, break,
  pause and worked minutes, active pause state, hourly-rate snapshot,
  calculated salary, and persisted currency label when present. Do not derive
  duration, money, missing values, or pay breakdowns
- provide a separate visible `Full view` action to
  `WorkerShiftDetails`; the chevron is not the navigation control
- pay breakdown seconds, exact minutes, and base/premium/total amounts are backend audit fields; audit amounts can have up to 8 decimal places, so mobile may format them for display but must not calculate or re-sum them
- scale-2 settlement money, whole-number payout amounts, and scale-8 audit money
  use their distinct formatting contracts from `UI_DESIGN_SYSTEM.md`; do not
  apply a default three-fraction-digit locale formatter to audit values

### WorkerShiftDetailsScreen

Purpose:

- show details for one joined shift from the worker perspective

Content:

- shift title and location
- company name
- shift status
- attendance status
- actual start/end times when available
- hourly rate snapshot
- break minutes
- payable start time when provided by the backend
- current personal/all pause state
- persisted pause minutes after close
- worked minutes
- calculated salary
- read-only own pay breakdown after close when returned by the backend
- payment status when present

API calls:

- can use selected item data from `GET /api/v1/me/shifts/page`
- may refresh history if needed
- `POST /api/v1/shifts/{shiftId}/pauses/me/start`
- `POST /api/v1/shifts/{shiftId}/pauses/me/end`

Rules:

- worker pause controls are available only while the shift is `ACTIVE`
- worker pause controls require approved attendance, not only a pending join request
- worker pause controls affect only the current worker
- show whether an all-participant pause is active from `pauseState`
- do not calculate pause-adjusted salary on the client
- do not calculate premium pay, overtime, effective rates, or pay breakdown totals on the client
- do not calculate rounded payroll minutes or payout amount on the client
- pay breakdown `payableMinutes` is display-oriented; mobile must not use it to derive amounts
- if payCalculation is absent/null for legacy closed attendance, treat persisted calculatedSalary as the backend final amount; when totals are returned, base equals calculatedSalary and premium is 0. Do not ask the client to reconstruct a breakdown or recalculate it.
- if a returned payCalculation or segment has `snapshotStatus: "UNAVAILABLE"`, show a neutral unavailable-breakdown state. Persisted durations and amounts may be displayed, but appliedRules is null (never an empty-rule result) and mobile must not infer that no premium rules applied or recalculate any amount.
- detailed PayCalculation/PaySegment amounts are scale-8 audit data. Show stored calculatedSalary for normal currency display; do not independently round or sum segment amounts, because the audit-component sum can differ from the once-rounded currency salary.
- for late workers, display backend persisted `payableStartTime`, `workedMinutes`, `pauseMinutes`, and `calculatedSalary`; do not derive them from `actualStartTime`

### WorkerPayrollScreen

Purpose:

- let a worker select CLOSED unpaid work days and create a payout request
- show pending and approved payout requests for the current worker

Content:

- company name
- selectable list or calendar of payable attendance records
- checkbox beside each unpaid closed day
- shift title, date, location, raw worked minutes or formatted hours/minutes
- backend-calculated whole-number payout amount
- selected total raw minutes and payout amount from backend preview
- backend currency label beside each amount and preview/request total
- own payout request history with status badges

Actions:

- select or clear attendance records
- submit payout request
- refresh payable attendances and payout requests

API calls:

- `GET /api/v1/me/payable-attendances`
- `POST /api/v1/me/payout-requests/preview`
- `POST /api/v1/me/payout-requests`
- `GET /api/v1/me/payout-requests`

Rules:

- show only backend-returned payable attendance records
- use explicit attendanceIds from selected checkboxes
- disable submit when no attendance is selected
- call `POST /api/v1/me/payout-requests/preview` after selection changes before showing selected totals
- selected total raw minutes and payout amount must come from the latest backend preview response
- do not allow one selection to visually combine different currency labels. If the backend returns `MIXED_CURRENCY_LABELS`, keep the items separate and tell the worker to create separate requests
- a payable legacy item with `currencyLabel: null` may be shown as an unknown historical label but cannot be submitted; show the backend conflict explaining that it has no stored currency label and must not be relabelled from current Company Settings
- do not sum selected totals locally and do not calculate payroll locally
- preview is non-binding; create can still fail or return changed totals because the backend revalidates and recalculates during creation
- after successful request creation, refresh payable attendances and payout requests
- if selected attendanceIds contain duplicates due to UI state bugs, backend returns 400; the UI should refresh selection state instead of trying to de-duplicate silently
- `UNPAID` items are selectable
- `PAYMENT_REQUESTED` and `PAID` items are shown only in request/history context, not as selectable payable items
- mobile may format minutes into hours/minutes for display
- mobile must not calculate salary, rounded payable minutes, or payout amount
- backend preview/create `payoutAmount` and raw payable time are the payroll values shown on cards and selected-total UI
- do not show `payoutRoundedMinutes` or exact calculated amount on payout request
  cards in the current flow; any future inline audit presentation first requires
  a canonical docs update
- use status badges for `UNPAID`, `PAYMENT_REQUESTED`, `PAID`, `PENDING`, and `APPROVED`
- if backend returns a conflict because an item was already requested or paid, refresh and show the updated state

### ForemanDashboardScreen

Purpose:

- show shifts created and managed by the current foreman

Content:

- current user name
- company name
- `Create shift`, `My shift history` (managed shifts) and `Payroll`; see
  `UI_DESIGN_SYSTEM.md` §8 for the production layout
- separate visible button labelled `Settings`; Company Settings and Pay Rules are reached from foreman Settings after company creation
- at most five latest managed shifts in backend order, with `View all` to the full managed Shifts view
- a chevron on each managed-shift card to expand returned details inline, plus access to the existing detail screen
- status labels for `OPEN`, `ACTIVE`, `CLOSED`, `CANCELLED`, and `DISCARDED`

API calls:

- `GET /api/v1/users/me`
- `GET /api/v1/me/managed-shifts/page?limit=5`

Rules:

- if no company exists, render `CreateCompanyScreen`
- this screen should not use `GET /api/v1/me/shifts`
- ADMIN has no mobile MVP route to this screen

### Foreman managed Shifts view

- Request the first 20 managed shifts with
  `GET /api/v1/me/managed-shifts/page?limit=20`, then append
  `/api/v1/me/managed-shifts/page?limit=20&cursor=<nextCursor>` pages through visible `Load more` until the
  cursor is null. Preserve `createdAt` descending then shift id descending.
  Do not call `GET /api/v1/me/shifts`, and do not add search or date filtering.
- Preserve loading, empty, refresh, error/retry, real statuses, and existing
  navigation to `ForemanShiftDetails`. A continuation error retains already
  loaded cards and offers retry.
- The chevron expands returned company name, location, status, join code,
  actual start/end, default break, worker default rate, owner-foreman rate,
  currency label, and personal/global pause state when present. It performs no
  calculation. A separate visible `Full view` action opens
  `ForemanShiftDetails`.

### Own Settings (WORKER and FOREMAN)

- Open from the WORKER bottom Settings action or the FOREMAN Dashboard
  Settings button. Both roles have a visible Settings button on their
  company gate. Close/back returns to the exact opener with its draft intact.
- Show the current user's first and last name and allow an update of both via
  `PUT /api/v1/users/me`. Send both fields; use the returned `UserResponse` to
  refresh identity/context after success. Keep current values after validation
  or network failure and prevent duplicate saves while pending.
- Show the current email and a separate email-change form with new email and
  current password. On Settings open, `GET /api/v1/users/me/email-change`
  restores any active non-secret pending state; 204 shows the start form.
  `POST /api/v1/users/me/email-change` starts verification;
  it never changes the name request, and the old email remains displayed as
  the active login/profile address until confirmation succeeds. After a 202,
  show the normalized pending address, six-digit code field, absolute and code
  expiry, attempts remaining, resend countdown/action, and Cancel. Confirm
  through `POST /api/v1/users/me/email-change/confirm`, resend through
  `POST /api/v1/users/me/email-change/resend`, and cancel through
  `DELETE /api/v1/users/me/email-change`.
- After an ambiguous start or resend network result, read the pending endpoint
  before enabling another mutation. Resume from its returned expiry/countdown
  metadata when present; if it returns 204, show the start form. Never infer
  that an email was sent or a resend was consumed from a client timeout alone.
- The pending-email state distinguishes invalid code, exhausted attempts, code
  expiry with resend still possible, absolute pending expiry, resend cooldown
  or limits, target-address conflict, current-password failure, rate limiting
  with `Retry-After`, and delivery unavailable. Initial delivery failure
  returns to the editable start form because no pending change exists; resend
  delivery failure keeps the previous code/expiry and does not consume a
  resend. Cancellation or expiry restores the start form and leaves the old
  address/session unchanged. Never retain the code or current password after
  leaving the active input flow.
- The fifth invalid code returns 409
  `EMAIL_VERIFICATION_ATTEMPTS_EXHAUSTED`, immediately ends the pending flow,
  and shows no retry countdown or `Retry-After` behavior. Return to the start
  form with clear copy that a new change is required; a new start can still
  receive its normal temporary 429 rate-limit response.
- Treat 409 `EMAIL_VERIFICATION_RESENDS_EXHAUSTED` as a terminal resend-budget
  state with no `Retry-After`; keep an unexpired current code usable, otherwise
  offer cancel/new start. Only temporary cooldown or rolling-limit 429 states
  show a retry countdown from `Retry-After`.
- Show a separate password-change form with current and new password and use
  `PUT /api/v1/users/me/password`. Email and password fields never travel in
  `PUT /api/v1/users/me`. Keep safe non-password input after a validation or
  credential error, never repopulate passwords, and clear password fields
  after success or when leaving Settings. Password recovery is not part of
  this flow.
- Confirmed email change and successful password change return `LoginResponse`.
  Persist its replacement token and user together before reporting final
  success. The server has already incremented `credentialVersion`, so every
  older token, including the request token, is unusable while the replacement
  keeps this phone signed in. If the response is lost or secure storage fails,
  clear the old session after `SESSION_REVOKED` and route to Login; recover
  with the new email plus current password after email confirmation, or the
  unchanged email plus new password after password change.
- Prevent overlapping credential saves on one phone. If a competing email or
  password mutation returns 409 `CREDENTIAL_VERSION_CONFLICT`, it changed no
  credential and returned no session. Reconcile against protected storage: if
  another local operation already stored a newer session, keep it and validate
  it through `GET /api/v1/users/me`; otherwise clear the stale session and
  route to Login. Apply the same reconciliation to 401 `SESSION_REVOKED`.
- Show the applicable current-company timezone read-only when available. Do
  not present it as an editable dashboard setting or use device timezone as a
  company policy value.
- FOREMAN Settings also links to FOREMAN-only Company Settings, where Pay Rules
  remains nested, but only when the FOREMAN already has a company. WORKER
  Settings never exposes company rates, join code management, or Pay Rules.
- Do not add avatar, phone, language, trade, specialty, notification, rate, or
  other editable fields. The editable scope is name, email, and password only.
- Hourly-rate change requests and worker trade/specialty are deferred; they
  have no controls or API in this phase.

### ForemanCompanySettingsScreen

Purpose:

- let a foreman manage the current company's basic settings and open Pay Rules

Content:

- editable company name
- editable free-form currency label
- optional default worker hourly rate
- optional default foreman hourly rate
- read-only company join code
- read-only company timezone
- Pay Rules navigation row/button
- clear saved, loading, validation, and error states

API calls:

- `GET /api/v1/me/company`
- `PUT /api/v1/me/company`

Rules:

- only FOREMAN sees or navigates to Company Settings; WORKER and ADMIN mobile navigation must not expose it
- currency label is free-form Unicode display text up to 64 Unicode code points. Use the exact shared boundary algorithm: remove only leading/trailing code points in this set, U+0009–U+000D, U+0020, U+0085, U+00A0, U+1680, U+2000–U+200A, U+2028, U+2029, U+202F, U+205F, and U+3000; reject blank input after removal; and count the result by Unicode code points, not UTF-8 bytes or UTF-16 code units. Preserve all non-boundary characters/case without normalization; do not use JavaScript `trim()`. Mobile may mirror this validation for immediate feedback, but backend validation is authoritative and its field-validation response must be displayed if rejected. Do not use a fixed currency picker or require an ISO code
- explain that currency is a name shown beside amounts and that Evour does not convert money
- worker and foreman defaults are independent, optional, non-negative values with at most two decimal places
- explain that defaults prefill/fallback for new shifts only and do not alter existing shifts or payroll history
- if a migrated company returns `currencyLabel: null`, require a valid label to save before allowing a new shift; do not use the current label to repaint any legacy history
- timeZone and joinCode are visible but read-only in this phase
- Pay Rules is part of Company Settings navigation but remains saved through its separate immutable policy endpoint

### ForemanPayRulesScreen

Purpose:

- let a foreman configure company premium pay policy

Content:

- company name
- read-only company default worker hourly rate and currency label used for examples
- current policy version and company timezone
- “Week starts on” selector with guidance explaining that it is the first day of the working week and the weekly overtime counter resets at the beginning of that day in the company timezone
- stacking strategy segmented control labelled `Combine all premiums` for backend `ADD` and `Use highest premium only` for backend `HIGHEST_ONLY`
- enable/disable rule toggles
- percentage inputs for each enabled rule
- per-rule illustrative premium/rate preview when a company default worker rate and currency label exist
- “Time of day” inputs for `TIME_OF_DAY`
- “Daily overtime”, “Weekly overtime”, and “Monthly overtime” threshold inputs for `DAILY_OVERTIME`, `WEEKLY_OVERTIME`, and `MONTHLY_OVERTIME`
- selected-weekday multi-select for `DAY_OF_WEEK`
- manual holiday local-date list with add/remove and optional labels for `HOLIDAY`
- validation, loading, error, and saved states

API calls:

- `GET /api/v1/me/pay-policy`
- `PUT /api/v1/me/pay-policy`
- optional `GET /api/v1/me/pay-policy/versions`
- `GET /api/v1/me/company` for preview/reference settings

Rules:

- only FOREMAN uses this screen
- open this screen from Company Settings rather than treating it as a worker/admin or standalone payroll destination
- if no company exists, render `CreateCompanyScreen`
- saving creates a new immutable policy version in the backend
- show `Company.timeZone` as the source of day, week, and holiday boundaries
- use `MONDAY` as the recommended default week start unless backend returns a different value
- keep backend enum values and persisted policy model unchanged while presenting understandable labels: `ADD` is “Combine all premiums” and combines every matching percentage using the same base rate; `HIGHEST_ONLY` is “Use highest premium only” and applies only the largest matching percentage
- label `TIME_OF_DAY` as `Time of day`, not `Time off`, and explain that it applies during a configured local-time window which may cross midnight
- explain `DAILY_OVERTIME` as “Daily overtime”: premium work after the configured payable-hours threshold within one company-local calendar day
- explain `WEEKLY_OVERTIME` as “Weekly overtime”: premium work after the configured payable-hours threshold from the selected week start
- explain `MONTHLY_OVERTIME` as “Monthly overtime”: premium work after the configured payable-hours threshold in a company-local calendar month; it resets on the first day of each month, and 180 hours is only an example
- explain `DAY_OF_WEEK` as a premium on selected company-local weekdays
- explain `HOLIDAY` as a premium on dates the foreman adds manually; the app does not import legal/country holiday calendars
- do not hardcode Saturday, Sunday, night, overtime, holiday, country, or legal premium percentages
- disabled rules do not apply
- percentage values may include decimals, for example 37.5
- `premiumPercent` must be from 0.0000 to 1000.0000 inclusive with a maximum of 4 decimal places
- 0 is allowed for temporary/no-op enabled rules, but the UI may warn before save
- invalid percentages should be shown as field validation errors
- `TIME_OF_DAY` start and end cannot be equal and may cross midnight
- overtime thresholds are shown as understandable hours in the UI but converted to/from backend thresholdMinutes without changing the API contract
- `DAY_OF_WEEK` supports any weekday combination
- holidays are manual local dates; do not use country holiday calendars
- show backend 400 field validation errors next to the relevant control
- when Company.defaultWorkerHourlyRate exists, entering a percentage may show `Premium: +5.00 EUR/hour` and `Rate with this rule only: 25.00 EUR/hour` for base 20.00 and 25%, using the current Company.currencyLabel
- the preview is clearly labelled as an example using the company worker default. It does not promise that a rule applies to a real shift and does not combine stacking, evaluate overtime, segment work, or calculate salary, payroll, or payout totals
- do not use defaultForemanHourlyRate for this preview because foreman premium pay remains deferred
- if the company worker default or currency label is missing, hide the example
  and offer Open Company Settings. Never substitute a rate or label
- apart from this single-rule illustrative preview, mobile must not calculate premium pay, overtime, effective rates, or pay totals
- use positive thresholds in whole minutes after conversion from hours. Preserve
  the company's timezone for all local boundaries. Save creates a new current
  version for future shift starts and leaves earlier versions and frozen results
  intact. Reload fetches the policy and company settings and may replace the draft.
- preserve the coherent policy/settings pair, focus generation, freshness gate,
  queued loads and stale-response guards. Keep Save disabled while clean, busy
  or awaiting required refresh.

#### Pay Rules contextual help

Long explanations may move to contextual help under [Progressive Disclosure](UI_DESIGN_SYSTEM.md#progressive-disclosure).
For each existing explanation, record its source and corresponding visible hint
or specific help topic in the screen proposal. Check the mapping against the
current editor and the rules above before approval. Preserve all examples and
their meaning, including the following coverage.

| Control | Visible guidance | Help topic and examples |
| --- | --- | --- |
| Week starts on | First working day and company timezone | Weekly reset at the selected local day start, e.g. Monday. |
| Stacking | Both labels and the effect of the selection | ADD combines matching premiums on one base. HIGHEST_ONLY uses the largest. Retain the contrasting examples in `SPEC.md` §12.1. |
| Time of day | Local time format, distinct endpoints and midnight crossing | Night interval, e.g. 22:00–06:00. |
| Daily overtime | Positive threshold in hours | Payable time within one local day, e.g. after 8 hours. |
| Weekly overtime | Positive threshold in hours | Payable time from the chosen week start, e.g. after 40 hours. |
| Monthly overtime | Positive threshold in hours | Calendar month reset on the first day, e.g. 180 hours as an illustration only. |
| Day of week | Select local weekdays | Matching selected days, e.g. Sunday after a Saturday midnight crossing. |
| Holiday | Manual local date, format and optional label | Company dates only, e.g. 2026-12-25. No automatic holiday calendar. |
| Rule and percentage | Enabled state, range, precision, zero and single-rule example limits | Worker default and one percentage, e.g. 20.00 EUR/hour at 25%. Explain the illustrative rate and backend ownership. |
| Policy, Save and Reload | Current version, unsaved changes, save outcome and draft replacement warning | Version history, shift-start freeze and company-local boundaries. |

Keep field constraints, selection consequences, critical warnings, errors,
draft state, Save/Reload effects and the preview disclaimer visible. Opening
help must preserve the draft, field errors and focus lifecycle without a
reload or mutation. Verify accessible dismissal, system Back, focus return,
localized long text and scrolling with the keyboard open.

### CreateShiftScreen

Purpose:

- let a foreman create a new shift

Fields:

- location
- default break minutes
- default hourly rate
- foreman hourly rate

Actions:

- create shift

API calls:

- `POST /api/v1/shifts`
- refresh `GET /api/v1/me/managed-shifts/page?limit=20` after success

Rules:

- require a company before this screen is available
- do not show title input for the mobile MVP
- do not show planned start or planned end time inputs for the mobile MVP
- the backend generates the shift title from date/time and company name
- exact generated title locale/format can be refined during backend implementation
- load Company Settings before rendering defaults
- prefill default hourly rate from Company.defaultWorkerHourlyRate and foreman hourly rate from Company.defaultForemanHourlyRate when present
- either rate remains editable as a per-shift override
- for each rate, an omitted request property or explicit JSON `null` means no per-shift override and falls back to the matching company default; a numeric value, including `0`, is the per-shift override. The typed API client must not treat zero as missing
- a rate field may be omitted or sent as `null` when the matching company default exists; if neither the form nor company supplies it, block submission and explain which Company Setting or shift override is required. A stale request still receives the backend 400 field-validation error for the missing rate after fallback
- show Company.currencyLabel beside both rate inputs; if a migrated company has no label, route to Company Settings before shift creation. Do not infer a label from locale, ISO code, or an old amount
- if a stale submit receives the backend's 409 currency-label configuration conflict, return to Company Settings with its clear message; do not retry shift creation by silently assigning a label
- default break minutes is optional and defaults to 0 in the backend
- default break minutes cannot be negative when entered
- dynamic pause tracking is separate from create shift and is managed only after the shift becomes `ACTIVE`

### ForemanShiftDetailsScreen

Purpose:

- manage one foreman-created shift

Content:

- shift details
- company name
- join code
- status
- default break minutes
- default hourly rate for workers
- foreman hourly rate, visible only to the owner foreman
- actual start/end times when available
- pause state for all participants and the foreman's own personal pause
- attendance list
- lifecycle actions

Actions:

- approve joined worker
- start shift
- pause/resume self while active
- pause/resume everyone while active
- cancel shift before start
- close shift
- open summary for closed shifts

API calls:

- `GET /api/v1/shifts/{shiftId}`
- `GET /api/v1/shifts/{shiftId}/attendance`
- `POST /api/v1/shifts/{shiftId}/attendance/{attendanceId}/approve`
- `POST /api/v1/shifts/{shiftId}/start`
- `POST /api/v1/shifts/{shiftId}/cancel`
- `POST /api/v1/shifts/{shiftId}/pauses/me/start`
- `POST /api/v1/shifts/{shiftId}/pauses/me/end`
- `POST /api/v1/shifts/{shiftId}/pauses/all/start`
- `POST /api/v1/shifts/{shiftId}/pauses/all/end`
- `POST /api/v1/shifts/{shiftId}/close`
- `POST /api/v1/shifts/{shiftId}/discard`

Rules:

- approve is available only for `JOINED` attendance while the shift is `OPEN` or `ACTIVE`
- start is available only while the shift is `OPEN`
- cancel is available only while the shift is `OPEN`
- pause/resume is available only while the shift is `ACTIVE`
- foreman self pause affects only the owner foreman
- pause for all affects foreman and workers
- close is available only while the shift is `ACTIVE`
- summary is available only after the shift is `CLOSED`
- actualStartTime and actualEndTime are set by the backend
- do not calculate worker or foreman salary on the client
- do not decide whether a shift is shorter than 15 minutes on the client
- if close returns `SHORT_SHIFT_REQUIRES_DECISION`, show a foreman decision prompt
- if foreman chooses to save the short shift, call close again with `{ "saveShortShift": true }`
- if foreman chooses not to save the short shift, call `POST /api/v1/shifts/{shiftId}/discard`
- discarded shifts should show `DISCARDED` status, no summary action, and no payroll action
- late worker pay starts from backend `payableStartTime`/approval time, not the global shift start
- cancelled shifts should show CANCELLED status and no salary summary action
- use backend `pauseState` and attendance-level pause state; do not derive active pause state locally beyond rendering returned fields
- render a managed worker `payCalculation` only when the owner-FOREMAN attendance response returns it. Treat an omitted property as no returned breakdown; never infer, reconstruct, or calculate one. Render returned `UNAVAILABLE` snapshots with the neutral unavailable-breakdown state.

### ShiftSummaryScreen

Purpose:

- show final results for a closed foreman-managed shift

Content:

- total workers
- total worker salary
- worker premium pay totals when returned by the backend
- shift currency label beside worker and foreman monetary values
- worker rows with pause minutes, worked minutes, and calculated salary
- worker premium pay breakdown with base amount, premium amount, applied rules, effective premium percent, effective hourly rate, and segment amounts when returned by the backend
- private foreman salary fields for the owner foreman:
  foremanWorkedMinutes, foremanPauseMinutes, foremanHourlyRate, foremanSalary

API calls:

- `GET /api/v1/shifts/{shiftId}/summary`

Rules:

- show a clear message if the shift is not closed yet
- do not recalculate worker salary, foreman salary, premium pay, or pay breakdown totals on the client
- worker rows are based only on approved worker attendance
- backend salary subtracts backend-tracked dynamic pause minutes first, then static break minutes from earliest remaining payable worker time
- premium breakdown is read-only backend output and applies only to worker attendance in the initial implementation
- worker base/premium totals and segment money fields are scale-8 audit components; total worker salary is the sum of backend currency-settlement calculatedSalary values and can differ by a rounding delta
- for a legacy worker without a payCalculation, show the backend final salary and returned fallback totals without fabricating a detailed breakdown; base equals calculatedSalary and premium is 0
- for `snapshotStatus: "UNAVAILABLE"`, show a neutral unavailable-breakdown state rather than an empty applied-rules state, and never recalculate amounts
- do not show foreman salary fields to workers
- ADMIN users are not a mobile MVP target and should not receive foreman salary fields through REST/mobile API

### ForemanPayrollRequestsScreen

Purpose:

- let a foreman review and approve worker payout requests

Content:

- company name
- pending payout request list
- worker name
- selected shifts/days per request
- raw payable minutes with hours/minutes formatting
- backend-calculated whole-number payout amount
- persisted payout-request currency label beside monetary values
- current request cards keep returned audit-component totals and calculated
  salary hidden; request base/premium totals remain scale-8 audit values distinct
  from currency-settlement calculated salary and payout totals
- requestedAt, approvedAt, and paidAt when present
- status badges for `PENDING` and `APPROVED`

Actions:

- filter by pending or approved requests
- approve a pending payout request
- refresh request list

API calls:

- `GET /api/v1/me/managed-payout-requests`
- `POST /api/v1/me/managed-payout-requests/{requestId}/approve`

Rules:

- only FOREMAN uses this screen
- if no company exists, render `CreateCompanyScreen`
- default list should focus on `PENDING` requests
- foreman sees only requests for their company and shifts they created
- approve is available only for `PENDING` requests
- after approve, refresh the managed payout request list
- show backend conflict errors when a request was already approved or an attendance is no longer payment requested
- do not show another foreman's private salary fields
- do not calculate salary, rounded payable minutes, or payout amount on the client
- do not calculate premium pay, overtime, effective rates, or pay breakdown totals on the client
- rounded payable minutes are backend audit/display fields and must not be used by mobile to rescale premium-aware salary
- mobile must not derive payout totals locally
- no payout-request-detail route or action exists. Preserve the current inline
  card flow. If already-returned detailed content is later included on this
  existing screen, it may expand inline only; a separate destination requires a
  future canonical information-architecture and API decision
- show stored calculatedSalary/final payoutAmount for normal money display. If
  inline expanded content exposes scale-8 base/premium audit components, format
  each returned value only; do not independently round, sum, or reconcile it to
  currency totals
- for legacy payout items without a payCalculation, use backend-returned calculatedSalary/payout values and fallback totals only; do not synthesize a breakdown or recalculate the payout basis
- do not show exact calculated amount or rounded payable minutes on payout
  request cards in the current flow; any future inline audit presentation first
  requires a canonical docs update
- keep payroll cards focused on raw payable time, final payout amount, status, and selected days/items
- compact payroll cards remain compact; adding currencyLabel means appending the returned text to existing amounts, not exposing hidden audit/rate fields
- do not add a base-rate field to payroll cards. The existing payroll DTO `hourlyRate` remains available only where the existing detailed contract already exposes it; the Company worker base rate mentioned by Pay Rules is preview reference data, not a new payroll-card field

## 6. Shared States

### Loading

Use loading states when:

- restoring a session
- submitting login/register forms
- loading dashboards
- creating or joining a company
- joining a shift
- creating, starting, pausing, resuming, cancelling, closing, or approving a shift

### Empty

Use empty states when:

- worker has no joined shifts
- worker has not joined a company
- foreman has not created a company
- foreman has no managed shifts
- attendance list has no joined workers
- worker has no payable attendance records
- worker has no payout requests
- foreman has no pending payout requests

Each empty state should include one clear next action when an action is available.
Loading, empty, error, and retry presentation uses the same branded shell,
surface language, section hierarchy, and shared `Feedback`/`EmptyState`
patterns as populated screens; it must not look like a legacy utility view.

### Error

Show backend error messages when they are safe and useful, for example validation,
duplicate email, invalid credentials, duplicate join, forbidden, or shift state
conflicts. For payroll, show conflicts for already requested or already paid
attendance and stale approve attempts. For pay policies, show field-level
validation for invalid percentages, time ranges, overtime thresholds, weekdays,
and holiday dates.

Use a generic fallback for network failures.

### Success

Show success feedback for:

- registration
- login
- shift join
- shift creation
- company creation
- company settings save
- own-name save
- verified own-email change after replacement-session storage succeeds
- own-password save after replacement-session storage succeeds
- company join
- attendance approval
- shift start
- shift pause/resume
- shift cancel
- shift close
- payout request creation
- payout request approval
- pay policy save

### Redesign state acceptance by target screen

| Screen | Required state coverage before visual acceptance |
| --- | --- |
| Login | Initial/content, local field errors, invalid credentials/backend error, network error, submitting/disabled, keyboard, retained input, visible Forgot password navigation, long text, font scale 1.5, narrow viewport, and approved hero crop. |
| Forgot password | Both roles; email validity, conditional 202 copy, unknown/ineligible-address privacy, request/resend cooldown and `Retry-After`, wrong/fifth/expired/reused code, password validation, network ambiguity, 204 return to Login without session, Back and secret clearing, keyboard, narrow viewport, and font scale 1.5. |
| Register | Initial/content, role selection, local/backend validation, duplicate email, submitting/disabled, keyboard, long text, font scale 1.5, and narrow viewport. |
| Restore Session | Loading with real protected-session restore; invalid/expired-session transition; deletion and forced-login handling for a legacy AsyncStorage-only token; removal of a duplicate legacy copy; protected-storage unavailable/read/write failure with no fallback; long text/font scale; and narrow viewport where applicable. |
| Unsupported Role | Real unsupported role, existing recovery/logout action and busy/error behavior where applicable, long text/font scale, and narrow viewport. |
| Join Company | Initial/content, validation, unknown code, submitting/disabled, success transition, visible Settings/open/return with retained input, keyboard, long text/font scale, and narrow viewport. |
| Create Company | Initial/content, optional/default-rate variants, validation/server error, submitting/disabled, success, visible Settings/open/return with retained input and no Company Settings link, keyboard, long Unicode text, font scale 1.5, and narrow viewport. |
| Worker dashboard | Independent summary/history loading, retry, refresh, stale responses, empty week, mixed and unknown currencies, incomplete metrics, paid transition, reduced motion and rapid reversal, no company gate, no shifts, error/retry, OPEN/ACTIVE, cancelled/discarded, waiting/approved attendance, payment and pause states, missing values and real zero, long returned text, font scale 1.5, and narrow viewport. |
| Join Shift | Initial/content, validation, duplicate/unknown/forbidden/lifecycle errors, submitting/disabled, success, keyboard, long text/font scale, and narrow viewport. |
| WORKER Shifts | `/api/v1/me/shifts/page`, first 20, Load more/terminal page/continuation retry, empty/join action, cancelled/discarded non-payable rows, pending/null fields, legacy null currency, inline returned details, visible Full view, long text/font scale, and narrow viewport. This destination has its own code/device/user acceptance before bottom-shell acceptance. |
| Worker payroll | Initial load, no payable work, no requests, preview loading/error/stale result, empty/mixed/null-label selection disable, create conflict/success, refreshed history, long real data, font scale 1.5, and narrow viewport. |
| Worker shift details | Initial/content, returned status combinations, pause mutation busy/error/success, closed breakdown complete/unavailable/absent, nullable data, long text/font scale, and narrow viewport. |
| Foreman dashboard | Initial load, refresh with content retained, no company gate, no managed shifts, error/retry, active status within backend order, all canonical shift statuses, long returned text, font scale 1.5, and narrow viewport. |
| Bottom shell | For Milestone 8.1 accept WORKER Shifts, FOREMAN Shifts and empty More separately before shell acceptance. Verify both roles, selected state, safe area, long labels, font scale 1.5, narrow viewport and native-stack Back. For Design in Code test WORKER Settings from every tab, touch outline clearing, keyboard/TalkBack focus return and onboarding draft retention. |
| Empty More | Both roles in the original Milestone 8.1 shell. Retain for FOREMAN in the new design. Check selected state, empty content, safe area, back/tab restoration, font scale 1.5 and narrow viewport. |
| Own Settings | Both roles before and after company onboarding; exact opener return; name/email/password areas; applicable timezone; start/confirm/resend/cancel email states; code and absolute expiry; fifth-attempt terminal 409 without Retry-After; temporary rate limits; uniqueness and credential errors; password validation; `CREDENTIAL_VERSION_CONFLICT`/`SESSION_REVOKED` reconciliation; protected replacement-session storage success/failure with no AsyncStorage fallback; duplicate-save prevention; refreshed identity; secret clearing; keyboard; font scale 1.5; and narrow viewport. |
| Foreman Shifts | `/api/v1/me/managed-shifts/page`, first 20, Load more/terminal page/continuation retry, backend ordering, empty/error/refresh, all real statuses, expandable returned details, and visible Full view to foreman shift details. This destination has its own code/device/user acceptance before bottom-shell acceptance. |
| Create Shift | Blocking settings load, defaults/overrides including zero, missing-rate/null-label routing, validation/server error, submitting/disabled, keyboard, long text/font scale, and narrow viewport. |
| Foreman shift details | Initial/content, attendance empty/data/error, approval and lifecycle mutations disabled/busy/error/success, short-shift decision, pause states, all real statuses, breakdown variants, long text/font scale, and narrow viewport. |
| Shift Summary | Loading, not-closed/error/retry, empty/single/many workers, legacy and COMPLETE/UNAVAILABLE breakdowns, nullable label, long values/text, font scale 1.5, and narrow viewport. |
| Foreman payroll requests | Initial load, empty PENDING and APPROVED filters, refresh, approval loading/success, stale conflict, real `approvedAt` and `paidAt`, legacy null label, long text/font scale, and narrow viewport. |
| Company Settings | Blocking load, failed initial load/retry, migrated null label, route notice, dirty form, field/server error, saving/disabled, saved state, Pay Rules transition, keyboard, long Unicode/font scale, and narrow viewport. |
| Pay Rules | Blocking coherent-pair load, background refresh, required refresh/failure/retry, save loading/success/field error, focus/unmount/stale responses, empty/all rule editors, queued refresh, keyboard, long text/font scale, narrow viewport and contextual help when used. |

The state coverage above must use real typed fixtures or API data and real
returned statuses where the screen is network-backed. Screenshot mock values do
not replace behavior tests.

## 7. Visual direction and acceptance

Follow [UI_DESIGN_SYSTEM.md](UI_DESIGN_SYSTEM.md) for A3 Soft Teal, the
historical reference, production composition and approved screen variants.
Use Evour branding. Keep Company Settings under foreman Settings and
company timezone in Settings. Preserve all role and data boundaries.

### Accessibility and responsive acceptance

- Support narrow phones, safe-area insets, reachable scrolling, Android/iOS
  keyboard behavior, and portrait plus practical landscape layouts.
- Support increased system font sizes without clipping critical copy, amounts,
  errors, controls, or badges. Long person, company, location, currency, and
  rule names wrap instead of disappearing behind one-line truncation.
- All actions expose accessible name, role, disabled/selected/busy state, and at
  least a 44 × 44 dp touch target. Color never carries status alone.
- Keep tab names readable without breaking words. Preserve system Back,
  focus return and accessible dismissal for contextual help.
- Verify WCAG AA contrast for normal/large text, graphics, badges, focus, and
  disabled states.
- Preserve meaningful screen-reader order and announce important error/success
  feedback.

### Per-screen review gate

For the new cycle, use [Design in Code](TASKS.md#design-in-code) and
[Design Fidelity Review](UI_DESIGN_SYSTEM.md#design-fidelity-review). Compare
the prototype with its reference, then the integrated screen with the approved
prototype. The owner approves each separately. For production, apply the
[screen acceptance gate](UI_DESIGN_SYSTEM.md#production-screen-acceptance)
to all relevant states in §6, including independent read-only review,
correction and repeat review until `NO FINDINGS`, native Android evidence and
owner approval. Record iOS availability separately. Only the owner commits
and pushes the approved integration.

## 8. Out Of Scope For Mobile MVP

- offline sync
- push notifications
- biometric unlock
- refresh-token or long-lived session
- GPS tracking
- QR code scanning
- PDF export
- admin screens
- tax calculations
- payment processing
- accounting integrations
- chat or messaging
- country-specific legal premium defaults
- country-specific holiday calendars

## 9. Pause UX Contract

Pause is implemented in the backend for active shifts.

Mobile should implement:

- worker self pause during an active joined shift
- foreman self pause during an active owned shift
- foreman all-participant pause during an active owned shift
- backend-provided `pauseState` in shift, managed-shift, attendance, and worker-history DTOs
- backend-provided `pauseMinutes`/`foremanPauseMinutes` after close

Mobile must not calculate pause-adjusted salary. It should display backend persisted `payableStartTime`, `workedMinutes`, `pauseMinutes`, `foremanPauseMinutes`, and salary fields after close. All-participant pauses that began before a late worker's payable start are already clipped by the backend for that worker.

## 10. Implementation Notes

- Use React Native, Expo, and TypeScript.
- Keep API calls in `src/api/`.
- Keep screen components focused on UI state and user interaction.
- Store auth/session state through a storage abstraction.
- Keep token expiration handling; do not assume tokens never expire.
- Restore sessions through `GET /api/v1/users/me`.
- Do not hardcode backend URLs inside screens.
- REST API is the source of truth.
- Do not calculate salary on the client.
- Do not calculate premium pay, overtime, rule matches, effective rates, or pay
  breakdown totals on the client.
- Do not calculate rounded payroll minutes or payout amounts on the client.
- The mobile app should consume persisted `workedMinutes` and
  `calculatedSalary` values returned by the backend.
- The mobile app should consume backend `payCalculation` breakdowns as
  read-only display data after close.
- The mobile app may format backend seconds/exact-minute audit fields as
  simplified hours/minutes, but must not use display minutes to calculate
  premium amounts.
- The mobile app should consume payroll `paymentStatus`,
  raw payable time, and `payoutAmount` values returned by the backend for card
  display.
- The mobile app must not show `payoutRoundedMinutes` or exact calculated amount
  on payout request cards in the current flow. Any future inline audit
  presentation first requires a canonical docs update.
- For late workers, the mobile app should treat backend `payableStartTime` as the worker's effective salary start.
- The mobile app should consume backend `pauseState`, `pauseMinutes`, and
  `foremanPauseMinutes` rather than deriving pause totals locally.
- If an API endpoint is missing or unclear, update `docs/API.md` before building
  against assumptions.
