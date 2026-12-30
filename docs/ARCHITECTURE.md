# ShiftPay Architecture

## 1. Overview

ShiftPay is planned as a monorepo with these main areas:

backend/      Spring Boot REST API and Vaadin admin UI
mobile/       React Native / Expo app
webadmin/     Historical or placeholder admin directory; not planned as a separate MVP frontend
infra/        Docker and deployment files
docs/         Documentation

2. Backend Architecture

The backend is responsible for:

authentication
authorization
user management
shift sessions
attendance
salary calculation
pay policy and premium pay calculation
payroll request workflow
reports
admin dashboard served with Vaadin

Recommended backend layers:

controller/
service/
repository/
entity/
dto/
mapper/
security/
exception/
config/
Controllers

Controllers should only handle HTTP requests and responses.

They should not contain business logic.

Services

Services contain business logic.

Examples:

AuthService
CompanyService
ShiftService
AttendanceService
PauseService
SalaryCalculationService
PayPolicyService
PremiumPayCalculationService
PayrollRoundingService
PayoutRequestService
Repositories

Repositories handle database access.

Entities

Entities represent database tables.

DTOs

DTOs are used for API requests and responses.

Do not expose entities directly through the API.

Admin UI Architecture

- Vaadin runs in the same Spring Boot application as the backend REST API.
- The admin dashboard is implemented as Vaadin routes, layouts, and views inside `backend/`.
- Admin UI shares backend services and repositories.
- REST API remains the contract for mobile clients.
- Admin UI should not duplicate business logic.
- Controllers are for REST/mobile API endpoints.
- Vaadin views call services directly or use dedicated admin application services for UI-specific workflows.
- Core business rules stay in backend services and remain testable outside Vaadin views.
- Security must protect Vaadin routes by the ADMIN role.
- Admin UI changes that alter services, API behavior, security, or business rules must update docs and tests.

3. Main Backend Entities
User

Fields:

id
email
passwordHash
credentialVersion
emailVerifiedAt
firstName
lastName
role
createdAt
updatedAt

PendingEmailChange

Fields:

id
userId
normalizedNewEmail
verificationCodeDigest
codeExpiresAt
expiresAt
resendAvailableAt
resendCount
failedAttemptCount
createdAt
updatedAt

RegistrationEmailVerification

Fields: userId, codeDigest, codeExpiresAt, failedAttemptCount,
resendAvailableAt, resendCount, createdAt, updatedAt. The `User.email` unique
constraint covers verified and unverified accounts after existing registration
normalization. Before installing that constraint, migration checks existing rows
for normalized-email collisions and aborts with operator-only diagnostics that
identify the conflicting accounts. An operator reviews and resolves them
manually; migration never merges accounts or arbitrarily rewrites addresses.
Existing users receive a verified timestamp during migration; new users remain
unverified until a code is consumed. A fifth wrong code invalidates the current
code and five-attempt cycle; retain the exhausted state so every later confirm
against that cycle returns 409 without consuming attempts, even after code
expiry. Successful resend delivery acceptance replaces the code and its expiry
and starts a fresh five-attempt cycle; failed or blocked delivery preserves the
previous code, expiry, and attempt count, including an
exhausted cycle. Registration/verification is separate from authenticated email
change and public password reset.

PasswordResetRequest

Fields: opaqueRequestId, normalizedEmailLookupDigest, eligibleUserId (nullable),
issuedCredentialVersion (nullable), codeDigest, deliveryUsable, expiresAt,
failedAttemptCount, consumedAt, createdAt. Dummy requests use a random digest
and `deliveryUsable=false`, preserving the same comparison work and lifecycle.
Rate-limit counters are kept for
all normalized addresses, including unknown and ineligible addresses, with
the same cooldown and rolling windows. Raw email is not needed in the reset
request row after delivery handoff; the lookup digest must be keyed to avoid
offline address enumeration. Expired/consumed identifiers retain a short
tombstone for 24 hours after expiry, consumption, or supersession so
confirmation can return 410 during that window; after purge, the id returns
the unknown-id 400.

Company

Fields:

id
name
joinCode
ownerForemanId
currencyLabel
defaultWorkerHourlyRate
defaultForemanHourlyRate
timeZone
createdAt
updatedAt

CompanyMembership

Fields:

id
companyId
userId
role
joinedAt
createdAt
updatedAt
ShiftSession

Fields:

id
companyId
title
location
joinCode
status
actualStartTime
actualEndTime
defaultBreakMinutes
defaultHourlyRate
foremanHourlyRate
currencyLabel
foremanWorkedMinutes
foremanPauseMinutes
foremanCalculatedSalary
payPolicyVersionId
discardedAt
discardedBy
discardReason
createdBy
createdAt
updatedAt

ShiftPauseInterval

Fields:

id
shiftSessionId
scope
userId
startedAt
endedAt
createdAt
updatedAt

Company Ownership and Membership

- Company onboarding is part of the mobile MVP.
- FOREMAN creates a company after registration if they do not already have one.
- FOREMAN must have a company before creating or starting shifts.
- The backend must not use Default Company for real MVP shifts.
- Company has a backend-generated joinCode.
- Company has mutable defaultWorkerHourlyRate and defaultForemanHourlyRate fields. They are independent nullable non-negative scale-2 defaults for future shifts, not historical salary inputs.
- New companies require currencyLabel for new monetary activity. It is free-form Unicode display text, not an ISO-4217 code. The authoritative boundary algorithm removes only leading and trailing Unicode `White_Space` code points in this exact set: U+0009–U+000D, U+0020, U+0085, U+00A0, U+1680, U+2000–U+200A, U+2028, U+2029, U+202F, U+205F, and U+3000; rejects an empty result; and limits the result to 64 Unicode code points, not UTF-8 bytes or UTF-16 code units. It must not depend on Java `trim()`, Java `strip()`, or JavaScript `trim()`. Non-boundary text is preserved without case conversion or Unicode normalization. Backend validation is authoritative; mobile may mirror this exact rule for immediate feedback but must display a backend field-validation rejection.
- The migration leaves currencyLabel nullable for existing Company rows. It does not backfill from a locale, ISO registry, current company data, or historical money because none is a trustworthy historical source.
- Company Settings REST/mobile access is FOREMAN-only. `GET` and `PUT /api/v1/me/company` use CompanySettingsResponse and UpdateCompanySettingsRequest. WORKER and ADMIN receive 403 and do not receive the company default rates; ADMIN management remains deferred to Vaadin.
- The update edits company name, both defaults, and currencyLabel; joinCode and timeZone remain read-only in this phase. Defaults may be cleared independently with null, but currencyLabel cannot be cleared. PayPolicy remains a separate immutable/versioned aggregate.
- Company has a timeZone field using an IANA timezone id, for example `Europe/Berlin`.
- Company.timeZone is the source of truth for pay policy day, week, and holiday boundaries.
- Existing companies can default to the backend configured timezone until configurable company timezone UI exists.
- WORKER joins a company by company join code.
- WORKER can join a shift only if they are already a member of that shift's company.
- ShiftSession.companyId is required for real MVP shifts.
- ShiftSession.currencyLabel snapshots the non-null Company.currencyLabel at shift creation. Changing company settings never changes existing shift, attendance, calculation, payroll, or payout history. Legacy rows without the new snapshot remain null and are not backfilled by read paths.
- A company with null currencyLabel must save Company Settings before it can create a new shift; creation returns a clear 409 conflict instead of creating a shift with an unknown label. Existing legacy shifts may complete under their established lifecycle but retain the unknown null label.
- Company name is exposed in current-user, shift, managed-shift, and worker-history DTOs where useful for mobile dashboards and menus.
- ADMIN user management remains deferred until after the mobile MVP and should be implemented in Vaadin.
- The mobile MVP should not add an ADMIN flow.

Own Profile Update

- `GET /api/v1/users/me` remains the public current-user read and session-restore endpoint.
- Public registration creates an unverified WORKER or FOREMAN account, atomically reserves its normalized email, and returns the existing public user response without a token. A database uniqueness constraint is authoritative under concurrent registrations; conflicts return 409 `EMAIL_ALREADY_IN_USE` with an address-free message. Registration verification stores only a keyed code digest. `POST /api/v1/auth/email-verification/confirm` atomically consumes the six-digit code and marks that account verified without creating a session. `POST /api/v1/auth/email-verification/resend` uses the provider-neutral mail boundary and equivalent dummy work for unknown/verified addresses. For every syntactically valid address it returns the same generic 202, including when an address cooldown or rolling limit blocks delivery; only the trusted-client-IP limit returns public 429 with `Retry-After`. Address-limit rejection skips delivery and preserves the code state. The initial registration message counts toward address delivery limits. Successful resend delivery acceptance atomically replaces the code, 10-minute expiry, and five-attempt budget; delivery failure preserves the previous code, expiry, and attempt count and consumes no resend or delivery-limit slot. Login checks the password first and denies a correct password on an unverified account with 403 `EMAIL_NOT_VERIFIED`; no JWT is issued. Existing users are marked verified by migration, and confirmed email changes retain verified status.
- The planned `PUT /api/v1/users/me` accepts complete `UpdateMyNameRequest` data (`firstName`, `lastName`) for authenticated WORKER and FOREMAN. It resolves the target from the authenticated principal, validates the two names, updates only those fields in a transaction, and returns the existing public `UserResponse` shape. ADMIN is excluded. Unknown JSON properties reject the complete request with 400 rather than being ignored, preventing mass assignment to email, password, role, company, or rates.
- Email change is a separate pending-verification aggregate exposed through `GET`/`POST /api/v1/users/me/email-change`, `/confirm`, `/resend`, and `DELETE /api/v1/users/me/email-change`. Initiation requires the current password but does not modify `User.email`; the old address remains authoritative until confirmation. The read endpoint restores non-secret pending metadata after Settings reopen or an ambiguous network result and has no mutation side effects. `PendingEmailChange` is owned one-to-one by the authenticated user, stores the normalized target address and only a slow hash or keyed digest of the six-digit code, expires absolutely after 30 minutes, and applies the 10-minute code lifetime, 60-second resend cooldown, three-resend limit, and five-attempt budget specified in `API.md`. The fifth failed confirmation invalidates it with 409 `EMAIL_VERIFICATION_ATTEMPTS_EXHAUSTED`, no `Retry-After`; only a new rate-limited start can continue the flow. Confirmation rechecks uniqueness and atomically changes the email, consumes the pending aggregate, and revokes older credentials. Cancel, absolute expiry, exhausted attempts, or a late uniqueness conflict leave the old email unchanged.
- Mail delivery is behind a provider-neutral application boundary. Delivery acceptance is part of start/resend behavior, but provider-specific ids, callbacks, or link formats are not public API. A failed initial delivery leaves no pending aggregate; a failed resend preserves the previous code and does not consume a resend. Temporary per-user initiation/current-password, cooldown, and per-target delivery throttles return 429 with `Retry-After`; exhausted per-pending attempt/resend budgets return their terminal 409 codes without `Retry-After`.
- `PUT /api/v1/users/me/password` is the separate authenticated password mutation. It requires the current password, validates a different 8-to-72-character new password, and stores only the BCrypt hash. Public password recovery uses the separate Login flow below.
- The controller handles request/response and validation. `UserService` owns authorized profile writes; a dedicated email-change service owns pending state, code lifecycle, delivery orchestration, and transactional confirmation; the existing `PasswordEncoder` verifies and hashes passwords. Name returns `UserResponse` and does not rotate credentials. Confirmed email and password changes return the existing `LoginResponse` shape so the current device can replace its token and public user context as one stored session value.
- `User.credentialVersion` is a non-negative persisted value initialized to 0. New JWTs contain it; an otherwise valid rollout-era JWT without the claim is interpreted as version 0. Every protected request verifies signature/expiry, loads the user by `sub`, compares the token version with the persisted value, and verifies that the persisted role still matches the token role. A missing subject user, version mismatch, or role mismatch returns 401 `SESSION_REVOKED`; this request-time check, rather than merely issuing a new JWT, makes older tokens unusable.
- Confirmed email change and password change increment `credentialVersion` exactly once in the same transaction as the credential mutation. The old token on the current phone and tokens on every other device then fail; only the successful caller receives a replacement token at the new version. Initiation, resend, cancellation, expiry, name change, and failed credential changes do not increment it. If the committed response is lost or secure storage fails, the mutation is not rolled back: mobile clears the rejected old session and returns to login, using the new email after email confirmation or the new password after password change.
- Credential mutations recheck the authenticated token's expected `credentialVersion` inside the serialized credential-write transaction. The write and increment are conditional on equality. Therefore, of two email-confirm/password mutations that entered with the same old version, only one can commit and receive a usable replacement token; the loser changes neither credentials nor pending-email state, receives no token, and returns 409 `CREDENTIAL_VERSION_CONFLICT` without `Retry-After`. If it is already stale before the transaction, authentication returns 401 `SESSION_REVOKED`. Row locking, transaction isolation, or atomic compare-and-set remains an implementation choice as long as this invariant holds.
- Passwords, verification codes, and their hashes/digests are never returned in response DTOs, logged/traced, or persisted by mobile beyond active input. Access tokens have a separate session contract: login and successful credential mutations return them, and mobile stores them only in OS-backed protected session storage. Tokens remain excluded from logs, analytics, traces, diagnostics, and unprotected storage. The existing `AsyncStorage` fallback must be removed; a legacy fallback-only token is deleted without restore or migration and requires login, while a duplicate legacy copy is deleted in favor of the protected session. Protected-storage unavailability or write failure never falls back to AsyncStorage or reports session establishment as successful.

Public Password Recovery

- `POST /api/v1/auth/password-reset/request` and `/confirm` are public and serve WORKER and FOREMAN. They do not share the authenticated own-password mutation path. An accepted request creates an opaque id and equal-lifecycle real or dummy state for every syntactically valid normalized email, including unknown and ADMIN addresses. Only an eligible address receives a six-digit code. Repeat request is resend: an accepted request supersedes the earlier id, code, and five-attempt budget; a 429 request changes none of them.
- The reset service owns the 10-minute expiry, five failed attempts, 60-second cooldown, three accepted requests per address per rolling 60 minutes, five per address per rolling 24 hours, and 20 per trusted client IP per rolling 60 minutes. Limits run before eligibility lookup and apply equally to all addresses. It returns a generic 202 with id or a generic 429 with the longest applicable `Retry-After` in whole seconds. Use a trusted proxy configuration for the client IP and avoid timing differences between real and dummy work.
- An outbound delivery message crosses the existing provider-neutral mail boundary through a transient, non-durable in-process handoff. The plaintext code is held only in memory until that handoff/provider send completes; no durable queue or job payload stores it. The public request returns before SMTP/provider delivery and never reports provider acceptance or failure; a failed handoff or later delivery marks that request unusable while preserving the generic 202. Logs, traces, analytics, and operational telemetry redact code, password, and raw email; private metrics may count delivery failures without identifiers. Equivalent real/dummy work and an asynchronous delivery path avoid account or provider timing signals. Release configuration must enable and prove real email delivery because disabled-by-default SMTP cannot satisfy the release gate.
- A valid reset confirmation serializes on the user row with confirmed email change and authenticated password change. It rechecks the keyed digest of the current normalized email against the issuance lookup digest and the captured `credentialVersion` before storing the new BCrypt hash and incrementing the version exactly once in the same transaction. A changed email or version, an expired or superseded id, or a losing concurrent mutation returns 410 `PASSWORD_RESET_REQUEST_EXPIRED` and changes no credential. Success consumes the code and returns 204 without a token; all old JWTs fail on the next protected request. The phone returns to Login for explicit authentication.
- Store only a keyed digest or protected slow hash of the one-time code, bound to the request id; keep the digest key outside the database. Never expose code, new password, code digest, account eligibility, or delivery outcome in a response or logs. Expired or successful codes and dummy state are removed after the tombstone retention window. Security tests must cover enumeration, timing, limits, failure, replay, and races.
- On `CREDENTIAL_VERSION_CONFLICT` or `SESSION_REVOKED`, mobile retains and validates a newer protected session if another local operation already stored one; otherwise it clears the stale session and routes to login. Authorization remains WORKER/FOREMAN only for these self-service mutations; ADMIN and all existing company/role boundaries remain unchanged.
- Own Settings is reachable for WORKER and FOREMAN even while the root company onboarding gate is active. It returns to the same `JoinCompany` or `CreateCompany` state on close/back. Company Settings and Pay Rules stay gated to a FOREMAN with an existing company.

Shift Creation

- For the mobile MVP, ShiftSession creation does not require plannedStartTime or plannedEndTime.
- Shift creation does not resolve or freeze PayPolicy and should not fail solely because a current PayPolicy is missing.
- The foreman does not enter planned start or planned end times in mobile.
- The foreman does not manually enter title in mobile.
- The backend generates ShiftSession.title automatically from date/time and the real company name.
- Example generated title format: `Tuesday 10:00 - Acme Construction`.
- Exact locale and format can be refined during implementation.
- actualStartTime is set by the backend when the foreman starts the shift.
- Start resolves and freezes the current company PayPolicy version onto ShiftSession.payPolicyVersionId.
- Historical CLOSED calculations must keep using the frozen PayPolicy version even if the company's current policy changes later.
- actualEndTime is set by the backend when the foreman closes the shift.
- Shift creation keeps optional location, defaultBreakMinutes, defaultHourlyRate, and foremanHourlyRate. The existing CreateShiftRequest names remain unchanged; the two rate fields are nullable overrides resolved independently from the Company defaults. For each field, an omitted property or explicit JSON `null` means no override and falls back to its matching Company default; a numeric value, including `0`, is the shift override. If the resolved worker or foreman rate is still absent, creation returns the corresponding 400 field-validation error.
- defaultBreakMinutes is optional and defaults to 0 when omitted.
- Dynamic pause tracking is separate from defaultBreakMinutes and is available only while the shift is ACTIVE.

Shift Cancellation

- ShiftSession status includes CANCELLED for shifts cancelled before start.
- Owner FOREMAN can cancel only their own OPEN shift before it starts.
- ADMIN cannot cancel shifts through the REST/mobile API.
- CANCELLED shifts do not calculate salary.
- CANCELLED shifts cannot be started, closed, joined by workers, paused, resumed, or summarized.
- Cancel does not write actualStartTime, actualEndTime, foremanWorkedMinutes, or foremanCalculatedSalary.
- Worker history can include CANCELLED shifts/status.

Short Shift Discard

- ShiftSession status includes DISCARDED for active short shifts that the foreman explicitly chooses not to save.
- CANCELLED remains pre-start cancellation only and must not be reused for short active shift discard.
- Short-shift threshold is actual duration 0 or less than 15 minutes.
- The backend is the source of truth for actual duration and the threshold decision.
- `POST /api/v1/shifts/{shiftId}/close` accepts optional `saveShortShift`.
- Closing a short shift without `saveShortShift: true` returns 409 Conflict with code SHORT_SHIFT_REQUIRES_DECISION and does not mutate shift, attendance, pause, or payroll state.
- Closing a short shift with `saveShortShift: true` proceeds normally and calculates salary/payroll from the persisted inputs.
- `POST /api/v1/shifts/{shiftId}/discard` is available only to the owner FOREMAN for ACTIVE shifts whose backend-calculated duration is 0 or less than 15 minutes.
- Discard sets status DISCARDED, records discardedAt, discardedBy, discardReason, and sets actualEndTime to discardedAt for audit.
- MVP discardReason is SHORT_SHIFT_NOT_SAVED.
- Discard auto-ends active pause intervals at discardedAt for audit only.
- Discard does not calculate worker salary, private foreman salary, worker workedMinutes, worker pauseMinutes, foremanWorkedMinutes, or foremanPauseMinutes.
- DISCARDED attendance is never payable and cannot be used in payout preview or request creation.
- DISCARDED shifts cannot be started, closed, joined, paused, resumed, or summarized.
- Worker history may include DISCARDED shifts as non-payable history with no payroll action.
- Foreman managed-shift lists may include DISCARDED shifts for audit, but they must not appear as normal completed work.

Hourly Rate Ownership

- WORKER does not provide or modify hourly rates.
- FOREMAN may provide defaultHourlyRate when creating an owned shift; an omitted property or explicit JSON `null` causes ShiftSessionService to resolve Company.defaultWorkerHourlyRate instead. A numeric value, including `0`, is the shift-only override.
- FOREMAN may provide foremanHourlyRate when creating an owned shift; an omitted property or explicit JSON `null` causes ShiftSessionService to resolve Company.defaultForemanHourlyRate instead. A numeric value, including `0`, is the shift-only override.
- Each resolved shift rate is required. When request and matching company default are both absent, creation returns field validation rather than inventing a rate.
- Explicit request values override company defaults for that shift only. Company default changes never update existing ShiftSession rows.
- ADMIN cannot create shifts or set defaultHourlyRate through the REST/mobile API.
- ShiftAttendance.hourlyRate is copied from ShiftSession.defaultHourlyRate when a worker joins.
- ShiftAttendance.hourlyRate is a snapshot for that worker and shift, so later shift-rate changes do not rewrite historical attendance.
- FOREMAN can override ShiftAttendance.hourlyRate while approving attendance for an owned OPEN or ACTIVE shift.
- ADMIN can override ShiftAttendance.hourlyRate while approving attendance for any OPEN or ACTIVE shift.
- Approval without an override preserves the join-time attendance rate snapshot.
- An attendance-specific override does not modify ShiftSession.defaultHourlyRate or other attendance records.
- ShiftSession.foremanHourlyRate is private to the owner FOREMAN in the REST/mobile MVP.
- WORKER DTOs never expose ShiftSession.foremanHourlyRate.
- ADMIN REST/mobile DTOs do not expose ShiftSession.foremanHourlyRate for the MVP; future ADMIN/Vaadin visibility can be decided later.

Pay Policy Model

- PayPolicyVersion is owned by Company.
- PayPolicyVersion is immutable and versioned.
- Editing policy creates a new PayPolicyVersion and PayPolicyRule set; old versions are not mutated.
- Exactly one PayPolicyVersion is current for a company.
- Company must always have a current default PayPolicy after company creation or migration.
- Backend creates a default empty PayPolicy version for a company if needed by onboarding or migration.
- Shift start freezes/resolves the current PayPolicyVersion onto ShiftSession.payPolicyVersionId.
- If shift start cannot resolve a current PayPolicyVersion because the invariant is broken, start returns 409 Conflict with code PAY_POLICY_REQUIRED.
- The backend must not silently start a shift without a frozen PayPolicyVersion id.
- Historical CLOSED worker calculations and PayCalculation snapshots must not change when current policy changes.
- The initial implementation applies premium rules only to worker attendance payroll.
- Foreman premium pay is deferred unless a later docs update explicitly specifies it.
- PayPolicyVersion.weekStartsOn defines the policy week boundary. Recommended default is MONDAY.
- PayPolicyVersion.stackingStrategy owns premium stacking behavior. Supported values are ADD and HIGHEST_ONLY.
- PayPolicyRule.type values for MVP are TIME_OF_DAY, DAILY_OVERTIME, WEEKLY_OVERTIME, MONTHLY_OVERTIME, DAY_OF_WEEK, and HOLIDAY.
- Future/deferred rule types are fixed amount per hour, site/project rules, worker-specific overrides, travel, on-call, and consecutive-hours rules.
- MVP supports percentage premiums only.
- Percentages support decimals such as 37.5 and must use decimal-safe types such as BigDecimal.
- premiumPercent must be a decimal from 0.0000 to 1000.0000 inclusive.
- premiumPercent supports a maximum scale of 4 decimal places.
- Invalid premiumPercent values return 400 validation errors.
- 0 is allowed to support temporary/no-op enabled rules, but UI may warn.
- Company default rates and currencyLabel are not fields on PayPolicyVersion. The mobile policy editor may use Company.defaultWorkerHourlyRate only for a clearly labelled, non-authoritative single-rule percentage preview.
- The preview may calculate one premium-per-hour and one base-plus-this-rule example. For a default worker rate of 20 and a 25% rule, it may show `Premium: +5.00 EUR/hour` and `Rate with this rule only: 25.00 EUR/hour` with the current Company currencyLabel. It never uses defaultForemanHourlyRate because foreman premium pay is deferred, and it must not evaluate applicability, stacking, segments, overtime, salary, payout, or totals; production calculation remains backend-owned.
- No legal, country, Saturday, Sunday, night, overtime, or holiday premium values are hardcoded.
- No default premium applies unless explicitly configured in the active company policy.
- Holiday dates are manual company-configured local dates in the company/policy timezone.
- No country-specific holiday calendars are included in the MVP.
- Policy conditionConfig is structured data owned by the backend contract, not ad hoc text.

PayPolicy

Fields:

id
companyId
currentVersionId
createdAt
updatedAt

PayPolicyVersion

Fields:

id
companyId
version
active
weekStartsOn
stackingStrategy
createdBy
createdAt

PayPolicyRule

Fields:

id
payPolicyVersionId
name
type
enabled
premiumPercent
conditionConfig
sortOrder
createdAt

PayCalculation

Fields:

id
attendanceId
shiftSessionId
payPolicyVersionId
snapshotStatus
totalRawSeconds
totalRawMinutesExact
totalBaseAmount
totalPremiumAmount
totalAmount
createdAt

PaySegment

Fields:

id
payCalculationId
start
end
payableSeconds
payableMinutesExact
payableMinutes
baseHourlyRate
appliedRulesSnapshot
snapshotStatus
stackingStrategy
effectivePremiumPercent
effectiveHourlyRate
baseAmount
premiumAmount
totalAmount

ShiftAttendance

Fields:

id
shiftSessionId
workerId
status
hourlyRate
breakMinutes
pauseMinutes
workedMinutes
calculatedSalary
paymentStatus
paidAt
joinedAt
approvedAt
payableStartTime
createdAt
updatedAt

PayoutRequest

Fields:

id
companyId
workerId
managerForemanId
currencyLabel
status
rawPayableMinutesTotal
payoutRoundedMinutesTotal
totalBaseAmount
totalPremiumAmount
exactCalculatedAmountTotal
payoutAmount
requestedAt
approvedBy
approvedAt
paidAt
createdAt
updatedAt

PayoutRequestItem

Fields:

id
payoutRequestId
attendanceId
shiftSessionId
rawPayableMinutes
payoutRoundedMinutes
hourlyRate
calculatedSalary
totalBaseAmount
totalPremiumAmount
roundedItemAmountExact
payoutAmount
createdAt
paidAt

Attendance Approval

- The approval endpoint is available only to FOREMAN and ADMIN.
- FOREMAN ownership is enforced in the service layer against ShiftSession.createdBy.
- FOREMAN access is scoped to shifts in their company.
- Attendance is loaded by both attendance id and shift session id, so a URL shift mismatch is returned as not found.
- Approval is allowed only while the shift is OPEN or ACTIVE.
- The only allowed approval transition is JOINED -> APPROVED.
- approvedAt is recorded using the current server time in UTC.
- payableStartTime is null for pre-start approvals and is set to approvedAt for ACTIVE-shift approvals.
- The optional hourly-rate override uses BigDecimal and is limited to non-negative values with two decimal places.

Attendance Query

- FOREMAN can list attendance only for an owned shift; ADMIN can list attendance for any shift.
- Attendance can be listed for OPEN, ACTIVE, CLOSED, CANCELLED, and DISCARDED shifts.
- The repository fetches attendance and worker in one query to avoid N+1 loading.
- Results are ordered by joinedAt ascending and then attendance id ascending.
- Controllers return attendance DTOs and never expose User entities or password hashes.
- Attendance DTOs expose payableStartTime, pauseState, pauseMinutes, workedMinutes, and calculatedSalary so active pause state and close-time salary results can be read without a summary endpoint.
- Attendance DTOs also expose the nullable ShiftSession.currencyLabel beside rate and salary data. A null is an unknown legacy label, not a client-side fallback instruction.
- Attendance DTOs expose paymentStatus where payroll status matters. Shift status and attendance approval status remain separate from payment status.
- Authorization to list attendance is separate from authorization to see worker PayCalculation audit snapshots. Only the owner FOREMAN receives an optional payCalculation DTO, and only for CLOSED, APPROVED attendance with finalized calculatedSalary and an existing persisted snapshot.
- ADMIN attendance DTOs omit payCalculation entirely. Non-final rows and legacy CLOSED APPROVED rows without a snapshot also omit it; legacy calculatedSalary remains authoritative. An existing degraded snapshot remains a returned PayCalculation with canonical UNAVAILABLE semantics, not a legacy absence.
- Attendance query services/controllers read persisted data only and must not calculate, backfill, or reconstruct a snapshot to populate the DTO. ADMIN REST/mobile worker-breakdown visibility remains deferred.

Worker Shift History

- Legacy `GET /api/v1/me/shifts` remains available to any authenticated user
  as the unchanged array compatibility contract; the new dashboard and WORKER
  Shifts use `/page`.
- The endpoint always filters by the current user's worker attendance records.
- WORKER, FOREMAN, and ADMIN all see only attendance where ShiftAttendance.worker.id equals the current user id.
- FOREMAN and ADMIN do not receive managed-shift attendance through this endpoint unless they also have their own attendance record.
- OPEN, ACTIVE, CLOSED, CANCELLED, and DISCARDED shifts are included.
- The endpoint reads persisted workedMinutes and calculatedSalary from ShiftAttendance and never recalculates salary.
- OPEN, ACTIVE, CANCELLED, DISCARDED, and unapproved attendance can return null workedMinutes and calculatedSalary.
- Authorization to read personal history is separate from PayCalculation audit-snapshot visibility. WORKER and FOREMAN may receive an optional payCalculation DTO only for their own CLOSED, APPROVED attendance with finalized calculatedSalary and an existing persisted snapshot; FOREMAN never receives managed-worker snapshots through this endpoint.
- ADMIN personal-history DTOs omit payCalculation entirely, even for the ADMIN's own permitted attendance rows. That omission does not remove or alter the other permitted persisted history fields, and ADMIN REST/mobile worker audit-breakdown visibility remains deferred.
- Non-final rows and legacy CLOSED APPROVED rows without a snapshot omit payCalculation; legacy calculatedSalary and its documented aggregate fallback remain authoritative. A degraded persisted snapshot returned to a permitted WORKER or FOREMAN caller has canonical UNAVAILABLE semantics, not legacy absence.
- History query services/controllers read persisted attendance and snapshot data only and must not calculate, backfill, or reconstruct a snapshot for the DTO.
- CLOSED approved attendance exposes paymentStatus so the worker can distinguish UNPAID, PAYMENT_REQUESTED, and PAID.
- The repository fetches attendance with shift in one query to avoid N+1 loading.
- The existing `GET /api/v1/me/shifts` contract remains an unpaged top-level JSON array with its existing body, order, authorization, and fields. It stays compatible while the backend pagination stage ships first and is not repurposed after mobile migration without a separate versioned deprecation decision.
- New clients use `GET /api/v1/me/shifts/page`. It returns the same item DTOs inside `{ items, nextCursor, hasMore }`; `limit` defaults to 20 and is restricted to 1..20. The opaque cursor represents the last immutable `(joinedAt, attendanceId)` sort key and continuations return strictly older rows in joinedAt-descending, attendance-id-descending order. Cursors are endpoint-specific and invalid cursors return 400 rather than restarting traversal.
- The dashboard requests `limit=5` from the page endpoint. The full list appends 20-row pages through `Load more` until `nextCursor` is null. A newer record arriving between calls does not displace or duplicate the strictly older continuation. Date search and all other search/filter parameters are deferred.
- DTOs expose shift and attendance fields only, never User entities, emails, password hashes, foremanHourlyRate, foremanWorkedMinutes, foremanPauseMinutes, or foremanSalary.
- DTOs include company name, nullable ShiftSession.currencyLabel, payableStartTime, pauseState for active shift display, and persisted pauseMinutes after close-time salary calculation.

### Worker weekly summary

Implement the approved [SPEC.md §4.6](SPEC.md#46-worker-dashboard-weekly-summary)
and [API contract](API.md#get-my-weekly-summary) after independent review
and owner integration of the docs. Add a dedicated WORKER-only read for
`GET /api/v1/me/weekly-summary` alongside personal history. Resolve the
authenticated worker, company, current policy and
server time once. Use a consistent read-only snapshot for context and
attendance so concurrent close, payment approval or policy changes cannot
produce mixed results. Keep this query independent of history pagination,
payout eligibility, pay calculation and policy editing.

- Resolve local week boundaries with the company IANA zone and current
  `weekStartsOn`. Convert each local start to an instant. Query the worker's
  current-company attendance joined to CLOSED shifts, with APPROVED
  attendance and `actualEndTime >= weekStart` and `actualEndTime < weekEndExclusive`.
  Detect missing end instants in this scope before filtering the interval.
- Project one row per attendance with stored minutes, settlement salary,
  payment status and shift currency snapshot. Avoid joins that multiply
  rows. Sum integer minutes and scale-2 decimals exactly. Group by exact
  label without case folding or database collation merging distinct strings.
  Track incomplete metrics and unknown labels explicitly as in §4.6.
- Return only period, minutes, per-label amounts and unknown-currency flag.
  No pay-policy DTO, other workers' data, foreman amounts or audit segments
  cross this boundary. Do not write, backfill, re-evaluate premiums or apply
  payout rounding. Preserve the existing history and payroll endpoints.

Foreman Managed Shifts

- Foreman-created shift lists should not be mixed into worker attendance history.
- `GET /api/v1/me/shifts` remains personal worker attendance history.
- `GET /api/v1/me/managed-shifts` supports the currently deployed Foreman mobile client only during the compatibility interval; the new dashboard and Shifts flow use `/page`.
- The endpoint is available only to FOREMAN and ADMIN.
- WORKER receives 403 Forbidden.
- FOREMAN sees shifts where ShiftSession.createdBy equals the current user id.
- FOREMAN managed-shift DTOs include companyId and companyName.
- ADMIN can call the endpoint and sees shifts where ShiftSession.createdBy equals the current user id. Because ADMIN cannot create shifts through the REST/mobile API, this is normally empty for admins. Full admin listing is deferred to Vaadin admin UI.
- The endpoint reuses ShiftSession service/repository logic and does not recalculate salary.
- The existing `GET /api/v1/me/managed-shifts` remains its current unpaged top-level JSON array with unchanged body, order, authorization, and fields for compatibility with the deployed mobile. It is not repurposed after mobile migration without a separate versioned deprecation decision.
- New clients use `GET /api/v1/me/managed-shifts/page`, whose envelope, `limit` 1..20 validation, invalid-cursor behavior, and `hasMore` invariant match the personal page endpoint. Its endpoint-specific opaque continuation key is `(createdAt, shiftId)` and returns strictly older records in createdAt-descending, shift-id-descending order. Dashboard requests 5; the full list appends 20-row pages through `Load more`. Search and date filtering are deferred.
- Response DTOs expose shift/session fields needed by the mobile dashboard and do not expose User entities, password hashes, company entity, createdAt, or updatedAt.
- Monetary shift/session DTOs include nullable ShiftSession.currencyLabel; a legacy null must be returned unchanged.
- Response DTOs include pauseState for the foreman's own personal pause plus any all-participant pause.
- foremanHourlyRate is included only for the owner FOREMAN in the REST/mobile MVP.
- ADMIN responses do not include foremanHourlyRate or foreman salary fields.

Admin User Management

- ADMIN role and role-based authorization remain supported in the backend.
- Public registration must continue to reject ADMIN accounts.
- Full ADMIN user management is deferred until after the mobile MVP.
- User management should be implemented through the Vaadin admin dashboard rather than mobile screens.
- Vaadin admin user management must keep business logic in services and protect routes by ADMIN role.

Salary Calculation

- SalaryCalculationService owns worked-minute and salary orchestration.
- PremiumPayCalculationService owns time segmentation, rule evaluation, premium stacking, and pay breakdown creation for worker attendance.
- ShiftSessionService.closeShift invokes SalaryCalculationService after locking the ShiftSession and before setting status CLOSED.
- Close locks all attendance rows for the shift with PESSIMISTIC_WRITE after locking the ShiftSession.
- Worker salary is calculated only for APPROVED attendance.
- JOINED, REJECTED, CANCELLED, and DISCARDED-shift attendance keep workedMinutes and calculatedSalary null.
- Short-shift close validation runs before salary calculation and before active pauses are auto-ended.
- A short-shift 409 warning leaves the shift ACTIVE.
- Discard locks ShiftSession, selected attendance rows for the shift, and active ShiftPauseInterval rows before marking the shift DISCARDED.
- For attendance approved before shift start, worker payable start is ShiftSession.actualStartTime.
- For attendance approved while the shift is ACTIVE, worker payable start is ShiftAttendance.payableStartTime/approvedAt.
- durationMinutes = minutes_between(worker payable start, actualEndTime).
- unpaidMinutes = attendance.breakMinutes + attendance.pauseMinutes.
- workedMinutes = max(0, durationMinutes - unpaidMinutes).
- When no premium rules apply, PayCalculation.totalAmount is computed from exact duration at audit calculation scale 8.
- When a frozen PayPolicy applies, PayCalculation.totalAmount remains the scale-8 audit total; ShiftAttendance.calculatedSalary is PayCalculation.totalAmount rounded once to scale 2 with RoundingMode.HALF_UP.
- calculatedSalary is the persisted currency-settlement value, not an independently rounded sum of segment amounts.
- attendance.pauseMinutes is calculated from the union of all-pause intervals and the worker's personal pause intervals, clipped to the worker payable interval.
- Salary uses ShiftAttendance.hourlyRate, including any attendance-specific approval override.
- ShiftAttendance.hourlyRate is the baseHourlyRate for premium pay.
- Premium rules apply only to payable work time after static break and dynamic pause deductions.
- Static break is applied after clipping the worker payable interval to payableStartTime/actualEndTime.
- Dynamic pause intervals are removed according to their actual timestamps first.
- Static break minutes are then deducted from the remaining payable intervals in chronological order, earliest to latest.
- Premium rules apply only to the remaining payable intervals after dynamic pause and static break removal.
- If static break exceeds the remaining payable duration, all payable intervals are removed and workedMinutes/calculatedSalary clamp to zero.
- This rule is deterministic and auditable.
- Future timed/manual breaks may replace aggregate earliest-first deduction, but the MVP uses earliest-first static break deduction.
- The close calculation pipeline is approved payable intervals -> payableStartTime/actualEndTime clipping -> dynamic pause removal by timestamp -> earliest-first static break deduction -> time segmentation -> rule evaluation -> stacking -> pay breakdown -> totals.
- Segmentation uses real instants/durations and company timezone-local boundaries. It must not subtract naive local hours across DST transitions.
- Segmentation splits work whenever rules may change: shift/payable interval start/end, midnight/day boundary, week boundary, company-local calendar-month boundary, TIME_OF_DAY start/end including ranges crossing midnight, DAY_OF_WEEK boundary, HOLIDAY date boundary, DAILY_OVERTIME threshold crossing, WEEKLY_OVERTIME threshold crossing, MONTHLY_OVERTIME threshold crossing, and pause/break-adjusted payable interval boundaries if needed by the implementation.
- ADD stacking sums all applicable percentage premiums against the base rate.
- HIGHEST_ONLY stacking applies only the highest applicable premium.
- DAILY_OVERTIME, WEEKLY_OVERTIME, and MONTHLY_OVERTIME consider all relevant approved payable intervals for the same worker and company in the policy day/week/company-local calendar month respectively.
- Authoritative final overtime calculation uses persisted/closing approved intervals. ACTIVE in-progress estimates are deferred and must be marked non-authoritative if added later.
- Daily, weekly, and monthly overtime threshold allocation is based on chronological payable interval order in the company/policy timezone. The monthly counter resets at local midnight on the first day of each month; 180 hours (`thresholdMinutes: 10800`) is a configurable example, not a fixed value.
- Ordering keys are payable interval/piece start, then attendancePayableStartTime falling back to payable interval start, then required stable DB/test id, then current flag only as the final deterministic fallback.
- shiftActualStartTime may be stored as metadata, but it must not drive overtime allocation before payable interval ordering.
- Previous finalized payable minutes come from CLOSED shifts only. Other ACTIVE shifts are excluded from authoritative final overtime context except the shift currently being closed.
- For the MVP, overtime calculation for a closing shift uses that shift's frozen PayPolicy version and includes previous finalized payable minutes in the same company timezone period as context.
- Closing a later shift must not rewrite older finalized PayCalculation rows.
- Existing finalized closed calculations are not automatically reopened/recalculated in the MVP.
- Therefore teams should close shifts in chronological order for exact overtime allocation until batch recalculation is added.
- PayCalculation stores totalRawSeconds, totalRawMinutesExact, totalBaseAmount, totalPremiumAmount, totalAmount, and PaySegment rows.
- PayCalculation.snapshotStatus is COMPLETE only when all persisted segment applied-rule snapshots are readable and complete; it is UNAVAILABLE when any is unavailable.
- totalRawSeconds and totalRawMinutesExact are backend-calculated audit fields.
- PayCalculation.totalBaseAmount, totalPremiumAmount, and totalAmount are persisted audit calculation amounts at decimal scale 8.
- PaySegment stores start, end, payableSeconds, payableMinutesExact, payableMinutes, baseHourlyRate, appliedRules snapshots, snapshotStatus, stackingStrategy, effectivePremiumPercent, effectiveHourlyRate, baseAmount, premiumAmount, and totalAmount.
- payableSeconds and payableMinutesExact are backend-calculated audit fields.
- payableMinutes is display-oriented integer minutes. Amount math uses seconds/exact duration, not payableMinutes.
- PaySegment.baseAmount, premiumAmount, and totalAmount are persisted audit calculation amounts at decimal scale 8. Premium calculation computes each segment once from seconds/exact duration at this scale and must not currency-round individual segment amounts to scale 2.
- Persisted calculation headers are sums of persisted segments. The following hold exactly at scale 8: totalBaseAmount = sum(segment baseAmount), totalPremiumAmount = sum(segment premiumAmount), totalAmount = totalBaseAmount + totalPremiumAmount, and totalAmount = sum(segment totalAmount).
- PaySegment.snapshotStatus is COMPLETE when its appliedRulesSnapshot JSON is readable and complete; then the API returns the complete appliedRules list, which may be empty only when no rules applied. If that JSON is invalid or unreadable, snapshotStatus is UNAVAILABLE and API appliedRules is null, never an empty list; the backend logs/observes the persistence corruption while retaining readable duration/money fields. Clients must not infer that premium rules were absent or recalculate amounts.
- A legacy APPROVED attendance in a CLOSED shift with no PayCalculation is not an UNAVAILABLE snapshot: its persisted calculatedSalary is authoritative, its fallback totalBaseAmount equals calculatedSalary, its totalPremiumAmount is 0, and no PayCalculation is backfilled or recalculated.
- Static break example with no pauses: for a 20:00-04:00 local shift and static break 60, remove 20:00-21:00 local payable time before premium rule evaluation.
- Static break example with a pause: for a 20:00-04:00 local shift, dynamic pause 22:00-22:30, and static break 60, remove 22:00-22:30 first, then remove 60 minutes from the earliest remaining payable time.
- Foreman salary is calculated separately from worker attendance.
- Foreman salary does not use premium rules in the initial implementation.
- The backend must not create a ShiftAttendance row for foreman salary.
- Foreman salary uses ShiftSession.foremanHourlyRate.
- foremanDurationMinutes = minutes_between(actualStartTime, actualEndTime).
- foremanUnpaidMinutes = ShiftSession.defaultBreakMinutes + ShiftSession.foremanPauseMinutes.
- foremanWorkedMinutes = max(0, foremanDurationMinutes - foremanUnpaidMinutes).
- foremanPauseMinutes is calculated from the union of all-pause intervals and the foreman's personal pause intervals.
- foremanSalary = foremanWorkedMinutes / 60 * ShiftSession.foremanHourlyRate.
- foremanSalary is stored or returned with scale 2 and RoundingMode.HALF_UP.
- Static defaultBreakMinutes is optional and defaults to 0.
- Dynamic pauses are separate from defaultBreakMinutes.
- Overlapping pause intervals must not be double-counted.
- Static break minutes, or static break plus effective pause minutes, that exceed the payable duration clamp paid minutes and
salary to zero for workers and the private foreman salary.
- CANCELLED and DISCARDED shifts do not calculate salary.
- No client should calculate worker or foreman salary.
- Mobile must not calculate actual premium pay, rule matches, overtime, or pay breakdown totals. The separately permitted Company-default single-rule editor example is illustrative configuration feedback, not a payable calculation.
- Close fails with 409 if actualStartTime is missing or salary inputs are negative where request validation normally prevents
them.
- Close is transactional: when salary validation fails, the shift remains ACTIVE and attendance salary fields are not written.
- Close initializes approved worker attendance paymentStatus as UNPAID. It does not create payout requests.

Pay Policy Validation

- Enabled PayPolicyRule rows must have valid conditionConfig for their type.
- Invalid policy configs return 400 Bad Request with field errors.
- premiumPercent must be a decimal from 0.0000 to 1000.0000 inclusive.
- premiumPercent supports a maximum scale of 4 decimal places.
- Invalid premiumPercent values return 400 validation errors.
- 0 is allowed to support temporary/no-op enabled rules.
- TIME_OF_DAY requires local start and end times; start and end cannot be equal.
- TIME_OF_DAY may cross midnight.
- DAILY_OVERTIME, WEEKLY_OVERTIME, and MONTHLY_OVERTIME thresholds are stored as integer minutes. UI may accept decimal hours and convert to minutes.
- Overtime thresholds must be greater than 0.
- DAY_OF_WEEK supports any weekday set, not hardcoded Saturday/Sunday.
- HOLIDAY requires explicit local dates and may include optional labels.
- Updating policy creates a new version and does not mutate old versions.

Payroll Requests

- Payroll status is separate from ShiftSession.status. Do not add PAID or NOT_PAID to ShiftStatus.
- ShiftSession.status values are OPEN, ACTIVE, CLOSED, CANCELLED, and DISCARDED.
- CANCELLED is pre-start cancellation. DISCARDED is an active short shift that the foreman explicitly chose not to save.
- ShiftAttendance.paymentStatus values are UNPAID, PAYMENT_REQUESTED, and PAID.
- PayoutRequest.status values for the MVP are PENDING and APPROVED.
- REJECTED and CANCELLED are future statuses and should not be exposed without a later docs update.
- Worker payable attendance listing reads only the current worker's APPROVED attendance on CLOSED shifts with paymentStatus UNPAID.
- Legacy payable attendance without a PayCalculation uses its persisted calculatedSalary as the payout basis. Its item totalBaseAmount equals calculatedSalary, totalPremiumAmount is 0, and an optional payCalculation/detailed breakdown is null or absent according to the DTO convention.
- DISCARDED shift attendance is never payable.
- Payout request preview accepts explicit attendanceIds and returns the same total/item calculation shape as create without persistence.
- Preview uses the same validation and authorization as create, including duplicate attendanceIds returning 400 Bad Request.
- Preview does not insert PayoutRequest rows, does not insert PayoutRequestItem rows, and does not change ShiftAttendance.paymentStatus.
- Preview is non-binding. Create always revalidates and recalculates server-side before persisting.
- Mobile selected totals must come from preview responses and must not be summed or calculated locally.
- Payout request creation accepts explicit attendanceIds, matching the mobile checkbox/calendar selection model.
- Payout request creation rejects duplicate attendanceIds with 400 Bad Request. It must not silently de-duplicate IDs.
- Payout request creation locks selected ShiftAttendance rows with PESSIMISTIC_WRITE before validating and updating paymentStatus.
- Selected attendance must belong to the current worker, the worker's current company, CLOSED shifts, and APPROVED attendance.
- Selected attendance must have workedMinutes and calculatedSalary already persisted.
- Already PAID attendance cannot be requested again.
- PAYMENT_REQUESTED attendance cannot be included in another pending request.
- For the MVP, all selected attendance records in one payout request must belong to shifts created by the same foreman.
- A selected attendance with null ShiftSession.currencyLabel is an unknown legacy record and is rejected with a clear 409 conflict; current company settings must not be used to relabel it.
- All selected attendance records must have exactly the same non-null ShiftSession.currencyLabel. Mixed labels are rejected with `MIXED_CURRENCY_LABELS` so no aggregate combines differently labelled money. Labels compare exactly as the preserved post-boundary-trimming code-point sequence stored at creation; there is no case normalization or conversion.
- On successful creation, PayoutRequest stores companyId, workerId, managerForemanId, non-null currencyLabel, PENDING status, requestedAt, total raw payable minutes, total rounded payable minutes, scale-8 audit totalBaseAmount and totalPremiumAmount, scale-2 totalCalculatedSalary/exactCalculatedAmount, and total whole-number payout amount.
- PayoutRequestItem snapshots attendanceId, shiftSessionId, rawPayableMinutes, payoutRoundedMinutes, hourlyRate, currency-settlement calculatedSalary, scale-8 audit base and premium totals when exposed, roundedItemAmountExact, payoutAmount, and enough pay calculation reference/snapshot data for audit. It does not duplicate currencyLabel: the parent PayoutRequest label is authoritative because the mixed-label invariant makes a single request label sufficient.
- Payout preview, creation, list, and approval all use the legacy fallback item values and never create a PayCalculation retrospectively or recalculate legacy salary.
- Snapshot item fields preserve what the worker requested even if future shift or rate data changes.
- Company currencyLabel changes affect only future shifts. Payout read paths return the persisted request label and never substitute the current company label, convert amounts, or backfill legacy labels. PayoutRequest rows created before the migration retain nullable currencyLabel for historical transparency.
- For premium-aware attendance, payoutAmount is based on stored backend calculatedSalary / premium-aware item amount according to the backend payroll service.
- Rounded minutes remain informational/audit fields for payout rules and display, but they must not rescale or recalculate premium-aware salary on mobile.
- Payout preview, create, list, and approve responses expose request-level aggregate totalBaseAmount, totalPremiumAmount, totalCalculatedSalary/exactCalculatedAmount, and payoutAmount when their DTO examples include premium totals.
- PayoutRequestService sets selected attendance paymentStatus to PAYMENT_REQUESTED in the same transaction that creates the request and items.
- Foreman managed payout listing returns only requests for the foreman's current company where managerForemanId equals the current user id.
- Foreman approval locks the PayoutRequest and its selected ShiftAttendance rows.
- Foreman can approve only PENDING requests where every selected attendance still has paymentStatus PAYMENT_REQUESTED.
- Approval sets PayoutRequest.status to APPROVED, approvedBy, approvedAt, paidAt, each item paidAt, and each selected ShiftAttendance.paymentStatus to PAID.
- For the MVP, paidAt equals approvedAt because approval is the payment-completion event.
- Future payment processing may separate approvedAt from paidAt.
- A database uniqueness constraint should prevent an attendance record from appearing in more than one payout request. If future reject/cancel re-request flows are added, replace this with a partial uniqueness rule for active request statuses.

Payroll Rounding

- PayrollRoundingService owns payout rounding and whole-number payout amount calculation.
- Backend is the source of truth for payroll rounding.
- Mobile must not calculate salary, premium pay, overtime, rounded payable minutes, or payout amounts.
- rawPayableMinutes is ShiftAttendance.workedMinutes from the close flow.
- calculatedSalary is the persisted currency-settlement amount from the close flow. For policy-based attendance it is PayCalculation.totalAmount rounded once to scale 2 with RoundingMode.HALF_UP.
- payoutRoundedMinutes is rawPayableMinutes rounded to the nearest 5 minutes with half-up midpoint behavior.
- rawPayableMinutes 0 produces payoutRoundedMinutes 0.
- Any non-zero rawPayableMinutes that would otherwise round to 0 produces payoutRoundedMinutes 5.
- For non-premium attendance, roundedItemAmountExact = payoutRoundedMinutes / 60 * hourlyRate.
- For premium-aware attendance, payout basis is stored attendance.calculatedSalary according to the backend payroll service.
- Rounded minutes remain informational/audit fields for payout rules and display, but they must not rescale or recalculate premium-aware salary on mobile.
- Mobile must not derive payout totals locally.
- payoutAmount is whole-number money with no cents, calculated per attendance item by the backend payroll service using RoundingMode.CEILING.
- Because payout values are non-negative, CEILING rounds any fractional currency amount up to the next whole unit.
- Item totalBaseAmount and totalPremiumAmount are scale-8 audit component totals from the calculation snapshot; request component totals are sums of persisted item audit components.
- Item calculatedSalary is the persisted currency-rounded attendance salary. exactCalculatedAmount is the existing request-level response name for totalCalculatedSalary and sums persisted item calculatedSalary values; payoutAmount sums persisted item payoutAmount values.
- Audit component totals and currency-settlement calculatedSalary/payout totals are distinct views and need not be identical when a rounding delta exists.
- Preview, create, list, and approve responses include request-level aggregate totalBaseAmount, totalPremiumAmount, exactCalculatedAmount, and payoutAmount when their examples show premium totals.
- Examples for payoutRoundedMinutes: 0 -> 0, 1 -> 5, 4 -> 5, 5 -> 5, 7 -> 5, 8 -> 10, 11 -> 10, 13 -> 15, 25 -> 25, 28 -> 30.
- If product later requires 25 -> 30, that is a different upward-rounding rule and needs an explicit docs change.

Payroll Privacy

- Worker sees only own payroll data.
- Worker never receives foremanHourlyRate, foremanWorkedMinutes, foremanPauseMinutes, or foremanSalary.
- Foreman sees worker payout requests only for their company and managed shifts.
- Payroll DTOs must not expose User entities, password hashes, or unrelated company data.
- Foreman payroll DTOs expose worker identity fields, selected shifts/days, raw hours/minutes, exact calculated amount / totalCalculatedSalary, totalBaseAmount, totalPremiumAmount, rounded payable minutes, and whole-number payout amount needed to approve the request.
- Mobile payout request cards for workers and foremen display raw payable time, whole-number payout amount, status, and selected days/items enough for audit.
- Mobile payout request cards hide exact calculated amount and rounded payable minutes unless a later detailed audit view is added.

Pause System

- Pause tracking is implemented for ACTIVE shifts.
- Pause is separate from static defaultBreakMinutes.
- WORKER can start and stop pause only for themselves.
- WORKER personal pause requires approved attendance on the ACTIVE shift.
- FOREMAN can start and stop self pause on their own active shift.
- FOREMAN can start and stop global pause for everyone on their own active shift.
- ADMIN cannot pause through the REST/mobile API.
- Pause endpoints are `POST /api/v1/shifts/{shiftId}/pauses/me/start`, `POST /api/v1/shifts/{shiftId}/pauses/me/end`, `POST /api/v1/shifts/{shiftId}/pauses/all/start`, and `POST /api/v1/shifts/{shiftId}/pauses/all/end`.
- Pause start/end returns 409 unless the shift status is ACTIVE.
- Duplicate active pause start for the same target/scope returns 409.
- Ending a pause with no active interval for that target/scope returns 409.
- ShiftPauseInterval stores shift, scope, user for PERSONAL pauses, startedAt, and endedAt.
- ALL pause intervals have no user and affect every paid participant on the shift.
- ALL pause intervals affect late workers only from their payable start onward.
- Pause status must be visible in mobile dashboards and details.
- Worker views show whether the worker is paused or global pause is active.
- Foreman views show global pause status, foreman self pause status, and worker pause status.
- Close auto-ends active pause intervals at actualEndTime before salary calculation.
- Discard auto-ends active pause intervals at discardedAt for audit only and does not feed those intervals into salary or payroll calculation.
- Salary calculation merges all applicable pause intervals as a union to avoid double-counting overlaps.
- Salary calculation consumes backend pause data; clients never calculate pause-adjusted salary.

Shift Summary

- ShiftSessionService owns summary business rules.
- Summary is available only for CLOSED shifts.
- FOREMAN can get summary only for a shift they created.
- ADMIN can get worker summary for any shift.
- Summary reads persisted ShiftAttendance.workedMinutes and ShiftAttendance.calculatedSalary.
- Summary does not recalculate worker or foreman salary.
- Summary includes only APPROVED attendance.
- Summary is not available for CANCELLED or DISCARDED shifts.
- The repository fetches approved attendance with worker in one query to avoid N+1 loading.
- Workers are ordered by worker lastName, firstName, and worker id.
- totalWorkers is the count of included attendance rows.
- totalSalary is the sum of included worker calculatedSalary values with scale 2.
- Summary totalBaseAmount and totalPremiumAmount are scale-8 audit component sums. They need not add up to totalSalary because totalSalary sums once-per-attendance currency-rounded calculatedSalary values.
- If approved attendance is missing workedMinutes or calculatedSalary, summary returns a conflict.
- Summary DTOs expose worker identity fields but never expose User entities or password hashes.
- Summary DTOs expose the nullable ShiftSession.currencyLabel next to the shift's money values; a legacy null must be returned unchanged.
- Worker summary remains based on approved ShiftAttendance rows.
- Worker summary exposes pauseMinutes for approved closed attendance.
- Only the owner FOREMAN receives worker PayCalculation breakdowns in the summary DTO, and only for CLOSED, APPROVED worker rows with finalized calculatedSalary and an existing persisted snapshot. A degraded persisted snapshot is returned with canonical UNAVAILABLE semantics; legacy rows without a snapshot omit payCalculation and keep their persisted salary plus legacy aggregate fallback authoritative.
- Summary services/controllers read persisted data only and must not calculate, backfill, or reconstruct a PayCalculation snapshot. ADMIN REST/mobile summary responses omit payCalculation entirely; authorization to read the summary's worker rows does not grant audit-snapshot visibility.
- Foreman private salary fields are separate from worker rows: foremanWorkedMinutes, foremanPauseMinutes, foremanHourlyRate, and foremanSalary.
- Foreman salary fields are returned only to the owner FOREMAN.
- WORKER never receives foreman salary fields.
- ADMIN REST/mobile MVP does not receive foreman salary fields; future ADMIN/Vaadin visibility can be decided later.

Concurrency Control

- Company creation, company join, shift join, start, cancel, close, discard, approval, and pause start/end run inside transactions with pessimistic write locks where state can change concurrently.
- ShiftSession is locked by id for start, cancel, close, discard, and approval.
- ShiftSession is locked by joinCode for worker join.
- ShiftAttendance is locked by attendance id and shift id for approval.
- ShiftAttendance is locked by shift id during close before salary fields are updated.
- ShiftPauseInterval rows are locked during close before active intervals are auto-ended and salary deductions are calculated.
- Operations that require both rows always lock ShiftSession first and ShiftAttendance second.
- Concurrent approvals serialize so only the first JOINED -> APPROVED transition succeeds.
- Start serializes with join and approval; operations that observe ACTIVE status can still create late joins or approve pending attendance under the ACTIVE rules.
- Cancel serializes with join, approval, start, and close, preventing worker joins and lifecycle transitions after the shift becomes CANCELLED.
- Close serializes concurrent lifecycle transitions and prevents duplicate successful close operations.
- Discard serializes with close, pause start/end, join, and approval; only the first terminal transition can succeed.
- Pause start/end locks ShiftSession first and then active pause intervals so pause operations serialize with close and lifecycle state changes.
- Payout request preview does not persist changes but still validates against current attendance state.
- Payout request creation locks selected ShiftAttendance rows before inserting request items and setting paymentStatus to PAYMENT_REQUESTED.
- Payout request approval locks PayoutRequest first and selected ShiftAttendance rows second before setting paymentStatus to PAID.
- Concurrent payout request creation for the same attendance serializes so only the first request succeeds.
- Concurrent approval for the same payout request serializes so only the first PENDING -> APPROVED transition succeeds.
- Confirmed-email and password mutations serialize on the user credential
  version. Only the first mutation with the expected old version commits; a
  concurrent loser returns 409 `CREDENTIAL_VERSION_CONFLICT` without changing
  credentials or issuing a token. The concrete database locking strategy is
  intentionally not prescribed.

4. Database

Use PostgreSQL.

Use Flyway for database migrations.

Do not manually change database schema without Flyway migration.

Migration files should be placed in:

backend/src/main/resources/db/migration/

Example:

V1__create_users_table.sql
V2__create_shift_sessions_table.sql

5. Authentication

Use JWT authentication.

Login flow:

User sends email and password.
Backend validates credentials.
Backend returns a JWT containing the persisted user credential version.
Mobile app stores the access token only in OS-backed protected storage. It has
no unprotected AsyncStorage fallback; legacy fallback-only tokens are deleted
and require login again.
Mobile app sends token in Authorization header.
Every protected request loads the user and rejects a token whose credential
version or role no longer matches persisted state. Password change and
confirmed email change increment the credential version and return a
replacement token only to the current caller, so every older token is revoked.
JWT expiration remains enabled.
Default MVP JWT/session lifetime should be 8 hours.
Mobile restores a stored session by calling GET /api/v1/users/me.
Future biometric unlock or refresh-token/long-lived session support can be added later.

Header:

Authorization: Bearer <token>

6. Authorization

Roles:

WORKER
FOREMAN
ADMIN

Authorization rules:

WORKER:
- own profile
- update own first and last name through `PUT /api/v1/users/me`
- read, start, confirm, resend, or cancel their own current-password-initiated email verification flow
- change their own password with current-password confirmation; confirmed email and password changes revoke older credential versions
- join company
- own shifts
- join OPEN shifts and ACTIVE shifts in their company
- pause/resume self on ACTIVE shifts where they have approved attendance
- list own payable CLOSED attendance
- create payout requests for own CLOSED, APPROVED, UNPAID attendance
- list own payout requests

FOREMAN:
- update own first and last name through `PUT /api/v1/users/me`
- request own email/password changes through the same separate self-service endpoints and constraints as WORKER
- create own company
- get and update own Company Settings through `GET`/`PUT /api/v1/me/company`
- create shift
- manage own shifts
- approve attendance
- cancel own OPEN shifts before start
- save or discard own short ACTIVE shifts after backend short-shift validation
- pause/resume self and global pause on own ACTIVE shifts
- see shift summaries
- list payout requests for their company and managed shifts
- approve PENDING payout requests for their company and managed shifts

ADMIN:
- no mobile-MVP own name/email/password update endpoints
- read shift detail, list/approve attendance, and read worker data within shift summaries through REST where implemented
- no REST/mobile shift create/start/close/cancel/pause access
- no REST/mobile payout request creation or approval access for the MVP
- no REST/mobile Company Settings or Pay Policy access for the MVP
- user management after mobile MVP through Vaadin
- no mobile admin flow

7. Mobile Architecture

The mobile app should use:

React Native
Expo
TypeScript

Recommended structure:

mobile/
  src/
    api/
    screens/
    components/
    navigation/
    store/
    types/
    utils/

Mobile Presentation Architecture

The presentation dependency direction is:

production screen or prototype adapter -> shared view -> components and theme tokens

Typed API clients, auth/data contexts, and navigation types remain outside that
visual dependency chain. Screens compose them; shared presentation components
must not call backend endpoints, own authorization, or duplicate domain logic.

- `src/utils/theme.ts` is the source for semantic colors, typography, spacing,
  radii, control dimensions, and status palettes defined by
  `docs/UI_DESIGN_SYSTEM.md`. New raw color literals or repeated ad hoc visual
  dimensions must not be scattered through screen files.
- Evolve the current `Screen`, `Button`, `FormField`, `StatusBadge`,
  `StateMessage`, `SegmentedControl`, shift-card, and payout-card components.
  Current canonical shared patterns also include `ScreenHeader`, `Card`,
  `AppIcon`, `SectionHeader`, `ActionTile`, `IdentityHeader`, `CompanySummary`,
  `Metric`, `SettingGroup`, `EmptyState`, `Feedback`, `InfoButton`, and
  `InfoBottomSheet`. See `docs/UI_DESIGN_SYSTEM.md` for the component contracts.
- Add or evolve a presentation abstraction only when a pattern genuinely
  repeats and the abstraction removes screen-level duplication. Presentation
  components do not fetch data, implement domain validation or calculations,
  or change navigation, permissions, or business behavior.
- Formatting helpers own presentation-only locale, timezone, money-label,
  duration, nullable-value, and approved status-copy formatting. They display
  returned values and must not calculate salary, premiums, overtime, rounded
  payroll minutes, payout totals, or historical labels.
- Numeric money is formatted with the device locale as a decimal and followed
  by the exact persisted `currencyLabel`. The label is opaque text. A null
  historical label remains explicitly unavailable; a missing amount never
  becomes zero.
- Formatting keeps scale-2 currency-settlement values, whole-number payout
  values, and scale-8 calculation-audit fields distinct. Audit helpers configure
  up to eight fraction digits explicitly and display the returned field without
  relying on locale-formatting defaults, re-summing segments, or reconciling it
  to the separately returned settlement value.
- Company-domain date/time display uses a returned Company/PayPolicy timezone
  where available, or authenticated current-company timezone for its records.
  If neither is available, device timezone is an explicit display fallback
  only and never policy-boundary authority.
- The role shells provide Dashboard, Shifts and Payroll.
  WORKER adds a Settings action in the bottom bar. FOREMAN retains empty More
  and a separate Settings button. Each dashboard reads its role `/page`
  endpoint with `limit=5`. Each Shifts destination reads the same role
  `/page` endpoint with `limit=20` and appends older records through
  `Load more`. The endpoints without `/page` remain
  unchanged JSON-array compatibility contracts only during the backend-first
  interval. Both roles can open Own Settings from their company gate
  and return with the draft intact. FOREMAN-only Company Settings and nested
  Pay Rules appear only after company creation.
  Existing detail and mutation screens remain native-stack destinations with
  their current back behavior. Typed navigation, role gates, and existing
  transition ownership remain authoritative; no ADMIN or legal route follows
  from the visual reference.
- Existing contexts and screen coordinators retain loading, refresh, mutation,
  stale-response, focus, and unmount ownership. A visual component may render
  those states but must not weaken their sequencing.
- In particular, preserve Company Settings load sequencing and unmount guards,
  Create Shift's settings sequence and user-edit guards, Worker Payroll's
  mutation/selection-preview coordination, and Pay Rules' focus-generation,
  freshness, queued-load, and stale-callback coordinator.
- Accessibility and layout behavior are architectural requirements: safe-area
  and keyboard handling, scroll reachability, large font scaling, long-text
  wrapping, accessible roles/names/states, and minimum touch targets belong in
  shared primitives where possible.

The backend remains the source of truth for business and calculated data. The
only permitted client-side monetary illustration is the canonical Pay Rules
single-rule preview using Company.defaultWorkerHourlyRate; it is not a payable
result. Presentation work does not change DTOs or contracts unless a separate
canonical docs change is approved first.
API Layer

All backend calls should be inside:

src/api/

Do not call fetch directly from screen components.

Screen Inventory and Navigation Boundary

The production navigation target uses typed React Navigation native stacks
and role-specific bottom tabs. The auth stack contains Login, Register,
registration verification and Forgot password. The root session decision
renders Restore Session or Unsupported Role as needed. Company gates use
JoinCompany or CreateCompany with access to Own Settings.

- WORKER tabs host Worker Dashboard, My Shift History and Worker Payroll.
  Replace the existing WORKER More entry in `AppNavigator.tsx` with a
  labelled Settings action. Open the stack's `OwnSettings` above the active
  tab without selecting a new tab or resetting history. Preserve the opener
  and restore keyboard or TalkBack focus on Back. Clear touch-only focus.
  Join Shift and Worker Shift Details remain stack routes.
- FOREMAN tabs host Foreman Dashboard, managed Shifts, Foreman Payroll
  Requests and empty More. Create Shift, Foreman Shift Details, Shift Summary,
  Own Settings, Company Settings and Pay Rules use the stack.
- WORKER Shifts uses `GET /api/v1/me/shifts/page`, FOREMAN Shifts uses
  `GET /api/v1/me/managed-shifts/page`. Preserve the legacy array endpoints
  for compatibility.

The existing shell is implemented. Preserve the original separate Shifts
and More gates before its final acceptance in [Milestone 8.1](TASKS.md#milestone-81-mobile-ui-design-system-and-screen-migration).
Verify the changed WORKER navigation under [Design in Code](TASKS.md#design-in-code).
See [MOBILE_UX.md](MOBILE_UX.md) for behavior and
[UI_DESIGN_SYSTEM.md](UI_DESIGN_SYSTEM.md) for composition.

### Design in Code prototype

The isolated project, Gallery and Playground are in design. The approved
A3 Demo is a local revision on `2e6b3f4` identified by the source manifest
in [UI_DESIGN_SYSTEM.md](UI_DESIGN_SYSTEM.md#worker-dashboard). Keep the
[process rules](DOCS_POLICY.md#design-in-code) for further experiments.

- Use a nested Expo project in `mobile/prototype/` with its own `package.json`
  (`main` points to `index.tsx`) and `app.json`. Its `index.tsx` calls
  `registerRootComponent(PrototypeApp)`. Keep production `expo/AppEntry`
  and `App.tsx` separate. The prototype runs without Spring Boot, PostgreSQL,
  API requests, real login, session restore, `AuthProvider` or `AppNavigator`.
- From `/home/oleksandr/Projects/design/mobile`, target `npm run prototype`
  on port 8082 using `expo start ./prototype --go --port 8082`.
  Verify CLI support and port availability. Share `mobile/node_modules` in
  that worktree. Check Metro access to `mobile/src`, matching React and React
  Native resolution from both roots, one React instance in the graph, Android
  Expo Go startup and Fast Refresh after a shared component edit. Keep any
  necessary Metro adjustments local to the prototype.
- Design Gallery selects WORKER or FOREMAN, screen and typed scenario. Support
  full-screen preview, local actions and transitions, Android Back and Reset
  to initial state. Mark unimplemented transitions explicitly. Design System
  Playground is a Gallery section for isolated colors, typography, components
  and states using the same implementations as the screens.
- Keep typed Mock Data, scenarios and their adapters in `mobile/prototype/`.
  Use synthetic values and check DTO-compatible fixtures against current types.
  A prototype adapter and the production screen supply the same typed props
  and callbacks to a shared presentation view in `mobile/src/`, starting with
  `WorkerDashboardView`. The view imports no API, AuthContext, Gallery or
  Mock Data. Production screens retain hooks, role checks, async coordination,
  stale-response guards and API calls.
- Forbid direct and indirect `src → prototype` dependencies, including
  re-exports. Inspect the production entry's module graph, source map and
  bundled assets in a local Android production export to a temporary directory.
  Check resources explicitly because production `app.json` uses
  `assetBundlePatterns: ["**/*"]`. Verify that no prototype modules, scenarios
  or assets ship. Record evidence and outstanding checks without publishing.

After approval and integration of the reviewed docs and Backend contract,
the owner transfers the approved UI by SHA. Transfer `Button.tsx` with its
test separately from `WorkerDashboardView.tsx`, `WorkerDashboardShift.tsx`
and the Evour mark. Verify the portable files against the approved manifest.
Place the mark in production assets and pass it through props. Keep Gallery,
Playground, `DashboardPreview`, fixtures, adapters and launch files in design.

The production screen owns authenticated reads, refresh, navigation, logout,
motion preferences and focus restoration. Keep history and weekly summary
in separate request states. Scope responses to the active user and company
and guard each against superseded requests, unmount and session changes.
Pass typed display data and callbacks to the shared view. Adapt its demo
summary props to handle empty, unavailable and multi-label results. Keep
the existing history hook's ordering and refresh behavior. Follow
[TASKS.md](TASKS.md#design-in-code) for review and acceptance.

8. Infrastructure

Use Docker Compose for local development.

Main services:

postgres
backend

Mobile app can connect to local backend during development.

Deployment model:

- Build and deploy one backend artifact/container that contains both the REST API and Vaadin admin UI.
- PostgreSQL remains a separate service.
- Mobile app continues to consume the REST API.
- The admin dashboard is served by the backend application; no separate web-admin frontend artifact is planned for the MVP.

9. Development Workflow with Codex

Recommended agents:

Root Codex session:
- architecture
- documentation
- task planning

Backend Codex session:
- Spring Boot backend and Vaadin admin UI

Mobile Codex session:
- React Native app

Infra Codex session:
- Docker and deployment

Review Codex session:
- security review
- API review
- test coverage review

10. Important Rule

The backend API is the contract between backend and mobile.

Whenever backend API changes, update:

docs/API.md
mobile API client
backend tests

11. Tests Needed For Payroll Implementation

Backend tests should cover:

- close initializes approved CLOSED attendance with paymentStatus UNPAID
- payable attendance list returns only the current worker's CLOSED, APPROVED, UNPAID attendance
- worker cannot list or request payout for another worker's attendance
- worker cannot request attendance outside their company
- worker cannot request OPEN, ACTIVE, CANCELLED, DISCARDED, unapproved, PAID, or PAYMENT_REQUESTED attendance
- preview and create reject duplicate attendanceIds with 400 Bad Request
- preview returns selected totals and item calculations without creating requests or mutating attendance
- worker cannot create a payout request with attendance managed by multiple foremen in the MVP
- create revalidates and recalculates after preview before persisting
- payout request creation snapshots exact calculated amount, rounded payable minutes, and whole-number payout amount
- payout request creation sets selected attendance to PAYMENT_REQUESTED transactionally
- foreman sees only payout requests for their company and shifts they created
- foreman cannot approve another foreman's or another company's payout request
- approval requires PENDING request and PAYMENT_REQUESTED attendance
- approval sets request status APPROVED, approvedAt, paidAt, item paidAt, and attendance paymentStatus PAID
- rounding cases: 0 -> 0, 1 -> 5, 4 -> 5, 5 -> 5, 7 -> 5, 8 -> 10, 11 -> 10, 13 -> 15, 25 -> 25, 28 -> 30, fractional money rounded with CEILING
- short-shift close returns SHORT_SHIFT_REQUIRES_DECISION before mutation when actual duration is 0 or less than 15 minutes
- saving a short shift with saveShortShift true closes normally and initializes payroll
- discarding a short shift sets DISCARDED and excludes attendance from salary, summary, payable attendance, preview, and payout requests
- concurrent create/approve attempts do not duplicate payout request items or double-pay attendance
