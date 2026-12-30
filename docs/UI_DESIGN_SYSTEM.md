# ShiftPay Mobile UI Design System

Version: 2.3 · 30 December 2026

This document is the canonical visual and interaction specification for the
Evour React Native / Expo application. Product behavior remains defined by
`SPEC.md`, HTTP contracts by `API.md`, mobile flows by `MOBILE_UX.md`, and the
implementation sequence by `TASKS.md`.

- **Visual direction.** [A3 Soft Teal](Evour_%20м’який%20смарагдовий%20і%20бірюзовий%20інтерфейси.png)
  (right panel) is approved for Evour. Use its soft teal header, light
  action and list surfaces, compact rows and pastel status labels as a guide.
  [DesignExample.png](DesignExample.png) is the historical ShiftPay reference
  for the compact profile, photographic Login, semantic icons, pastel statuses
  and compact navigation.
- **Proposed variant.** Under [Design in Code](DOCS_POLICY.md#design-in-code),
  Designer may explore a different hierarchy and layout within the assigned
  experiment. Keep the screen's actions, roles, data limits and behavior.
- **Approved screen reference.** The owner selects a specific prototype variant,
  revision, scenarios and accepted adaptations. Record these with the evidence
  in the screen specification. Until independent review and integration of
  that decision, the current production composition in §8 and `SPEC.md` §4.5
  applies in full. A visual direction alone grants no screen approval.

Images supply no routes, permissions, status meanings, calculations, legal
copy or product data. The second FOREMAN tile is `My shift history`; Company
Settings remains under Settings. Show company timezone in Settings.

## 1. Scope and invariants

The visual system covers the complete mobile MVP. Own Settings has a separate
API contract. Follow [DOCS_POLICY.md](DOCS_POLICY.md) for changes. Visual
changes do not independently alter other backend APIs, authorization, role
permissions, pay or payout calculations, persistence, or business rules.
Existing contexts, lifecycle actions, error handling, concurrency protections,
accessibility behavior, and already-correct functional work remain the
foundation and may be visually evolved rather than discarded.

A migration is not accepted when it only applies new colors, fonts, spacing,
or radii to an old layout while retaining the previous composition and
information hierarchy without a documented, screen-specific reason. Each
screen must receive a visibly redesigned hierarchy, surface structure, action
placement, and state presentation appropriate to its real content and actions.

The redesign must preserve these invariants:

- shift, attendance, attendance-payment, payout-request, calculation-snapshot,
  and pause state are separate dimensions;
- a `CLOSED` shift is not necessarily paid, attendance `APPROVED` is not paid,
  and payout-request `APPROVED` must not be relabelled as `PAID`;
- missing money, durations, timestamps, or labels are unavailable or pending
  according to field semantics, never numeric zero; a real backend zero remains
  zero;
- `currencyLabel` is opaque persisted display text, not an ISO-4217 code and
  not permission to convert, normalize, infer, or historically relabel money;
- all payable results and totals are backend-owned. The already-approved,
  single-rule Pay Rules example is the only client-side monetary illustration;
- saving Pay Rules creates a new immutable current version. Shift start freezes
  the then-current policy for calculation, and historical results do not change;
- the UI must not claim a per-shift policy version where the current DTO does
  not provide one.

The references do not by themselves add Terms/Privacy routes, QR scanning,
an independent hamburger destination, legal screens, mock worker counts,
fabricated pay values, or any other absent feature. Bottom tabs and own
Settings are separately specified in the canonical mobile UX; the existing
FOREMAN-only Company Settings route remains nested under foreman Settings.
The Login hero has its own visual approval gate in §8.

## 2. Product direction

Evour should feel calm, reliable, modern, and quick to scan during a shift.
The current production baseline uses a light cool canvas, dark slate type,
teal/emerald accents, rounded elevated or bordered surfaces and restrained
semantic status colors. Put the current task and its result first. Keep audit
detail and policy configuration in their existing dedicated views.

Use `Evour` as the mobile app name for both roles. Update `expo.name` in
`mobile/app.json`, visible copy, localized strings, accessible names and
hints throughout the app. Check Login, Register, Forgot password, email
verification, session restore, unsupported role, both company gates, both
dashboards, Payroll, Settings, Pay Rules and remaining screens and states.
Keep repository names, technical identifiers, Expo slug and API contracts.

The approved logo placement is the WORKER Dashboard header. Use the Evour
mark beside the visible name. Hide the decorative mark from screen readers
and announce the name once. Use Evour text in other existing brand slots.
The Login photograph retains its separate approval gate.

Design principles:

1. Establish a clear hierarchy of large screen titles, section titles, card
   titles, values, and supporting text; do not rely on font weight alone.
2. Prefer layered cards and grouped surfaces over plain content stacks. Use
   consistent section headers and compact icon-supported metadata to make real
   returned data easy to scan.
3. Use one clear primary action per screen or section, supported by visually
   distinct secondary and tertiary actions. Keep destructive actions separate
   and preserve existing confirmation behavior.
4. Keep dashboard destinations reachable, and group
   related form/settings controls into explained sections.
5. Use the same semantic component for the same job throughout the app, but
   create a shared primitive only when the pattern genuinely repeats.
6. Keep number and unit together and allow both to wrap without clipping.
7. Keep policy consequences beside controls. Use contextual help for longer
   explanations of stacking, timezone, thresholds and immutable versions.
8. Keep identity, role, and company context visible where relevant while
   sharing tokens and components.
9. Use deliberate whitespace and subtle depth/surface separation; avoid both
   dense undifferentiated stacks and large accidental empty zones.
10. Design for long names, localization, narrow phones, safe areas, keyboard
    display, responsive wrapping, and a system font scale of at least 1.5.

## 3. Foundations

The existing tokens remain the implementation baseline. PNG pixels do not
set final colors, dimensions, typography or other tokens. For A3, map each
semantic role to its token, component, states and checks. Start locally with
header background and text, system bar icons, primary action, list surface,
dividers, statuses and help. Check contrast across dark/light transitions
and affected screens before proposing shared changes. Approve exact values
with the theme and assess font, navigation and dependency changes separately.

### 3.1 Color tokens

Use semantic aliases through the theme module. New screen code must not contain
raw color literals.

| Token | Initial value | Use |
| --- | --- | --- |
| `brand.primary` | `#0F766E` | Primary action, link, selected control |
| `brand.pressed` | `#115E59` | Pressed primary state |
| `brand.tint` | `#CCFBF1` | Selected or emphasized subtle surface |
| `canvas` | `#F8FAFC` | App background |
| `surface` | `#FFFFFF` | Card and input background |
| `surface.subtle` | `#F1F5F9` | Secondary action and nested row |
| `ink.primary` | `#0F172A` | Heading and primary value |
| `ink.secondary` | `#475569` | Supporting copy |
| `ink.muted` | `#64748B` | Hint and metadata |
| `border` | `#CBD5E1` | Outline and divider |
| `focus` | `#0F766E` | Visible focus indication |
| `success.fg/bg` | `#166534` / `#DCFCE7` | Successful outcome |
| `warning.fg/bg` | `#92400E` / `#FEF3C7` | Pending/attention state |
| `danger.fg/bg` | `#B91C1C` / `#FEE2E2` | Destructive action or error |
| `info.fg/bg` | `#075985` / `#E0F2FE` | Informational/current state |

Status color is supplementary. Every status has visible text and, when several
dimensions appear together, a context label or unambiguous copy.

### 3.2 Typography

Use platform system fonts and OS font scaling. Values are density-independent
React Native sizes, not screenshot pixels.

| Role | Size / line height | Weight | Use |
| --- | --- | --- | --- |
| Display | 32 / 38 | 700 | Key timer or amount |
| Screen title | 24 / 30 | 700 | Screen heading |
| Section title | 18 / 24 | 700 | Section heading |
| Card title | 16 / 22 | 600 | Record heading |
| Body | 16 / 24 | 400 | Main copy and form value |
| Label | 14 / 20 | 600 | Field/control label |
| Supporting | 14 / 20 | 400 | Description and metadata |
| Caption | 12 / 16 | 500 | Compact optional metadata |

Use tabular numerals for timers and money where supported. Buttons, fields,
cards, and badges grow vertically and wrap at larger font scales. Critical
labels, errors, amounts, and actions must not be ellipsized.

### 3.3 Spacing, dimensions, and elevation

| Token | Value | Use |
| --- | ---: | --- |
| `space.1/2/3/4/6/8` | 4 / 8 / 12 / 16 / 24 / 32 | Standard spacing scale |
| `inset.screen` | 20 | Phone horizontal content inset |
| `gap.section` | 24 | Content-group separation |
| `padding.card` | 16 | Card content |
| `height.control.min` | 48 | Button and field minimum |
| `target.min` | 44 x 44 | Minimum actionable target |
| `radius.sm/md/lg` | 8 / 12 / 16 | Compact control, input, card |
| `border.default` | 1 | Surface delineation |

Use borders, tonal background separation, and restrained platform-adjusted
shadows to create the reference-like layered depth. Elevation must remain
subtle and consistent rather than becoming decoration. Screen content respects
safe area, keyboard, scroll reachability, and existing navigation insets.

### 3.4 Iconography

Use one consistent production icon system across mobile. Semantic icons may
support fields, real navigation actions, metadata, status context, dashboard
tiles, and settings groups.

- Do not use Unicode emoji as production icons.
- Icon-only interactive controls require an accessible label, correct role and
  state, and at least the 44 x 44 minimum touch target.
- Decorative icons and the decorative Login hero are hidden from accessibility
  services.
- An icon supplements but never replaces important visible action text, status
  copy, or an essential value.
- Icon use follows existing product scope. An icon visible in the reference
  does not authorize a route, action, status, or data field.
- Use consistent size, optical weight, alignment, and semantic color through a
  shared icon wrapper or equivalent foundation instead of per-screen glyphs.
- On a green primary action tile, use a white icon and white label with
  sufficient contrast. Secondary tile and metadata icons use semantic teal or
  slate tokens; do not select arbitrary raw icon colors per screen.

## 4. Shared component contracts

The implementation should evolve current components before introducing
parallel abstractions:

| Semantic role | Repository starting point | Required contract |
| --- | --- | --- |
| `AppScreen` | evolve `Screen` | Safe area, canvas, scroll/non-scroll, keyboard avoidance, reachable final action, configurable insets. |
| `ScreenHeader` | new shared component | Role/context eyebrow, wrapping title, optional subtitle, back and named action; both company gates and FOREMAN Dashboard expose a separate visible Settings button. WORKER uses the bottom action. |
| `AppIcon` | shared icon wrapper | One icon family, semantic size/color, decorative-hidden support, labelled icon-only controls, no emoji. |
| `Button` | evolve `Button` | Primary, secondary, text, destructive; loading, disabled, pressed, accessible state, stable label and minimum target. Show a contrasting keyboard focus outline without layout shift, clear it on blur and keep loading indicators opaque. |
| `TextField` | evolve `FormField` | Persistent label, hint, field error, keyboard type, focus and optional trailing action; preserve input after rejection. |
| `Card` | new primitive | Surface, border, radius, padding and optional press state; nested surface remains distinguishable. |
| `SectionHeader` | new shared component where repeated | Wrapping section title, optional supporting text, and optional real named action such as View all. |
| `ActionTile` | new dashboard primitive | FOREMAN Dashboard uses a near-square three-across group, icon, wrapping destination label, pressed/disabled state; green primary tile and semantic secondary icon colors. |
| `IdentityHeader` / `CompanySummary` | shared pattern where repeated | Real user/role identity and returned company context without fabricated metrics. |
| `StatusBadge` | evolve `StatusBadge` | Domain-specific visible copy plus semantic tone; wraps and never relies on color alone. |
| `Metric` | new component | Label, value, unit, explanation, pending and unavailable variants. |
| `ShiftCard` | converge `ManagedShiftCard` and `WorkerShiftCard` | Shared shell with role-specific data; separate status dimensions; show duration/amount only when returned; accessible chevron expands inline returned details while a separate visible `Full view` action opens the existing detail screen. |
| `RequestCard` | evolve `PayoutRequestCard` | Worker/company, request status, selected work, raw time, final payout and returned timestamps; compact-card field limits remain. |
| `SegmentedControl` | evolve existing component | Accessible selected/disabled states; wrapping or scrolling labels at large text/narrow widths. |
| `SettingGroup` | new component | Heading, explanation, controls, dirty/saving/saved/error feedback. |
| `InfoButton` | contextual help | Named topic-specific action using AppIcon, with an accessible label and a 44 × 44 dp target. |
| `InfoBottomSheet` | contextual help | Localized, scrollable modal with an accessible heading, close action and focus restoration. |
| `EmptyState` | split from `StateMessage` | Specific title, explanation, and one available next action. |
| `Feedback` | evolve/split `StateMessage` | Loading, inline/screen error, retry, warning, and success; announce important updates accessibly. |

`DetailRow`, `PayCalculationBreakdown`, `PayPolicyRuleEditor`, and the current
context/API abstractions remain valid specialized building blocks. Presentation
components display typed state; they do not fetch directly or reimplement
domain validation/calculation. Identity/company summaries, section headers,
metrics, action tiles, and redesigned cards should be shared only where their
content and interaction contract actually repeats.

### Progressive Disclosure

Keep the current task, input constraints, consequences, warnings, errors and
draft state visible. An `InfoButton` may open an `InfoBottomSheet` for optional
detail. Use the same presentation components in the app and Design System
Playground. Allow long localized text to wrap and scroll within safe areas
with large fonts and the keyboard present. Move screen-reader focus into
the sheet, contain it there and return it to the trigger on close. Provide
a named close button and support system Back. Opening or closing help must
preserve the edited form, validation and scroll position without triggering
Reload, Save or any data change. See [Pay Rules](MOBILE_UX.md#foremanpayrulesscreen).

## 5. Navigation map: current structure and role shell

Preserve React Navigation native stacks and bottom tabs, including auth,
company gates and detail transitions.

| Context | Route and nesting contract |
| --- | --- |
| Session gate | `RestoreSessionScreen` while the stored session is resolved; it is not a new stack destination. |
| Unauthenticated | `Login`, `Register`, registration email verification, and `ForgotPassword` email/code steps with visible Back to Login; verification and password reset create no session |
| WORKER without company | role gate renders `JoinCompany` before the worker stack and exposes Settings; close/back from Settings returns to `JoinCompany` |
| WORKER | Bottom `Dashboard` (`WorkerDashboard`), `Shifts` (full `MyShiftHistory`), `Payroll` (`WorkerPayroll`), `Settings` action opens stack `OwnSettings` above the active tab; stack details `JoinShift` and `WorkerShiftDetails` |
| FOREMAN without company | role gate renders `CreateCompany` before the foreman stack and exposes Settings; close/back from Settings returns to `CreateCompany` |
| FOREMAN | Bottom `Dashboard` (`ForemanDashboard`), `Shifts` (full managed shifts), `Payroll` (`ForemanPayrollRequests`), empty `More`; separate visible Settings button; stack details `CreateShift`, `ForemanShiftDetails`, `ShiftSummary`, `ForemanCompanySettings` -> `ForemanPayRules` |
| ADMIN/unsupported role | no mobile MVP flow; render `UnsupportedRoleScreen`, which is not a new product route |

Each role has four bottom controls. WORKER Dashboard and Shifts use
`GET /api/v1/me/shifts/page` with `limit=5` and `limit=20` respectively;
FOREMAN Dashboard and Shifts use `GET /api/v1/me/managed-shifts/page` with the
same limits. Each full Shifts view appends older pages only through visible
`Load more`. The endpoints without `/page` remain unchanged JSON arrays solely
for the installed mobile during the backend-first compatibility interval and
are not used by the new dashboards or Shifts flows. Payroll uses the existing role-specific screen.
FOREMAN More is selectable with an empty content area and no message or feature.
WORKER Settings replaces More. Keep the active tab selected. Clear the
outline after touch and restore keyboard or TalkBack focus to Settings on
Back. Both company gates retain a visible Settings button. Both roles edit
only their own name, email, and password. FOREMAN reaches Company Settings
with Pay Rules nested there only after company creation. The hamburger mark in the image does
not specify an independent destination.

Nested screens provide a visible, named Back control and preserve Android
hardware-back behavior. `Create shift` and `Join shift` remain prominent
dashboard actions. Company Settings remains FOREMAN-only and Pay Rules remains
nested inside it. Visual headers may follow the reference composition, but they
show only specified actions for the current screen and role.

## 6. Status and copy dictionary

These are separate UI dimensions. Components may use title case while typed API
values remain unchanged.

| Dimension / API value | Approved UI copy | Tone |
| --- | --- | --- |
| Shift `OPEN` | Open | info |
| Shift `ACTIVE` | Active | success |
| Shift `CLOSED` | Closed | neutral |
| Shift `CANCELLED` | Cancelled | danger |
| Shift `DISCARDED` | Discarded | warning |
| Attendance `JOINED` | Waiting for approval | info |
| Attendance `APPROVED` | Attendance approved | success |
| Attendance `REJECTED` | Attendance rejected | danger |
| Attendance `CANCELLED` | Attendance cancelled | neutral |
| Payment `UNPAID` | Unpaid | warning |
| Payment `PAYMENT_REQUESTED` | Payment requested | info |
| Payment `PAID` | Paid | success |
| Payout request `PENDING` | Pending approval | warning |
| Payout request `APPROVED` | Approved | success |
| PayCalculation `COMPLETE` | Breakdown available | neutral |
| PayCalculation `UNAVAILABLE` | Breakdown unavailable | warning |
| Personal pause active | Personal pause active | warning |
| All-participant pause active | Crew pause active | warning |

`CREATED` exists defensively in the current mobile `ShiftStatus` TypeScript
union, but it is not a canonical API ShiftStatus and must not be advertised as a
returned product state or assigned product copy. An inactive pause does not need
a status badge; when both returned pause flags are active, keep personal and
crew pause meaning explicit instead of collapsing either into shift status.
When returned, `approvedAt`, `paidAt`, and attendance payment status are
displayed as their own facts; payout approval must not be used as a generic Paid
badge. `CLOSED`, attendance `APPROVED`, and payout-request `APPROVED` therefore
never imply attendance payment `PAID`.

## 7. Formatting contracts

### 7.1 Money and nullable values

- Format a numeric amount with the device locale as a decimal, not with a
  locale currency formatter. Append the exact persisted non-null
  `currencyLabel`: `<locale-formatted amount> <currencyLabel>`.
- Currency-settlement fields whose API contract is scale 2, including
  `calculatedSalary`, summary salary, foreman salary, hourly rates, and
  `exactCalculatedAmount`, use an explicit two-fraction-digit presentation.
  Whole-number `payoutAmount` uses zero fraction digits. These rules format the
  returned value only; they do not round one returned field into another.
- All API-defined scale-8 audit amount occurrences use one formatting rule.
  This includes PayCalculation/PaySegment `totalBaseAmount`,
  `totalPremiumAmount`, `totalAmount`, `baseAmount`, and `premiumAmount`, plus
  summary, payable-attendance, payout-preview, payout-request, and payout-item
  `totalBaseAmount` and `totalPremiumAmount` fields. Format each directly
  returned field with an explicitly configured maximum of eight fraction digits
  and enough digits to retain its material precision; never use
  `Intl.NumberFormat` defaults, the scale-2 settlement formatter, or a locally
  summed/recomputed/reconciled value. Trailing-zero display may be compacted,
  but the UI must not imply that audit components equal the separately returned
  settlement salary when a rounding delta exists.
- Do not inspect the label to choose prefix/suffix, decimals, symbol, or
  conversion. The reference image's `€` prefix is not normative.
- When the amount exists but its historical label is null, show the returned
  numeric amount with a neutral `currency unavailable` annotation. Never use the
  current company label as a replacement.
- When an amount itself is null, show field-specific copy such as `Salary
  pending` or `Amount unavailable`; do not render `0`.
- Preserve backend numeric zero as zero. The same rule applies to duration and
  count fields.
- Compact payout cards retain only already-approved fields: raw payable time,
  final `payoutAmount`, request/payment status, and selected work summary. A
  label beside those amounts does not authorize extra audit/rate fields.

### 7.2 Locale, dates, and timezone

- Use the device locale for date/number language and ordering.
- Use `Company.timeZone` for company-domain date/time display when available.
  Pay Rules uses the returned `PayPolicy.timeZone`; Company Settings uses its
  returned timezone. Other current-company screens may use
  `user.company.timeZone` when the record belongs to that company.
- When a view has no applicable timezone in its response or authenticated
  company context, including a historical record that cannot be safely tied to
  that current context, fall back explicitly to the device timezone for
  display. The UI does not need to add a synthetic timezone label unless the
  view already labels timezone; this is a presentation limitation, not
  authority for pay-policy boundaries.
- Never derive day/week/holiday or payroll calculation semantics from the
  device timezone. Backend persisted instants and calculations remain
  authoritative.
- Use absolute date/time for auditable shift and payout events. Relative copy
  may supplement, never replace, an important persisted timestamp.

## 8. Screen requirements

Every network screen has a first-load state, content/empty state, recoverable
error with retry where safe, mutation-disabled state, and success or conflict
feedback appropriate to its current behavior. A visual redesign must preserve
existing stale-response, focus/unmount, selection-preview, and save/load
coordination instead of replacing it with static mock layouts.

Known coordination invariants include the Company Settings load sequence and
focus/unmount guard; Create Shift's settings-load sequence plus user-edited-rate
guards; Worker Payroll's single-mutation lock, selection-bound latest preview,
and refresh recovery; and Pay Rules' coherent policy/settings pair, focus
generation, required-freshness state, queued load, and stale-callback
suppression. Header or shared-component work that touches these screens must not
weaken those owners even when the screen itself is not the current migration
target.

### Full mobile scope and composition contract

The production specification covers every current mobile MVP screen or gate
listed below. Route names are shown where the component is registered in a
native stack; `RestoreSessionScreen`, `UnsupportedRoleScreen`,
`JoinCompanyScreen`, and `CreateCompanyScreen` are current conditional gates,
not authorization for new routes. These compositions apply to production.
Within a scoped experiment, follow the proposed variant and preserve the
functional invariants in `MOBILE_UX.md`.

| Screen/component (route where applicable) | Current production composition |
| --- | --- |
| `LoginScreen` (`Login`) | Compact Evour brand area; large `Welcome back` title and product sentence; separately approved construction hero; elevated form card that visually overlaps/layers with the hero; icon-supported email/password fields; visible password action; primary Log in; visible Forgot password; `or` separator; secondary Create account. |
| `ForgotPassword` | Shared branded auth shell; elevated email request form, then code/new-password form; visible Back, resend countdown, accessible errors and busy state, and explicit return to Login after success. |
| `RegisterScreen` (`Register`) | Shared branded auth/onboarding shell, concise intro, elevated form surface, grouped identity/account/role fields, clear duplicate-email feedback, and primary/secondary action hierarchy. After registration, a matching code-entry surface shows the destination address, conditional resend guidance, local countdown, validation and success return to Login. The countdown does not imply delivery; fifth-attempt exhaustion offers resend without a `Retry-After` countdown. |
| `RestoreSessionScreen` | Branded system-state shell with compact identity, intentional protected-session loading/progress feedback, legacy unprotected-token deletion/forced-login handling, protected-storage failure without fallback, and no blank transitional canvas. |
| `UnsupportedRoleScreen` | Branded system-state shell, clear unsupported-role explanation, and only the existing recovery/logout action. |
| `JoinCompanyScreen` (company gate) | Branded onboarding shell, clear worker/company intro, elevated join-code form surface, supporting explanation, one prominent join action, and a visible Settings button that returns here without clearing input. |
| `CreateCompanyScreen` (company gate) | Branded onboarding shell, clear foreman/company intro, elevated grouped company/currency/default-rate form, explanatory copy, prominent create action, and a visible Settings button that returns here without clearing input. |
| `WorkerDashboardScreen` (`WorkerDashboard`) | Approved A3 Demo header with Evour logo, right-aligned profile, company and weekly summary. One primary Join shift action, latest five from `GET /api/v1/me/shifts/page?limit=5`, View all, expandable rows and separate Full view. |
| `JoinShiftScreen` (`JoinShift`) | Strong header, elevated join-code card, concise eligibility/help copy, reference-like primary action, and clear feedback surface. |
| `MyShiftHistoryScreen` (`MyShiftHistory`; WORKER Shifts) | `GET /api/v1/me/shifts/page?limit=20`, then Load more; strong header, no search/date filter, and compact expandable cards with visible Full view and separate date/duration/amount/status. |
| `WorkerPayrollScreen` (`WorkerPayroll`) | Strong header; surfaced selection context; selectable payable-work cards; backend-preview metrics in a distinct summary card; primary request action; segmented request history; compact status-aware request cards. |
| `WorkerShiftDetailsScreen` (`WorkerShiftDetails`) | Strong header; primary shift/attendance/payment status summary; grouped timing, work, and pay cards; returned metrics and breakdown; contextual pause action with clear primary/secondary state. |
| `ForemanDashboardScreen` (`ForemanDashboard`) | Identity/FOREMAN header with Settings, returned company/join-code summary, one three-across near-square group of tiles (green Create shift; secondary My shift history and Payroll), latest five from `GET /api/v1/me/managed-shifts/page?limit=5`, View all, and expandable managed-shift cards. |
| WORKER/FOREMAN bottom shell | Dashboard, role-specific Shifts, Payroll and WORKER Settings or FOREMAN empty More. Preserve accessible selection and safe areas. Milestone 8.1 retains its separate Shifts and empty More gates before shell acceptance. |
| Empty More | FOREMAN retains the selectable empty destination without a message, action or promised feature. |
| FOREMAN Shifts | `GET /api/v1/me/managed-shifts/page?limit=20`, then Load more; backend order, expandable returned details, visible Full view, and all real loading/empty/error/status states. |
| Own Settings for both roles | Exactly own name, email, and password edit areas plus applicable read-only company timezone; available during onboarding; FOREMAN links to Company Settings and Pay Rules only after company creation. |
| `CreateShiftScreen` (`CreateShift`) | Strong header, grouped shift/rate form cards with explanations, visible returned company/currency context, and keyboard-safe primary create action. |
| `ForemanShiftDetailsScreen` (`ForemanShiftDetails`) | Strong header; primary lifecycle/status summary; grouped shift, pause, attendance, and rate cards; metrics; contextual lifecycle actions; clearly separated destructive cancel/discard decisions. |
| `ShiftSummaryScreen` (`ShiftSummary`) | Strong result header, closed-status summary, metric surfaces for returned totals, grouped worker result cards, and layered read-only attendance/pay breakdown. |
| `ForemanPayrollRequestsScreen` (`ForemanPayrollRequests`) | Strong header, prominent PENDING/APPROVED segmented surface, compact redesigned request cards, icon-supported time/date/amount metadata, status chips, and approve action only where currently allowed. |
| `ForemanCompanySettingsScreen` (`ForemanCompanySettings`) | Strong header; grouped identity, localization, defaults, and read-only company-detail cards; explained Pay Rules row; clear dirty/saving/saved/error feedback; keyboard-safe actions. |
| `ForemanPayRulesScreen` (`ForemanPayRules`) | Strong header; policy/version summary; grouped week/stacking settings; structured rule cards/editor; explanatory surfaces; visible loading/dirty/saving/saved/error state; keyboard-safe save action. |

Across the table, “strong header”, cards, metrics, icons, and action hierarchy
refer only to presentation of fields and actions already available to that
screen. They must not fabricate values or imply unsupported navigation.

### Login

- Use the full Login composition in the table above: compact brand, `Welcome back`,
  one product sentence, construction hero, overlapping elevated form
  card, labelled icon-supported email/password fields, `or` separator,
  accessible password-visibility action, primary Log in, visible Forgot
  password action, and secondary Create account.
- Preserve values and field errors; show invalid credentials/network feedback;
  block duplicate submit. Keyboard and increased text must not hide submit.
- Do not add reference-image Terms/Privacy links without real routes and
  approved legal copy.
- The hero contract is `mobile/assets/images/login-hero.png`. The exact bitmap
  requires separate owner approval before adoption. The bundled asset still
  has an open approval gate in `TASKS.md`. A variant may be derived from
  `DesignExample.png` or generated in a close style. It must be locally bundled,
  decorative and accessibility-hidden,
  contain no third-party text/branding or recognizable person, and use a
  portrait-responsive crop that preserves form reachability on narrow/short
  screens and at increased font scale.

### Forgot password

- Place the Forgot password action near the Login password field with a clear
  text label and touch target. It opens a public two-step flow for WORKER and
  FOREMAN: email request, then six-digit code and new password. Use the shared
  branded auth shell and form surfaces; the hero is not required on these
  steps. Keep a visible labelled Back action on each step and support Android
  hardware Back.
- The request result uses conditional copy that does not confirm an account or
  delivery. Present resend/cooldown and temporary 429 `Retry-After` as time
  feedback, wrong-code remaining attempts as error feedback, and fifth failure
  or 410 expiry as a clear new-request state. Success leads to Login without
  an authenticated dashboard transition. A network failure uses a generic
  retry state and does not claim success.
- Keep email, code, new-password, Back, resend, and submit controls reachable
  above the keyboard on narrow phones and at font scale 1.5. Let labels and
  guidance wrap, preserve safe-area spacing, announce validation and countdown
  changes accessibly, and hide only decorative artwork from accessibility.

### Foreman dashboard

- Show role/name/company context and existing worker join code. Keep Create
  shift, Payroll requests, refresh, managed shift detail, logout, and a
  separate visible Settings button that opens own Settings, which links to
  Company Settings.
- Arrange Create shift, My shift history, and Payroll as three near-square tiles
  across the available width. Request and show at most five latest managed
  shifts, with View all to the 20-at-a-time full managed Shifts list. The card
  chevron expands only the returned fields enumerated in `MOBILE_UX.md`; a
  separate visible `Full view` action opens the detail screen.
- Make a real ACTIVE status clear within the backend-ordered list without
  reordering its latest five records or fabricating counts or money. Preserve
  loading, no-company, no-shifts, error/retry, refresh, and all five canonical
  shift statuses.

### Worker dashboard

The owner approved **A3 Demo**. Independent prototype review returned
`NO FINDINGS`. The reference is `feature/ui-prototype` at
`2e6b3f446a84fd2ccf8a5665611fe77df607bf06` plus the nine local files
verified by `source.sha256`. The base commit contains Gallery and Playground.
The approved screen includes the local 550 ms revision. Evidence paths
relative to `/home/oleksandr/Projects/design/.ui-screenshots/`:

- `20261230-2e6b3f4-a3-motion/owner-header.png` and `owner-narrow.png`
  establish the standard (411.43 × 891.43 dp at 1.0) and narrow (308.57 dp at 1.5)
  layouts. Use the later evidence for motion.
- `20261230-2e6b3f4-a3-motion-550/report.md` and `source.sha256`
  establish motion and the exact local source revision. Only
  `WorkerDashboardShift.tsx` changed between these two manifests.

**Approved composition**

- Use a soft teal header with the Evour mark and name at left. Right-align
  the worker name, role and company. Stack the profile below the wordmark
  when space is limited. Exclude Expo Go overlays and their reserved space.
- Show the returned local date range beside This week, followed by prominent
  Earnings, then Worked and Unpaid. Use a named ⓘ button to open an
  `InfoBottomSheet` explaining that Unpaid includes `PAYMENT_REQUESTED`
  and that the entire shift counts in the week of its end. Follow the
  [accessibility and dismissal rules](#progressive-disclosure) and the
  formatting and fallback rules in
  [MOBILE_UX.md](MOBILE_UX.md#weekly-summary-states). The demo badge
  “Демо-дані”, sample figures and fixed currency prefix belong to prototype.
- On focus and pull to refresh, request both the summary and recent shifts.
  Each first load blocks only its section. Show errors and Retry locally.
  Retry repeats only that section's request. Keep available history, Join
  shift, View all, navigation and logout usable.
- Use one prominent Join shift button for code entry. Follow it with Current
  and recent shifts and View all. Keep Shifts and Payroll in the bottom bar
  without duplicate shortcuts. Use Dashboard, Shifts, Payroll and Settings
  in that order. Preserve refresh, retry, logout and no-company access.
  Keep QR, Home and Profile outside the dashboard.
- Separate rows with dividers. Show available hours and salary before
  expansion. Preserve historical labels, null versus zero, distinct statuses
  and non-payable states. Keep an accessible chevron and separate Full view.
  Use 550 ms in both directions with `Easing.out(Easing.quad)` and measured
  content height. Move subsequent rows with the details. With reduced
  motion, update immediately. Hide collapsed details from interaction and
  accessibility. Rapid reversal on Android remains open for Visual QA.

#### Production scenario: last five shifts

Reproduce Gallery's “Останні п’ять змін” from
`mobile/prototype/dashboard/fixtures.ts` in design using the integrated app
and test data. Use Android at 411.43 × 891.43 dp, font scale 1.0 and English.
Sign in as John Walker (WORKER) at Ohio Stripe. Use `Europe/Berlin` and
`weekStartsOn: MONDAY`. Set the test server clock to 26 December 2026 at
12:00 local time or move the records to the corresponding days of the
current test week. Preserve the local times and descending `joinedAt` order.

Return these five records from `GET /api/v1/me/shifts/page?limit=5` in order.
Use the Gallery titles with the Ohio Stripe suffix. All labels are EUR.

| Attendance ID | Local day and time | Shift | Attendance | Payment | Breakdown | Worked | Salary |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 504 | Friday 09:00–17:00 | CLOSED | APPROVED | UNPAID | COMPLETE | 480 min | 160.00 EUR |
| 503 | Thursday 09:00–16:00 | CLOSED | APPROVED | PAID | UNAVAILABLE | 420 min | 140.00 EUR |
| 502 | Wednesday 10:00 | OPEN | JOINED | UNPAID | Absent | null | null |
| 501 | Tuesday 10:00 | CANCELLED | JOINED | UNPAID | Absent | null | null |
| 500 | Monday 08:00–08:02 | DISCARDED | APPROVED | UNPAID | Absent | null | null |

Show Salary pending for 502. Show Not payable for 501 and 500 and suppress
their payment badges. There are no other eligible records that week.
`GET /api/v1/me/weekly-summary` returns 900 minutes, Earnings 300.00 EUR
and Unpaid 160.00 EUR, with one known currency and no unknown currency.
Show 15 hours of work and the dates beside This week (21–27 December 2026
for the fixed clock). Keep ⓘ visible and omit the demo marker.

Capture the top of the list with all rows collapsed after both requests
succeed, with no error, warning or refresh in progress. At least two complete
collapsed shifts (504 and 503) must fit above the bottom bar before scrolling,
including all badges, values and actions, especially the chevron and Full view.
Record the viewport and count. Fewer than two complete rows fail this check.
For all other states and screen sizes, verify readability, word wrapping,
accessibility of every action and scrolling without a row quota.

### Shift history

- Preserve backend order and existing detail navigation. Load the first 20 and
  append older cursor pages only through `Load more`; keep loaded cards during
  continuation retry. Search and date filtering are deferred. Show title,
  company, location, actual time when returned, separate statuses, payable
  start/worked time, and stored amount only when available.
- Preserve loading, empty/join action, error/retry, legacy null-label, degraded
  breakdown, and non-payable cancelled/discarded states.

### Own Settings

- Use a visible button labelled `Settings`, never an ambiguous hamburger icon.
  The same screen opens for WORKER and FOREMAN from company onboarding or the
  joined role flow, and close/back returns to the exact opener.
- Compose exactly three editable groups: first/last name, email, and password.
  Timezone is read-only context, not a fourth editable profile field. Do not
  introduce avatar, phone, language, trade, specialty, notifications, or rate.
- Email and password groups visibly require current password, preserve safe
  non-password input after a rejected request, and never repopulate a
  password. Starting email change transitions that group to a compact pending
  verification composition: keep the old active email distinct from the
  pending address, provide a six-digit code field, show code/absolute expiry,
  attempts remaining and resend countdown, and expose labelled Resend and
  Cancel actions. Present cooldown, exhausted attempts, expiry, delivery,
  uniqueness, credential, and rate-limit states without exposing secrets or
  provider-specific details. Restore this non-secret pending composition when
  Settings reopens, and use the same state while reconciling an ambiguous
  start/resend network result.
- Confirmed email and successful password changes show replacement-session
  storage progress before success. If storage or response recovery fails and
  the old credential version is rejected, use the standard authentication-
  expired treatment, clear the old session, and lead to Login; do not suggest
  that the mutation was rolled back.
- The fifth invalid email code is a terminal 409
  `EMAIL_VERIFICATION_ATTEMPTS_EXHAUSTED` state with no countdown or
  `Retry-After`; present a new-start action separately from temporary 429
  throttles. The exhausted-resend 409 is likewise terminal for that pending
  request and has no countdown, while an unexpired current code remains usable.
  A 409 `CREDENTIAL_VERSION_CONFLICT` or 401 `SESSION_REVOKED`
  reconciles a newer protected session if already stored, otherwise clears the
  stale session and leads to Login.
- Access tokens are displayed nowhere but may be returned to the session layer
  and stored only in OS-backed protected storage. Remove the unprotected
  AsyncStorage fallback: delete legacy fallback tokens and require login rather
  than migrating or using them; protected-storage failure has no fallback.
- Show Company Settings and nested Pay Rules only for a FOREMAN who already has
  a company. Their absence during `CreateCompany` is intentional.

### Worker payroll

- Preserve selectable backend-returned payable attendance, latest backend
  preview, explicit attendance IDs, create, refresh, and request history.
- Keep submit disabled for empty, null-label, mixed-label, loading, stale, or
  unpreviewed selection as currently required. Show preview/create conflicts and
  refresh recovery. Never locally sum or de-duplicate payout data.

### Foreman payroll requests

- Preserve PENDING/APPROVED filtering, refresh, approve, selected work, raw
  time, final payout, and returned requested/approved/paid timestamps.
- Approve exists only for PENDING. Preserve initial loading, per-filter empty,
  stale conflict, mutation disable, success, and error recovery. `APPROVED` copy
  and `paidAt` remain distinct facts.

### Company Settings

- FOREMAN-only. Group company identity, localization, independent rate defaults,
  and the Pay Rules link. Name, currency label, and defaults are editable;
  join code and timezone remain read-only.
- Preserve migrated null-label handling, exact Unicode validation, route notice,
  initial load/reload, field/server errors, dirty/saving/saved state, and
  future-shifts-only explanation. Do not relabel history.

### Pay Rules

- FOREMAN-only and nested under Company Settings. Separate policy metadata,
  week/stacking settings, and rule editor. Explain timezone and immutable new
  versions without claiming a per-shift version not returned by the DTO.
- Preserve the current coherent policy/settings pair, focus lifecycle,
  generation sequencing, required freshness gate, background refresh,
  queued-load ownership, save feedback, field errors, and stale callback
  suppression.
- Preserve exact percentage/threshold validation and all six rule types
  (`TIME_OF_DAY`, `DAILY_OVERTIME`, `WEEKLY_OVERTIME`, `MONTHLY_OVERTIME`,
  `DAY_OF_WEEK`, and `HOLIDAY`), including manual holidays, weekday choices,
  and the worker-default-only single-rule preview. Apply Progressive Disclosure
  only with the explanation mapping in `MOBILE_UX.md`.
  No production pay, applicability, stacking, overtime, salary, or payout math
  is allowed in presentation code.

## 9. Accessibility and responsive behavior

- Meet WCAG AA contrast targets: 4.5:1 for normal text and 3:1 for large text
  and essential graphics. Verify badge and disabled combinations on device.
- Every control has an accessible name, role, and selected/disabled/busy state.
  All actions require at least a 44 × 44 dp target, including icon-only controls.
- Use meaningful reading order and announce important errors/success changes.
- Support narrow phones, portrait and landscape where practical, safe-area
  insets, Android/iOS keyboard behavior, and large system fonts. Content scrolls
  instead of being clipped or placed behind the keyboard.
- Long person/company/site/currency/rule names wrap. Do not use fixed heights
  that fail under localization or font scaling.
- For FOREMAN Dashboard, keep three tiles in a left-to-right
  group with flexible width and growing height. Do not clip labels at 1.5.
  Bottom tabs and card chevrons have at least 44 x 44 touch targets and proper
  selected/expanded accessibility state. Keep tab labels readable and wrap
  at word boundaries without splitting words or hiding actions. Check Back.
- Copy remains concise and localizable. Uppercase enum values are not used as
  visual hierarchy when approved UI copy exists.

## 10. Migration and acceptance

For the new cycle, use [Design in Code](TASKS.md#design-in-code), starting
with Worker Dashboard. Review shared tokens and components for affected
screens before changing them. Follow the [handoff policy](DOCS_POLICY.md#design-in-code)
and the two comparisons below. Each screen needs its own composition and
approval, including when it reuses shared components.

### Milestone 8.1 sequence and outstanding acceptance

Use the historical requirements at `af205fb` for all outstanding Milestone
8.1 acceptance checks. Keep previous approvals and open gates. Verify the
changed Evour surfaces under [Design in Code stages 7–9](TASKS.md#7-backend-component-handoff-and-mobile-integration).
The earlier migration began with a shared foundation correction. Its screen
sequence below records the original scope. See `TASKS.md` for completion status.

1. `LoginScreen` after separate approval of `login-hero.png`.
2. `RegisterScreen`.
3. `RestoreSessionScreen`.
4. `UnsupportedRoleScreen`.
5. `JoinCompanyScreen`.
6. `CreateCompanyScreen`.
7. Own Settings for both roles, including open/return from both company gates,
   verified email change, password change, replacement-session storage, and
   revoked-session recovery.
8. FOREMAN Shifts as its own paged screen stage.
9. WORKER Shifts (`MyShiftHistoryScreen`) as its own paged screen stage.
10. Empty More as its own intentionally blank destination stage.
11. WORKER/FOREMAN bottom shell integration, using the separately accepted
    Shifts and More destinations.
12. `WorkerDashboardScreen`.
13. `JoinShiftScreen`.
14. `WorkerPayrollScreen`.
15. `WorkerShiftDetailsScreen`.
16. `ForemanDashboardScreen`.
17. `CreateShiftScreen`.
18. `ForemanShiftDetailsScreen`.
19. `ShiftSummaryScreen`.
20. `ForemanPayrollRequestsScreen`.
21. `ForemanCompanySettingsScreen`.
22. `ForemanPayRulesScreen` shell/state, then its rule editor within the same
    screen approval boundary.
23. Verified navigation/header consistency and final regression across all
    screens without adding destinations.

Stages 7 through 11 are not one combined navigation task. Each has its own
code gate (typecheck, lint, focused tests, relevant regressions, diff check,
and independent read-only review), Android device gate (all documented states,
safe areas, back behavior, narrow viewport, and font scale 1.5), and explicit
user visual-acceptance gate. Record iOS as unavailable where applicable. Do not
advance acceptance to the next of these five stages until all three gates
for the current stage pass. The implemented shell still needs its own
acceptance after the separate Shifts and More checks. Earlier approvals stand.
This sequence concerns Milestone 8.1, including its outstanding acceptance,
and does not schedule the new prototype.

Do not redesign all screens in one implementation task. A later screen may
reuse an already-approved shared primitive, but must still receive its own
composition and approval gate.

### Design Fidelity Review

1. Open the reference and baseline with `view_image` before implementation.
   Identify the applicable specification, scenario and approved deviations.
   Designer compares the prototype against A3, the proposed adaptation and
   functional invariants. Use the proposed screen description for layout
   differences such as a replaced weekly block. Mobile and QA compare the
   integrated screen against the owner-approved prototype in the same state.
2. After implementation, capture a new ADB frame on the agreed Android
   emulator using `adb -s SERIAL exec-out screencap -p`. Verify decoding and
   dimensions, then open it with `view_image`. Use a unique ignored
   `.ui-screenshots/<run-id>/` path. Keep baselines and prior iterations.
   Start Gallery from Reset and capture full screen without Gallery controls.
   Retain the demo label in prototype only. Use comparable test data in the app.
3. Compare hierarchy, actions, complete records before scrolling, proportions,
   type, spacing, statuses, colors and navigation. Account for data differences,
   system bars and Expo Go overlays. Verify the two-row criterion only in
   the [last five shifts scenario](#production-scenario-last-five-shifts).
   Check narrow widths of 320 dp
   and 308.57 dp at 1.5. Cover both roles for shared changes.
   Check touch targets, contrast and screen reader separately. Record the
   device settings and restore any temporary overrides after the run.
4. Record reference, revision, local changes, variant, role, scenario, state,
   device, OS, build, Metro source, width, height, density, font scale, evidence
   path and approved deviations with sources. For each discrepancy record
   expectation, observation, impact, status and responsible author. Distinguish
   approved adaptations, defects and decisions needed. Leave missing evidence open.
5. Independent reviewers report findings. The responsible author corrects
   defects and repeats the ADB capture, `view_image` inspection and comparison
   for the same scenario and affected shared states. Preserve the criteria.
   Functional tests cannot substitute for native verification or either owner
   approval.

### Production screen acceptance

For each migrated screen:

1. Read this document, `MOBILE_UX.md`, `SPEC.md`, and the relevant `API.md`
   sections plus the current implementation/tests.
2. Change mobile presentation and focused tests; the documented own-profile
   Settings flow additionally updates the typed API client, token storage, and
   current-user context after its backend contract is available. Preserve other
   typed APIs, role gates, calculations, and established async behavior.
3. Implement without commit or push, then run typecheck, lint, focused tests,
   relevant regressions, and `git diff --check`.
4. Obtain an independent read-only review. Correct every finding and repeat the
   review until it reports `NO FINDINGS`.
5. Review the real screen on an Android device or emulator. Check every
   relevant state: initial/content, loading, empty, error/retry, mutation
   disabled/busy, long text, keyboard, font scale 1.5, narrow viewport, and real
   returned statuses/data. Record device/OS, viewport or orientation, font
   scale, states, and comparison screenshots.
6. Obtain explicit owner approval of the integrated screen. The owner then
   commits and pushes the screen integration before the next screen.

Android is the currently available visual-validation platform. Lack of iOS
review must be recorded for every affected gate until iOS is available; it is
not evidence of iOS approval.

Milestone 8.1 is accepted when all screens in its `af205fb` scope use the approved
screen-specific visual language and have visibly reconsidered composition and
hierarchy, not merely tokens; shared semantic tokens/components do not create
scattered raw visual constants; every existing role action remains reachable;
status and null/money/time contracts above hold; each screen has independent
`NO FINDINGS` review and user visual approval; and final Android plus iOS when
available (otherwise explicitly documented as unavailable) smoke review passes
without backend, API, business-rule, permission, calculation, or data-model
changes. This restriction applies to Milestone 8.1. The approved weekly
summary API follows Design in Code stages 7–9.
