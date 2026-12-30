# ShiftPay API Draft

This document describes the first draft of the ShiftPay backend API.

The API is not final. It should be updated whenever endpoints change.

Base path:

/api/v1

Health Check
GET /api/v1/health

No authentication required.

Response:

{
"status": "UP"
}

OpenAPI and Swagger UI

No authentication required.

OpenAPI JSON:

GET /v3/api-docs
GET /v3/api-docs/**

Swagger UI:

GET /swagger-ui.html
GET /swagger-ui/**

Local Swagger UI URL:

http://localhost:8080/swagger-ui/index.html

Swagger UI supports JWT authentication through Authorize with a Bearer token.
Business endpoints keep their normal JWT and role-based authorization rules.
 
 
1. Authentication
Register
POST /api/v1/auth/register

No authentication required.

Public registration supports only the WORKER and FOREMAN roles. ADMIN accounts cannot be created through this endpoint.
New WORKER and FOREMAN accounts reserve their normalized email immediately but remain unverified until the owner confirms a code sent to that inbox. Registration never creates a session. Existing accounts at rollout are treated as verified; a later confirmed change of email already proves control of the new inbox. The backend enforces uniqueness on the normalized email in the database, including unverified accounts, and handles concurrent registrations without creating duplicates. Normalization is the existing `String.trim()` plus `Locale.ROOT` lowercase rule. Before adding the unique constraint, the migration must detect historical accounts whose addresses collide under this normalization and stop with operator-only diagnostics identifying the conflicting accounts. An operator must review and resolve each collision manually before rerunning the migration; it must not merge accounts or arbitrarily rewrite addresses. Public API errors must never reveal another user's address.
Public registration is limited to 20 attempts per rolling 60 minutes per trusted client IP, including duplicate-address attempts. The backend applies this before persisting a user; 429 `REGISTRATION_RATE_LIMITED` includes a whole-second `Retry-After`. A trusted proxy configuration determines the client IP; untrusted forwarded headers are ignored. Email verification does not guarantee a human registrant, so operational abuse monitoring remains necessary.

Request:

{
  "email": "worker@example.com",
  "password": "password123",
  "firstName": "John",
  "lastName": "Worker",
  "role": "WORKER"
}

Response:

Status: 201 Created

The response keeps the existing public user shape. A new account cannot log in until email verification succeeds. Registration attempts delivery of a six-digit code through the provider-neutral mail boundary. If delivery is unavailable after the account is reserved, the account stays unverified and the user can use resend; neither a token nor the code is returned.

{
  "id": 1,
  "email": "worker@example.com",
  "firstName": "John",
  "lastName": "Worker",
  "role": "WORKER",
  "company": null
}

Validation error:

Status: 400 Bad Request

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "email: must be a well-formed email address",
  "path": "/api/v1/auth/register"
}

Unsupported public role:

Status: 400 Bad Request

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Public registration supports only WORKER and FOREMAN",
  "path": "/api/v1/auth/register"
}

Duplicate email:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 409,
  "error": "Conflict",
  "code": "EMAIL_ALREADY_IN_USE",
  "message": "This email address is already registered. Please choose another.",
  "path": "/api/v1/auth/register"
}
The same 409 applies to verified and unverified accounts. The error does not include the address. Mobile shows this message and, for someone who owns an unverified address, offers the separate resend path.

Verify registration email (planned)

POST /api/v1/auth/email-verification/confirm

Public request: `{ "email": "worker@example.com", "code": "123456" }`. The email uses registration normalization and validation; the code is exactly six decimal digits. Success consumes the code, marks the account verified atomically, and returns 204 No Content without a token. The user returns to Login and signs in explicitly. A wrong code returns 400 `EMAIL_VERIFICATION_CODE_INVALID` with `attemptsRemaining`; the fifth failed attempt returns 409 `EMAIL_VERIFICATION_ATTEMPTS_EXHAUSTED` with `attemptsRemaining: 0` and no `Retry-After`. After email validation and the existing trusted-client-IP throttle, every later confirm in that same exhausted cycle returns the same 409 with `attemptsRemaining: 0` and no `Retry-After`, even if the submitted code is correct, malformed, or now expired; it consumes no further attempts. The old code remains unusable, and a resend with accepted delivery starts a new code and five-attempt cycle. A code that expired in a non-exhausted cycle returns 410 `EMAIL_VERIFICATION_CODE_EXPIRED` without consuming an attempt; resend can issue a new code. Unknown, already verified, or absent pending email/code combinations return the same generic 400 invalid-code error without account details. Verification never changes password, role, company, or `credentialVersion`.
Repeated or concurrent confirmation of a consumed code cannot succeed twice. Malformed email returns 400. For a non-exhausted cycle, malformed code returns 400 without consuming an attempt; a syntactically valid wrong code consumes one. For a syntactically valid email identifying an exhausted cycle, the 409 exhaustion response takes precedence over code-format and expiry checks. Confirmation also has a 20-request-per-hour trusted-client-IP limit; 429 `EMAIL_VERIFICATION_RATE_LIMITED` includes a whole-second `Retry-After`.

Resend registration verification code (planned)

POST /api/v1/auth/email-verification/resend

Public request: `{ "email": "worker@example.com" }`. Unless the trusted-client-IP limit applies, every syntactically valid email receives 202 Accepted with the same generic body, `{ "message": "If verification is pending, check your email for a code." }`, whether the account is unverified, verified, or unknown and whether an address cooldown or rolling limit is active. A successful resend delivery handoff issues a new code with a new 10-minute lifetime and a fresh five-attempt cycle; the previous code remains unusable. This is how an owner recovers after the fifth wrong code. The initial registration message counts toward address delivery limits. Resend has a 60-second per-address cooldown, at most three accepted resends per rolling hour and five verification messages per rolling day. If an address limit blocks resend, the backend skips delivery internally and preserves the current code, expiry, and attempt budget (including an exhausted cycle). Failed delivery does not create a new cycle, advance the cooldown, or consume a resend or delivery-limit slot; a still-usable old code remains usable, and an exhausted cycle remains exhausted until a successful resend. Neither address limits nor delivery failure change the generic 202 response or add `Retry-After`.

Only the 20-request-per-rolling-hour trusted-client-IP limit returns public 429 `EMAIL_VERIFICATION_RATE_LIMITED` with a whole-second `Retry-After`; an email validation error remains 400. Trusted proxy configuration determines the client IP, and untrusted forwarded headers are ignored. Only unverified WORKER/FOREMAN accounts receive mail; unknown and verified addresses receive equivalent dummy work. Responses, timing, and logs must not reveal account eligibility or delivery outcome. The backend stores only a keyed digest of the code, never plaintext in a response, log, or persistent queue.

Login with an unverified account:

The backend checks the password first. A correct email/password pair for an unverified account returns 403 `EMAIL_NOT_VERIFIED` without a token; wrong credentials keep the existing generic 401 response. Mobile offers verification and resend. Code lifetime is 10 minutes from issuance, and expired codes cannot be accepted even if a verification request was delayed.

Login
POST /api/v1/auth/login

No authentication required.

JWT access tokens keep an expiration. For the MVP, the default JWT/session lifetime should be 8 hours. The mobile app persists the access token only in OS-backed protected session storage and restores the session by calling `GET /api/v1/users/me` on app start. It must not use an unprotected AsyncStorage fallback; the migration and failure rules are defined in the credential-version contract below.

Future biometric unlock or refresh-token/long-lived session support can be added later.

Request:

{
  "email": "worker@example.com",
  "password": "password123"
}

Response:

Status: 200 OK

{
  "accessToken": "jwt-token",
  "tokenType": "Bearer",
  "user": {
    "id": 1,
    "email": "worker@example.com",
    "firstName": "John",
    "lastName": "Worker",
    "role": "WORKER",
    "company": null
  }
}

Validation error:

Status: 400 Bad Request

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "email: must be a well-formed email address",
  "path": "/api/v1/auth/login"
}

Invalid credentials:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Invalid email or password",
  "path": "/api/v1/auth/login"
}

Forgot password: request or resend a code (planned)

POST /api/v1/auth/password-reset/request

Public; no bearer token or company membership is required. This flow is for
WORKER and FOREMAN accounts. ADMIN, unknown, and otherwise ineligible addresses
receive the same public request behavior as eligible addresses. It is separate
from authenticated `PUT /api/v1/users/me/password`.

Request DTO: `RequestPasswordResetRequest`

{
  "email": "worker@example.com"
}

`email` is required, `@Email`, and at most 255 characters. Normalize it exactly
as registration/login do: Java `String.trim()` then lowercase with
`Locale.ROOT`. Unknown JSON properties return 400. A malformed address returns
the standard 400 field-validation error; a syntactically valid address never
receives an account-existence or role-specific response.

Every accepted request, including a repeat request, creates a fresh opaque,
unguessable `requestId` and invalidates the previous reset request for that
normalized address. It starts a 10-minute code window and a five-failed-attempt
budget. The backend sends a cryptographically random six-ASCII-digit code only
if the address currently belongs to an eligible WORKER or FOREMAN. For unknown
or ineligible addresses it maintains indistinguishable dummy request state with
the same expiry and attempt budget, but sends no message. No code or password
is returned. The response for every accepted request is identical in shape
and wording, including when delivery cannot be accepted or later fails:

Status: 202 Accepted

{
  "requestId": "9d715ab2-960a-4ac3-a600-1b965902795d",
  "message": "If this address can be recovered, check your email for a code."
}

The message is intentionally conditional and does not confirm delivery. A
failed delivery makes the new request unusable; it does not expose an error or
restore a previous code. Delivery failures are recorded only in redacted
operational telemetry. Do not make an SMTP/provider failure, disabled delivery
configuration, response time, or address eligibility observable through this
API. The release configuration must have working delivery; the generic 202
response is not evidence that email was delivered.

Apply all limits to eligible, unknown, and ineligible normalized addresses in
the same way. An accepted request starts a 60-second per-address cooldown;
allow at most three accepted requests per normalized address in a rolling
60-minute window, five in a rolling 24-hour window, and 20 per trusted client
IP in a rolling 60-minute window. Every accepted request counts even if mail
delivery fails. A throttled request creates no new `requestId`, sends no mail,
and does not invalidate a previously issued code. Return 429 Too Many Requests
with code `PASSWORD_RESET_RATE_LIMITED`, a generic message, and HTTP
`Retry-After` equal to the ceiling of the longest active limit's remaining
seconds (minimum 1). The error uses the standard API error object with
`code: "PASSWORD_RESET_RATE_LIMITED"` and the same generic `message` for
every address; it contains no email, role, or request id. For example, if the
longest active limit has 61.2 seconds remaining, return `Retry-After: 62`:

Status: 429 Too Many Requests

{
  "timestamp": "2026-11-04T10:00:00Z",
  "status": 429,
  "error": "Too Many Requests",
  "code": "PASSWORD_RESET_RATE_LIMITED",
  "message": "Please try again later.",
  "path": "/api/v1/auth/password-reset/request"
}

Rate-limit state and error wording never disclose eligibility. Trust
forwarded IP headers only from configured reverse proxies.

Forgot password: confirm reset (planned)

POST /api/v1/auth/password-reset/confirm

Public; no bearer token is required. Request DTO: `ConfirmPasswordResetRequest`:

{
  "requestId": "9d715ab2-960a-4ac3-a600-1b965902795d",
  "code": "483921",
  "newPassword": "new-password-456"
}

All three properties are required; unknown properties return 400. A missing
or malformed `requestId`, missing `newPassword`, or invalid new-password
syntax returns standard 400 validation without consuming an attempt. A missing
`code` counts as a malformed code attempt if the supplied `requestId` refers
to an active request and `newPassword` passes syntax validation. The new
password uses registration's `@NotBlank` and `@Size(min = 8, max = 72)` rules.
New-password syntax validation runs before a code attempt is counted. Once the code is
verified, the new password must differ from the current password; equality
returns 400 `PASSWORD_UNCHANGED` without consuming the code. The code must be six
ASCII decimal digits; malformed codes against an active request count as
failed attempts. An unknown `requestId` or incorrect code returns 400 with
code `PASSWORD_RESET_CODE_INVALID`; for a known active request include
`attemptsRemaining` (4 through 1). This response is the same for eligible and
dummy requests. The fifth failed attempt consumes the request and returns 409
`PASSWORD_RESET_ATTEMPTS_EXHAUSTED` with `attemptsRemaining: 0`, without
`Retry-After`; a new request is required and remains subject to request limits.
Later submissions of that exhausted id return 410
`PASSWORD_RESET_REQUEST_EXPIRED`, without `Retry-After`. An expired request,
an already consumed successful code, or a request made stale by a later reset
request returns the same 410 without `Retry-After`. Retain expired, consumed,
and superseded request-id tombstones for 24 hours after their terminal event;
after purging a tombstone, the id is unknown and returns 400
`PASSWORD_RESET_CODE_INVALID`. Expiry is checked before code comparison and
does not consume an attempt. A code is single use and never valid after 10
minutes.

Status: 204 No Content on success. The response contains no password, code,
JWT, or user profile. One serialized transaction verifies that the user's
current normalized email matches the keyed email lookup digest and that its
`credentialVersion` still equals the captured value, compares the protected
code digest, stores the new BCrypt password
hash, increments `credentialVersion` exactly once, and consumes the request.
The user must explicitly return to Login and sign in with the new password;
reset does not create a session. If email or password changed after issuance,
the request is invalid and returns 410 `PASSWORD_RESET_REQUEST_EXPIRED`
without modifying the password. Concurrent reset, confirmed email change, and
authenticated password change serialize on the user credential row: only one
mutation based on the old version can commit. A losing reset returns the same
410 stale-request response and never issues a token. All older JWTs are revoked
by the successful version increment.

Password-reset codes and passwords must not appear in API responses, logs,
analytics, traces, or mobile persistence. Store only a keyed digest (or a
protected slow hash) of the six-digit code, bound to `requestId`; protect the
digest key outside the database. The plain code exists only transiently for
mail delivery and comparison. Request identifiers, normalized addresses, and
rate-limit state must not be used as an account-existence oracle.

2. Current User
Get current user
GET /api/v1/users/me

Headers:

Authorization: Bearer <token>

Response for a new user without a company:

Status: 200 OK

{
  "id": 1,
  "email": "worker@example.com",
  "firstName": "John",
  "lastName": "Worker",
  "role": "WORKER",
  "company": null
}

Response after company assignment:

Status: 200 OK

{
  "id": 1,
  "email": "worker@example.com",
  "firstName": "John",
  "lastName": "Worker",
  "role": "WORKER",
  "company": {
    "id": 10,
    "name": "Acme Construction",
    "currencyLabel": "EUR",
    "timeZone": "Europe/Berlin"
  }
}

company is null when the authenticated user has not created or joined a company yet.

For the owner FOREMAN, company may also include joinCode so it can be shared with workers:

{
  "id": 5,
  "email": "foreman@example.com",
  "firstName": "Frank",
  "lastName": "Foreman",
  "role": "FOREMAN",
  "company": {
    "id": 10,
    "name": "Acme Construction",
    "joinCode": "CMP123",
    "currencyLabel": "EUR",
    "timeZone": "Europe/Berlin"
  }
}

The mobile app uses this endpoint during session restore and can display company.name in the main menu or dashboard when present. `company.currencyLabel` is the company's current display-only currency label; it is not an ISO-4217 code and must not trigger conversion or locale-specific currency arithmetic. It is nullable for a company that predates currency-label onboarding; `null` means no label is known, not that the client may substitute a label. `defaultWorkerHourlyRate` and `defaultForemanHourlyRate` are deliberately not included in this compact current-user company summary: only the FOREMAN-only Company Settings endpoint exposes them. `company.timeZone` is an IANA timezone id and is the source of truth for pay policy day, week, and holiday boundaries. Existing companies can default to the backend configured timezone until configurable company timezone UI exists.

The mobile Settings screen for either supported role reads this same public profile. Company timezone is shown in Settings, not as a dashboard timezone control.

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/users/me"
}

Update my name (planned; backend implementation follows this contract)

PUT /api/v1/users/me

Only authenticated WORKER and FOREMAN. Company membership is not required, so this remains available from `JoinCompany` and `CreateCompany`. The authenticated user id selects the record; the client cannot update another user by supplying an id.

Headers:

Authorization: Bearer <token>

Request DTO: `UpdateMyNameRequest`

{
  "firstName": "Jane",
  "lastName": "Worker"
}

Both fields are required on every request. Each must pass the existing registration name constraints (`@NotBlank`, `@Size(max = 100)` on the submitted Java string). The backend trims leading and trailing whitespace with the same name handling as registration before persisting either value; an all-whitespace value is invalid. There is no partial update. `UpdateMyNameRequest` accepts exactly `firstName` and `lastName`: any additional JSON property makes the whole request fail with 400 Bad Request as an unrecognized field. The backend must not ignore or bind an extra property. Therefore this endpoint cannot change email, password, role, company, rates, or any other user data.

Response DTO: `UserResponse`, identical in shape and company-summary privacy to `GET /api/v1/users/me`. The response reflects the stored trimmed names.

Status: 200 OK

{
  "id": 1,
  "email": "worker@example.com",
  "firstName": "Jane",
  "lastName": "Worker",
  "role": "WORKER",
  "company": null
}

Invalid or missing name returns 400 Bad Request with the standard field-validation error shape, for example:

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "firstName: must not be blank",
  "path": "/api/v1/users/me"
}

Missing, invalid, or expired JWT returns 401 Unauthorized. ADMIN receives 403 Forbidden from this self-name update in the mobile MVP; ADMIN user management remains deferred to Vaadin. No token rotation is required after a name-only update. Mobile updates its current-user context from the successful response so headers reflect the new name.

Start my email change (planned)

POST /api/v1/users/me/email-change

Only authenticated WORKER and FOREMAN. Company membership is not required. The authenticated principal selects the user; no user id is accepted. Starting a change does not update `User.email`: the old address remains the login address and public profile value until confirmation succeeds.

Request DTO: `StartMyEmailChangeRequest`

{
  "currentPassword": "password123",
  "newEmail": "jane.worker@example.com"
}

Rules:

Email-change errors use the standard API error object plus a top-level
machine-readable `code`. A 429 response includes HTTP `Retry-After` as whole
seconds. An invalid-code response also includes top-level
`attemptsRemaining`; clients must not parse human-readable `message` text.

- Both properties are required. Any additional JSON property returns 400 Bad Request and is never bound to the user.
- `currentPassword` is `@NotBlank`, has the implemented BCrypt input maximum of 72 characters, and must match the authenticated user's current BCrypt hash. A mismatch returns 400 Bad Request with code `CURRENT_PASSWORD_INCORRECT`; it does not clear the valid current session.
- `newEmail` is `@NotBlank`, `@Email`, and limited to the persisted 255-character boundary. It uses the implemented registration/login normalization exactly: Java `String.trim()` followed by lowercase with `Locale.ROOT`.
- The normalized address must differ from the current email and must not belong to another user. Those cases return 400 `EMAIL_UNCHANGED` and 409 `EMAIL_ALREADY_IN_USE` respectively.
- A user may have only one pending email change. An unexpired pending change returns 409 `EMAIL_CHANGE_ALREADY_PENDING`; the user must confirm, cancel, or let it expire before starting another.
- The backend creates a cryptographically random six-digit decimal verification code. Only a slow hash or keyed digest of the code is persisted; the plaintext code is held only long enough to hand the provider-neutral delivery message to the configured mail-delivery boundary. Passwords, verification codes, and their hashes/digests must never appear in DTO responses, application logs, analytics, traces, error messages, or mobile persistence. Access tokens are different: `LoginResponse` and successful credential-mutation responses must return an access token, and mobile may persist it only in protected session storage; tokens still must never appear in logs, analytics, traces, or error messages.
- The pending change has an absolute lifetime of 30 minutes. Each issued code is valid for 10 minutes or until that absolute deadline, whichever comes first. A new code invalidates the previous code.
- The initial message counts as one delivery. Initiation is limited to three accepted starts per authenticated user in a rolling 60-minute window and five total verification messages per normalized target address in a rolling 24-hour window. Exceeding either limit returns 429 Too Many Requests with `Retry-After` and code `EMAIL_CHANGE_RATE_LIMITED`.
- Current-password failures across email-change initiation and password change are limited to five per user in 15 minutes. Further attempts return 429 with `Retry-After` and code `CURRENT_PASSWORD_RATE_LIMITED`; a successful current-password check clears that failure counter.
- If the provider-neutral delivery boundary cannot accept the initial message, return 503 Service Unavailable with code `EMAIL_DELIVERY_UNAVAILABLE` and do not leave an active pending change.
- ADMIN receives 403 Forbidden. Missing, invalid, revoked, or expired bearer authentication returns 401 Unauthorized.

Response DTO: `PendingEmailChangeResponse`

Status: 202 Accepted

{
  "status": "PENDING",
  "newEmail": "jane.worker@example.com",
  "expiresAt": "2026-10-18T10:30:00Z",
  "codeExpiresAt": "2026-10-18T10:10:00Z",
  "resendAvailableAt": "2026-10-18T10:01:00Z",
  "resendsRemaining": 3,
  "attemptsRemaining": 5
}

Read my pending email change (planned)

GET /api/v1/users/me/email-change

The same authenticated WORKER or FOREMAN uses this endpoint when Settings
opens and after an ambiguous start/resend network outcome. An active request
returns 200 OK with `PendingEmailChangeResponse`; it never returns a plaintext
verification code, password, token, or digest. If no pending change exists, or
the absolute deadline has passed, it returns 204 No Content and may remove the
expired row. Reading state does not resend mail, consume an attempt, extend an
expiry, change the email, or revoke a session. ADMIN receives 403.

Confirm my email change (planned)

POST /api/v1/users/me/email-change/confirm

Request DTO: `ConfirmMyEmailChangeRequest`

{
  "code": "483921"
}

Rules:

- The caller must still be authenticated as the same WORKER or FOREMAN that started the pending change. A code alone is not authentication.
- `code` is required and must contain exactly six ASCII decimal digits. Missing or malformed input is handled as an invalid confirmation attempt rather than exposing a separate code-format oracle.
- Every confirmation submission against an active pending change consumes one of five total attempts, including a malformed or incorrect code. An incorrect code before the limit returns 400 with code `INVALID_EMAIL_VERIFICATION_CODE` and the remaining-attempt count.
- The fifth failed attempt invalidates the pending change and returns 409 Conflict with code `EMAIL_VERIFICATION_ATTEMPTS_EXHAUSTED` and `attemptsRemaining: 0`. It has no `Retry-After`: waiting cannot make that pending change confirmable again. The user must start a new change, and that new start remains subject to its normal initiation and delivery rate limits.
- An expired code returns 410 Gone with code `EMAIL_VERIFICATION_CODE_EXPIRED` while the absolute pending window remains. Expiry checks happen before code comparison and do not consume an attempt; the user may request a resend if limits allow. An expired absolute pending change, or confirmation after cancellation/exhaustion, returns 410 with code `EMAIL_CHANGE_EXPIRED` and must be started again with the current password.
- Confirmation rechecks normalized-email uniqueness transactionally. If another account claimed the address after initiation, return 409 `EMAIL_ALREADY_IN_USE`, invalidate the pending change, and leave the current email and credential version unchanged.
- On success, one transaction updates `User.email`, increments the user's persisted `credentialVersion`, consumes the pending change, and issues a replacement access token containing the new email and new credential version. All previously issued tokens, including the bearer token used for confirmation, then fail protected-request validation. The response token preserves the current phone as the one continuing session.

Status: 200 OK

The response uses the existing `LoginResponse` shape with the replacement access token and updated `UserResponse`.

Resend my email-change code (planned)

POST /api/v1/users/me/email-change/resend

- Requires the same authenticated user and an unexpired pending change.
- The first resend is available 60 seconds after initiation or the preceding successful resend. At most three resends are allowed for one pending change, and the five-messages-per-target-address 24-hour limit still applies.
- A successful resend invalidates the previous code, does not reset the five-attempt confirmation budget, and sets `codeExpiresAt` to 10 minutes from resend or the absolute pending expiry, whichever is earlier. It returns 200 OK with `PendingEmailChangeResponse`.
- A request before `resendAvailableAt` or while the rolling per-target delivery limit is active returns 429 with `Retry-After` and code `EMAIL_CHANGE_RATE_LIMITED`; these are temporary conditions. Exhausting all three resends for this pending change instead returns 409 `EMAIL_VERIFICATION_RESENDS_EXHAUSTED` without `Retry-After`, because waiting does not replenish that pending request's resend budget. The currently issued code remains valid until its existing expiry if it has not expired; otherwise the user must cancel/expire and start again subject to start limits.
- If delivery cannot be accepted, return 503 `EMAIL_DELIVERY_UNAVAILABLE` and keep the previously issued code and its original expiry valid; do not consume a resend.
- No pending change, including one already cancelled, exhausted, or absolutely expired, returns 410 `EMAIL_CHANGE_EXPIRED`. It never creates a pending request implicitly.

Cancel my pending email change (planned)

DELETE /api/v1/users/me/email-change

The same authenticated user may cancel the pending change. Cancellation invalidates all its codes, leaves the old email and all sessions unchanged, and returns 204 No Content. It is idempotent when no pending change exists. Expiry has the same data outcome and requires no client cleanup call.

Update my password (planned)

PUT /api/v1/users/me/password

Only authenticated WORKER and FOREMAN. Company membership is not required. This is deliberately separate from both name and email updates.

Request DTO: `UpdateMyPasswordRequest`

{
  "currentPassword": "password123",
  "newPassword": "new-password-456"
}

Rules:

- Both properties are required. Any additional JSON property returns 400 Bad Request and is not ignored or bound.
- `currentPassword` is `@NotBlank`, has the implemented BCrypt input maximum of 72 characters, and must match the current BCrypt hash. A mismatch returns 400 `CURRENT_PASSWORD_INCORRECT`, participates in the shared five-failures-per-15-minutes throttle, and does not clear the valid bearer session.
- `newPassword` uses the implemented registration constraints: `@NotBlank` and `@Size(min = 8, max = 72)`. It must differ from the current password; equality returns 400 `PASSWORD_UNCHANGED`. It is hashed with the existing BCrypt `PasswordEncoder`; neither plain password nor either hash is returned or logged.
- This endpoint does not perform password recovery. A user who cannot supply the current password uses the public `POST /api/v1/auth/password-reset/request` and `/confirm` flow above.
- ADMIN receives 403 Forbidden. Missing, invalid, or expired bearer authentication returns 401 Unauthorized.

On success, status is 200 OK: one transaction stores the new BCrypt hash, increments the user's persisted `credentialVersion`, and returns the existing `LoginResponse` shape with a replacement token at the new version. Every previously issued token immediately fails protected-request validation. Mobile replaces its stored session with the response, clears both password fields, and remains authorized on the current phone. Names, email, role, company, rates, and history do not change.

Credential-version and session-revocation contract

- Add a non-negative persisted `User.credentialVersion`, initialized to 0. New access tokens include a `credentialVersion` claim. For rollout compatibility, an otherwise valid pre-migration token without this claim is interpreted as version 0.
- Every protected request validates signature and expiry, loads the current user by the JWT `sub`, and requires the token version to equal the persisted user version. A missing subject user, version mismatch, or token role inconsistent with the persisted role returns 401 Unauthorized with code `SESSION_REVOKED`; authorization rules for WORKER, FOREMAN, and ADMIN remain unchanged.
- Authenticated password change, confirmed email change, and successful public password reset each increment the version exactly once in the same transaction as the credential mutation. This is the revocation event: tokens from every device lose access immediately. The authenticated password/email caller receives a replacement token at the new version so that phone can continue; public reset returns no token and requires a new Login.
- Each confirmed-email or password mutation takes the authenticated token's credential version as its expected version and rechecks it against `User.credentialVersion` inside the serialized credential-write transaction. The credential write and increment succeed only when they still match. Of two concurrent mutations authenticated with the same old version, exactly one may change credentials and receive a usable replacement token. The transaction that observes a changed version performs no credential or pending-email mutation, issues no token, and returns 409 Conflict with code `CREDENTIAL_VERSION_CONFLICT` and no `Retry-After`. The database locking or compare-and-set technique is an implementation choice as long as this invariant holds. A request rejected before entering the mutation because its token is already stale receives 401 `SESSION_REVOKED`; both errors use the same mobile reconciliation described below.
- Name changes, email initiation/resend/cancel/expiry, and failed credential mutations do not increment the version or revoke sessions.
- Mobile must persist the replacement token and returned user as one protected session value before reporting final success. On `CREDENTIAL_VERSION_CONFLICT` or `SESSION_REVOKED`, it first checks whether another in-flight operation already stored a newer protected session: if so, it retains that session and validates it through `GET /api/v1/users/me`; otherwise it clears the stale session and routes to login. If the response is lost after the server committed, or protected storage fails, the server mutation and revocation are not rolled back. Recovery login uses the unchanged email plus new password after password change, or the new email plus current password after confirmed email change.
- Passwords, verification codes, and their hashes/digests are credential secrets: they are never returned in response DTOs, logged, or persisted by mobile beyond active password/code input state. Access tokens are session credentials: they are deliberately returned in `LoginResponse` and replacement-session responses and may be persisted only in OS-backed protected session storage. Mobile must not write a token to an unprotected `AsyncStorage` fallback. During migration, it deletes any token found only in the legacy unprotected fallback without using or copying it and requires login again; when both stores contain values, it deletes the legacy copy and uses only the protected session. If protected storage is unavailable or a write fails, mobile does not fall back, does not report authentication/session replacement as complete, clears transient token state, and requires login again when protected storage is available.

3. Companies
Create company

Only FOREMAN.

POST /api/v1/companies

Headers:

Authorization: Bearer <token>

Rules:

- FOREMAN creates a company after registration if they do not already have one.
- FOREMAN can own only one company for the mobile MVP.
- The backend generates a company join code.
- `name` is required, trimmed, and has the existing maximum of 255 characters.
- `currencyLabel` is required and uses the exact boundary-whitespace and code-point validation defined below.
- `currencyLabel` is a label only. The backend does not validate ISO-4217 membership, convert amounts, or infer decimal/rounding rules from it.
- `defaultWorkerHourlyRate` and `defaultForemanHourlyRate` are independent optional company defaults. Each is nullable; when present it must be non-negative, have at most two decimal places, and fit the existing rate precision of up to 10 integer digits.
- timeZone is optional and must be a valid IANA timezone id when provided.
- If timeZone is omitted, the backend uses the configured default timezone.
- Company timeZone is the source of truth for pay policy day, week, and holiday boundaries.
- Company creation initializes an active PayPolicy version with weekStartsOn MONDAY, stackingStrategy ADD, and no enabled premium rules.
- Company name is shown in the mobile main menu or dashboard.
- ADMIN company management is deferred to Vaadin after the mobile MVP.

Currency-label boundary whitespace and validation

This exact algorithm applies to `currencyLabel` on company creation and Company Settings update:

1. Remove only leading and trailing Unicode code points in the Unicode `White_Space` property. The accepted boundary-trimming set is: U+0009–U+000D, U+0020, U+0085, U+00A0, U+1680, U+2000–U+200A, U+2028, U+2029, U+202F, U+205F, and U+3000.
2. Reject the value as blank if it is empty after that removal.
3. Count the remaining value by Unicode code points, not UTF-8 bytes or UTF-16 code units, and reject it when it exceeds 64 code points.

The algorithm must not depend on Java `trim()`, Java `strip()`, or JavaScript `trim()`. It preserves all non-boundary content exactly: no case conversion, Unicode normalization, ISO-code validation, conversion, or inference is allowed. Backend validation is authoritative.

Request:

{
  "name": "Acme Construction",
  "currencyLabel": "EUR",
  "defaultWorkerHourlyRate": 20.00,
  "defaultForemanHourlyRate": 30.00,
  "timeZone": "Europe/Berlin"
}

Request DTO: `CreateCompanyRequest`

Response:

Status: 201 Created

{
  "id": 10,
  "name": "Acme Construction",
  "joinCode": "CMP123",
  "currencyLabel": "EUR",
  "defaultWorkerHourlyRate": 20.00,
  "defaultForemanHourlyRate": 30.00,
  "timeZone": "Europe/Berlin"
}

Response DTO: `CreateCompanyResponse`

Validation error:

Status: 400 Bad Request

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "name: must not be blank",
  "path": "/api/v1/companies"
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/companies"
}

Forbidden role:

Status: 403 Forbidden

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/companies"
}

FOREMAN already has a company:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Foreman already has a company",
  "path": "/api/v1/companies"
}

Get my company settings

Only FOREMAN.

GET /api/v1/me/company

Headers:

Authorization: Bearer <token>

Response:

Status: 200 OK

{
  "id": 10,
  "name": "Acme Construction",
  "joinCode": "CMP123",
  "currencyLabel": "EUR",
  "defaultWorkerHourlyRate": 20.00,
  "defaultForemanHourlyRate": 30.00,
  "timeZone": "Europe/Berlin"
}

Response DTO: `CompanySettingsResponse`

- `id`, `name`, `joinCode`, and `timeZone` are non-null.
- `currencyLabel` is nullable only for an existing migrated company. `defaultWorkerHourlyRate` and `defaultForemanHourlyRate` are independently nullable for every company. New company creation always returns a non-null `currencyLabel`.

Rules:

- This endpoint is available only to the authenticated FOREMAN for their current company. WORKER and ADMIN receive 403 Forbidden in the REST/mobile MVP.
- joinCode and timeZone are read-only on the Company Settings screen in this phase.
- The two default rates are nullable. null means that new shift creation must provide the corresponding explicit shift rate.
- currencyLabel is the current company display label. Historical shift and payout DTOs use their own persisted currencyLabel snapshots.

Update my company settings

Only FOREMAN.

PUT /api/v1/me/company

Headers:

Authorization: Bearer <token>

Request:

{
  "name": "Acme Construction GmbH",
  "currencyLabel": "EUR",
  "defaultWorkerHourlyRate": 22.50,
  "defaultForemanHourlyRate": 32.00
}

Request DTO: `UpdateCompanySettingsRequest`

Response:

Status: 200 OK

{
  "id": 10,
  "name": "Acme Construction GmbH",
  "joinCode": "CMP123",
  "currencyLabel": "EUR",
  "defaultWorkerHourlyRate": 22.50,
  "defaultForemanHourlyRate": 32.00,
  "timeZone": "Europe/Berlin"
}

Response DTO: `CompanySettingsResponse`

Rules:

- This is a complete settings update: `name` and `currencyLabel` are required. `name` uses the existing trimmed/non-blank 255-character validation.
- `currencyLabel` uses the exact boundary-whitespace and Unicode-code-point algorithm documented above. It cannot be cleared.
- defaultWorkerHourlyRate and defaultForemanHourlyRate are independently nullable; null clears that default.
- A provided rate must be non-negative, have at most two decimal places, and fit the existing 10-integer-digit rate precision.
- Updating any company setting affects only future shift creation. It never rewrites rates, currency labels, attendance salary, pay calculations, or payout requests already snapshotted for an existing shift.
- Pay policy remains versioned separately through `/api/v1/me/pay-policy`; updating company settings does not create a PayPolicy version.
- Missing company returns 409 Conflict. Invalid fields return 400 Bad Request. Missing/invalid authentication returns 401, and WORKER/ADMIN access returns 403.

Currency-label migration and onboarding

- The Flyway migration adds nullable `currencyLabel` storage to existing Company, ShiftSession, and PayoutRequest rows. It does not derive or backfill a label from the current company, a locale, an ISO registry, or any historical amount; none of those sources establishes the historical label safely.
- A new company must supply a valid currencyLabel during `POST /api/v1/companies`. An existing foreman whose company has `currencyLabel: null` must save Company Settings before creating a new shift. The rate defaults remain optional: that foreman may instead provide either missing rate as a per-shift override.
- Existing shifts and payout requests retain `currencyLabel: null` when no snapshot was stored. The new nullable DTO field is serialized as `null` rather than omitted so clients can distinguish an unknown historical label. These records may remain readable and an existing shift may finish under its established lifecycle, but the null label means historical currency is unknown. A read endpoint must never assign the company's current label to it.
- A legacy attendance from such a shift cannot be selected for a new payout request, because a new PayoutRequest must persist a known label. Existing payout requests with a null label remain readable as historical records and are not mutated.

Join company by code

Only WORKER.

POST /api/v1/companies/join

Headers:

Authorization: Bearer <token>

Rules:

- joinCode is normalized with trim and uppercase.
- WORKER can join a company by company join code.
- WORKER can join shifts only inside their company.
- WORKER can belong to only one company for the mobile MVP.

Request:

{
  "joinCode": "CMP123"
}

Response:

Status: 200 OK

{
  "id": 10,
  "name": "Acme Construction",
  "currencyLabel": "EUR",
  "timeZone": "Europe/Berlin"
}

Response DTO: `JoinCompanyResponse`

- `id` and `name` are non-null.
- `currencyLabel` is always serialized. It is nullable only when the joined company predates currency-label onboarding and its Company.currencyLabel has not been configured.
- `currencyLabel: null` means that the company label is unknown/unconfigured. The backend must not replace it with a default label, derive it from another record, or backfill/relabel it while handling this join response.
- The example above is a configured company. A migrated unconfigured company returns the same response shape with `"currencyLabel": null`.

Validation error:

Status: 400 Bad Request

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "joinCode: must not be blank",
  "path": "/api/v1/companies/join"
}

Unknown company join code:

Status: 404 Not Found

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Company not found",
  "path": "/api/v1/companies/join"
}

WORKER already has a company:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Worker already belongs to a company",
  "path": "/api/v1/companies/join"
}

4. Shift Sessions
Create shift session

Only FOREMAN.

POST /api/v1/shifts

Headers:

Authorization: Bearer <token>

Request:

{
  "location": "Cologne"
}

Request DTO: `CreateShiftRequest`. The existing `defaultHourlyRate` and `foremanHourlyRate` field names are preserved.

Request fields:

- `location`: optional.
- `defaultBreakMinutes`: optional non-negative integer; omitted defaults to 0.
- `defaultHourlyRate`: nullable decimal worker-rate override. Omitted and explicit JSON `null` both mean no worker-rate override. A numeric value, including `0`, is the override for this shift.
- `foremanHourlyRate`: nullable decimal foreman-rate override. Omitted and explicit JSON `null` both mean no foreman-rate override. A numeric value, including `0`, is the override for this shift.

For either numeric rate, the existing validation remains non-negative with at most two decimal places and up to 10 integer digits. Numeric zero is a valid override; it is never treated as missing.

defaultHourlyRate and foremanHourlyRate are optional per-shift overrides. A client may still send either or both explicitly:

{
  "location": "Cologne",
  "defaultHourlyRate": 24.00,
  "foremanHourlyRate": 35.00
}

Explicit JSON null has the same fallback meaning as omission:

{
  "location": "Cologne",
  "defaultHourlyRate": null,
  "foremanHourlyRate": null
}

Response for owner FOREMAN:

Status: 201 Created

{
  "id": 100,
  "companyId": 10,
  "companyName": "Acme Construction",
  "title": "Tuesday 10:00 - Acme Construction",
  "location": "Cologne",
  "joinCode": "ABCD12",
  "status": "OPEN",
  "actualStartTime": null,
  "actualEndTime": null,
  "defaultBreakMinutes": 0,
  "defaultHourlyRate": 20.00,
  "foremanHourlyRate": 30.00,
  "currencyLabel": "EUR",
  "createdBy": 5
}

Response DTO: `ShiftResponse`. `currencyLabel` is non-null for a newly created shift and nullable only for an older, migrated shift returned by a read endpoint.

FOREMAN must have a company before creating a shift. The backend attaches the shift to the foreman's company. Real MVP shifts must not use Default Company.

Shift creation does not resolve or freeze PayPolicy and should not fail solely because a current PayPolicy is missing. Shift start resolves/freezes the current PayPolicyVersion and enforces the PAY_POLICY_REQUIRED invariant.

The mobile MVP create-shift contract does not accept title, plannedStartTime, or plannedEndTime. The backend generates a default title automatically from date/time and company name. Example format: `Tuesday 10:00 - Acme Construction`. Exact locale and format can be refined during implementation.

location is optional.

defaultBreakMinutes is optional, must be greater than or equal to 0 when provided, and defaults to 0 when omitted. Dynamic pauses are separate from defaultBreakMinutes and are tracked through pause endpoints while the shift is ACTIVE.

For the worker rate, omitted `defaultHourlyRate` and `"defaultHourlyRate": null` both fall back to `Company.defaultWorkerHourlyRate`. A numeric defaultHourlyRate is the worker-rate override for that shift only. After that resolution, the worker rate is required, must be non-negative, and supports up to two decimal places. If both the override and Company.defaultWorkerHourlyRate are absent, the backend returns the documented 400 field-validation error for `defaultHourlyRate`. The resolved value is copied to ShiftSession.defaultHourlyRate and later to the worker attendance rate snapshot when workers join.

For the foreman rate, omitted `foremanHourlyRate` and `"foremanHourlyRate": null` both fall back to `Company.defaultForemanHourlyRate`. A numeric foremanHourlyRate is the foreman-rate override for that shift only. After that resolution, the foreman rate is required, must be non-negative, supports up to two decimal places, and is stored on ShiftSession for the foreman's private salary calculation. If both the override and Company.defaultForemanHourlyRate are absent, the backend returns the documented 400 field-validation error for `foremanHourlyRate`. The owner FOREMAN can see foremanHourlyRate. WORKER never receives it. For the MVP REST/mobile API, ADMIN does not create shifts and does not receive foremanHourlyRate or foreman salary fields in read responses.

The backend copies the current non-null `Company.currencyLabel` to `ShiftSession.currencyLabel` when the shift is created. Later company settings changes never relabel that shift, its attendance, salary/pay calculations, payroll records, or payouts. A legacy shift that predates this snapshot has `currencyLabel: null`; read paths must return that unknown value and must not invent or backfill a label.

All shift, attendance, summary, personal-history, and payable-attendance DTOs that expose money include the applicable nullable shift `currencyLabel`. Payout preview and payout-request DTOs include the persisted request `currencyLabel`. Mobile renders a non-null label as text beside returned amounts and must never replace a historical snapshot with the company's current label.

If a rate override is omitted or null and its corresponding company default is also absent, the backend returns 400 Bad Request with a field error for `defaultHourlyRate` or `foremanHourlyRate`, as applicable. If `company.currencyLabel` is null on a migrated company, the backend returns 409 Conflict with the clear message `Company currency label must be configured before creating a shift`; it must not create a new shift with an unknown currency label. No separate `COMPANY_SETTINGS_REQUIRED` code is introduced: rates are optional defaults, so that broader name would misstate the failed invariant.

Validation error:

Status: 400 Bad Request

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "foremanHourlyRate: must be greater than or equal to 0.00",
  "path": "/api/v1/shifts"
}

FOREMAN has no company:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Foreman must create a company before creating shifts",
  "path": "/api/v1/shifts"
}

Company currency label is not configured:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Company currency label must be configured before creating a shift",
  "path": "/api/v1/shifts"
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/shifts"
}

Forbidden role:

Status: 403 Forbidden

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/shifts"
}
Get shift by id

GET /api/v1/shifts/{shiftId}

Headers:

Authorization: Bearer <token>

Access rules:

- FOREMAN can get only a shift created by that FOREMAN.
- ADMIN can get any shift.
- WORKER is not allowed until worker attendance access is implemented.

Response for owner FOREMAN:

Status: 200 OK

{
  "id": 100,
  "companyId": 10,
  "companyName": "Acme Construction",
  "title": "Tuesday 10:00 - Acme Construction",
  "location": "Cologne",
  "status": "OPEN",
  "joinCode": "ABCD12",
  "actualStartTime": null,
  "actualEndTime": null,
  "defaultBreakMinutes": 0,
  "defaultHourlyRate": 15.00,
  "foremanHourlyRate": 25.00,
  "currencyLabel": "EUR",
  "pauseState": {
    "allPaused": false,
    "allPauseStartedAt": null,
    "personallyPaused": false,
    "personalPauseStartedAt": null,
    "effectivePauseMinutes": null
  },
  "createdBy": 5
}

foremanHourlyRate is included only when the current user is the owner FOREMAN of the shift. WORKER never receives it. For the MVP REST/mobile API, ADMIN does not receive foremanHourlyRate.

pauseState is included for shift detail and managed-shift DTOs. For the owner FOREMAN it represents the foreman's own personal pause plus any all-participant pause.

Response for ADMIN:

Status: 200 OK

{
  "id": 100,
  "companyId": 10,
  "companyName": "Acme Construction",
  "title": "Tuesday 10:00 - Acme Construction",
  "location": "Cologne",
  "status": "OPEN",
  "joinCode": "ABCD12",
  "actualStartTime": null,
  "actualEndTime": null,
  "defaultBreakMinutes": 0,
  "defaultHourlyRate": 15.00,
  "currencyLabel": "EUR",
  "pauseState": {
    "allPaused": false,
    "allPauseStartedAt": null,
    "personallyPaused": false,
    "personalPauseStartedAt": null,
    "effectivePauseMinutes": null
  },
  "createdBy": 5
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/shifts/100"
}

Forbidden role or non-owner FOREMAN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/shifts/100"
}

Shift not found:

Status: 404 Not Found

{
  "timestamp": "2026-07-01T10:00:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Shift not found",
  "path": "/api/v1/shifts/100"
}
Start shift

POST /api/v1/shifts/{shiftId}/start

Headers:

Authorization: Bearer <token>

Access and state rules:

- FOREMAN can start only a shift created by that FOREMAN.
- ADMIN is not allowed to start shifts through the REST/mobile API.
- WORKER is not allowed.
- Only a shift with status OPEN can be started.
- FOREMAN must still have the company that owns the shift.
- The backend sets actualStartTime to the current server time in UTC.
- The backend resolves the current company PayPolicy version and stores it on the shift for worker premium pay calculations.
- If no current PayPolicy version can be resolved because the company policy invariant is broken, the backend returns 409 Conflict with code PAY_POLICY_REQUIRED and does not start the shift.

Response:

Status: 200 OK

{
  "id": 100,
  "status": "ACTIVE",
  "actualStartTime": "2026-07-01T08:05:00Z",
  "payPolicyVersionId": 2000
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-01T08:05:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/shifts/100/start"
}

Forbidden role or non-owner FOREMAN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-01T08:05:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/shifts/100/start"
}

Shift not found:

Status: 404 Not Found

{
  "timestamp": "2026-07-01T08:05:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Shift not found",
  "path": "/api/v1/shifts/100/start"
}

Shift is not OPEN:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T08:05:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Shift can only be started when status is OPEN",
  "path": "/api/v1/shifts/100/start"
}

Current pay policy missing:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T08:05:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Current pay policy is required before starting a shift",
  "path": "/api/v1/shifts/100/start",
  "code": "PAY_POLICY_REQUIRED"
}

Cancel shift

POST /api/v1/shifts/{shiftId}/cancel

Headers:

Authorization: Bearer <token>

This endpoint does not accept a request body.

Access and state rules:

- FOREMAN can cancel only a shift created by that FOREMAN.
- ADMIN is not allowed to cancel shifts through the REST/mobile API.
- WORKER is not allowed.
- Only a shift with status OPEN can be cancelled.
- The backend sets status to CANCELLED.
- The backend does not set actualStartTime or actualEndTime.
- The backend does not calculate worker salary or private foreman salary.
- CANCELLED shifts cannot be started, closed, joined by workers, paused, resumed, or summarized.

Response for owner FOREMAN:

Status: 200 OK

{
  "id": 100,
  "companyId": 10,
  "companyName": "Acme Construction",
  "title": "Tuesday 10:00 - Acme Construction",
  "location": "Cologne",
  "status": "CANCELLED",
  "joinCode": "ABCD12",
  "actualStartTime": null,
  "actualEndTime": null,
  "defaultBreakMinutes": 0,
  "defaultHourlyRate": 15.00,
  "foremanHourlyRate": 25.00,
  "currencyLabel": "EUR",
  "pauseState": {
    "allPaused": false,
    "allPauseStartedAt": null,
    "personallyPaused": false,
    "personalPauseStartedAt": null,
    "effectivePauseMinutes": null
  },
  "createdBy": 5
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-01T08:10:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/shifts/100/cancel"
}

Forbidden role or non-owner FOREMAN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-01T08:10:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/shifts/100/cancel"
}

Shift not found:

Status: 404 Not Found

{
  "timestamp": "2026-07-01T08:10:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Shift not found",
  "path": "/api/v1/shifts/100/cancel"
}

Shift is not OPEN:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T08:10:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Shift can only be cancelled before it starts",
  "path": "/api/v1/shifts/100/cancel"
}
Close shift

POST /api/v1/shifts/{shiftId}/close

Headers:

Authorization: Bearer <token>

Optional request body:

{
  "saveShortShift": true
}

The backend sets actualEndTime to the current server time in UTC when close succeeds. If the request body is omitted, empty, or `saveShortShift` is false, the backend treats the request as a normal close without short-shift override.

Close uses the PayPolicy version frozen at shift start. New shifts must not start without a frozen policy version. If legacy data predates pay policy versioning, migration/onboarding must create a default empty policy and backfill or resolve a policy version explicitly; close must not silently calculate a new shift without a policy version.

Access and state rules:

- FOREMAN can close only a shift created by that FOREMAN.
- ADMIN is not allowed to close shifts through the REST/mobile API.
- WORKER is not allowed.
- Only a shift with status ACTIVE can be closed.
- actualStartTime must exist.
- The backend is the source of truth for the actual duration decision.
- actualDurationMinutes = minutes_between(actualStartTime, proposed actualEndTime).
- shortShiftMinimumMinutes = 15.
- If actualDurationMinutes is 0 or less than 15 and `saveShortShift` is not true, the backend returns 409 Conflict with code SHORT_SHIFT_REQUIRES_DECISION.
- A short-shift warning response does not mutate the shift, does not close active pause intervals, does not calculate salary, and does not change attendance paymentStatus.
- If actualDurationMinutes is 0 or less than 15 and `saveShortShift` is true, close proceeds normally and payroll is calculated from the actual persisted inputs.
- For each APPROVED attendance, the backend calculates and stores workedMinutes, premium-aware calculatedSalary, and PayCalculation snapshot data.
- For each APPROVED attendance, the backend sets paymentStatus to UNPAID after close.
- Close auto-ends any active personal or all-participant pause intervals at actualEndTime.
- durationMinutes = minutes_between(worker payable start, actualEndTime).
- unpaidMinutes = attendance.breakMinutes + effective pause minutes.
- workedMinutes = max(0, durationMinutes - unpaidMinutes).
- For no-premium attendance, PayCalculation.totalAmount is computed from the exact duration at audit calculation scale 8; ShiftAttendance.calculatedSalary is that total rounded once to scale 2 with HALF_UP.
- With a frozen PayPolicy, ShiftAttendance.calculatedSalary = PayCalculation.totalAmount rounded once to scale 2 with HALF_UP.
- Effective pause minutes are the union of all-pause intervals and that user's personal pause intervals; overlapping intervals are not double-counted.
- The backend persists each approved attendance pauseMinutes.
- Salary uses the attendance hourlyRate snapshot or attendance-specific override as the base hourly rate, not shift.defaultHourlyRate.
- Premium rules apply only to payable work time after static break and dynamic pause deductions.
- The worker pay calculation pipeline is approved payable intervals -> break/pause clipping -> time segmentation -> rule evaluation -> stacking -> pay breakdown -> totals.
- JOINED, REJECTED, and CANCELLED attendance keep workedMinutes and calculatedSalary as null.
- The backend calculates foremanWorkedMinutes and foremanSalary separately from worker attendance.
- foremanDurationMinutes = minutes_between(actualStartTime, actualEndTime).
- foremanUnpaidMinutes = shift.defaultBreakMinutes + foreman effective pause minutes.
- foremanWorkedMinutes = max(0, foremanDurationMinutes - foremanUnpaidMinutes).
- The backend persists foremanPauseMinutes.
- foremanSalary = foremanWorkedMinutes / 60 * shift.foremanHourlyRate, rounded to 2 decimal places with HALF_UP.
- Foreman salary uses ShiftSession.foremanHourlyRate.
- Foreman salary does not use premium rules in the initial implementation.
- The backend must not create a ShiftAttendance row for foreman salary.
- CANCELLED and DISCARDED shifts cannot be closed and do not calculate salary.
- If static break minutes or static break plus effective pause minutes exceed the payable duration, close still succeeds and persists workedMinutes/foremanWorkedMinutes and salary/foremanSalary as zero.

Response:

Status: 200 OK

{
  "id": 100,
  "status": "CLOSED",
  "actualEndTime": "2026-07-01T17:00:00Z",
  "payPolicyVersionId": 2000
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-01T17:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/shifts/100/close"
}

Forbidden role or non-owner FOREMAN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-01T17:00:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/shifts/100/close"
}

Shift not found:

Status: 404 Not Found

{
  "timestamp": "2026-07-01T17:00:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Shift not found",
  "path": "/api/v1/shifts/100/close"
}

Shift is not ACTIVE:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T17:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Shift can only be closed when status is ACTIVE",
  "path": "/api/v1/shifts/100/close"
}

Missing actualStartTime:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T17:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Shift actualStartTime is required before closing",
  "path": "/api/v1/shifts/100/close"
}

Short shift requires foreman decision:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T08:12:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Shift duration is less than 15 minutes; confirm whether to save or discard",
  "path": "/api/v1/shifts/100/close",
  "code": "SHORT_SHIFT_REQUIRES_DECISION",
  "actualDurationMinutes": 7,
  "minimumDurationMinutes": 15
}

Discard short active shift

POST /api/v1/shifts/{shiftId}/discard

Headers:

Authorization: Bearer <token>

This endpoint does not accept a request body. The backend sets discardedAt to the current server time in UTC.

Access and state rules:

- FOREMAN can discard only a shift created by that FOREMAN.
- ADMIN is not allowed to discard shifts through the REST/mobile API.
- WORKER is not allowed.
- Only a shift with status ACTIVE can be discarded.
- actualStartTime must exist.
- The backend is the source of truth for whether a shift is short enough to discard.
- actualDurationMinutes = minutes_between(actualStartTime, discardedAt).
- A shift can be discarded only when actualDurationMinutes is 0 or less than 15.
- If actualDurationMinutes is 15 or greater, the backend returns 409 Conflict and the foreman must close normally instead.
- The backend sets status to DISCARDED.
- The backend sets actualEndTime to discardedAt for audit, but DISCARDED is not treated as normal completed work.
- The backend records discardedAt, discardedBy, and discardReason. The MVP discardReason is SHORT_SHIFT_NOT_SAVED.
- Discard auto-ends active personal or all-participant pause intervals at discardedAt for audit only.
- Discard does not calculate worker salary or private foreman salary.
- Discard does not initialize or change attendance paymentStatus for payroll.
- JOINED, APPROVED, REJECTED, and CANCELLED attendance on a DISCARDED shift keep workedMinutes, pauseMinutes, and calculatedSalary as null.
- DISCARDED attendance is never payable and cannot be included in payout preview or payout request creation.
- DISCARDED shifts cannot be started, closed, joined by workers, paused, resumed, or summarized.
- Worker history may show DISCARDED shift/status as non-payable history with no payroll action.
- Foreman managed shifts may show DISCARDED shift/status for audit, but it must not appear as normal completed work.

Response:

Status: 200 OK

{
  "id": 100,
  "status": "DISCARDED",
  "actualEndTime": "2026-07-01T08:12:00Z",
  "discardedAt": "2026-07-01T08:12:00Z",
  "discardedBy": 5,
  "discardReason": "SHORT_SHIFT_NOT_SAVED"
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-01T08:12:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/shifts/100/discard"
}

Forbidden role or non-owner FOREMAN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-01T08:12:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/shifts/100/discard"
}

Shift not found:

Status: 404 Not Found

{
  "timestamp": "2026-07-01T08:12:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Shift not found",
  "path": "/api/v1/shifts/100/discard"
}

Shift is not ACTIVE:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T08:12:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Shift can only be discarded when status is ACTIVE",
  "path": "/api/v1/shifts/100/discard"
}

Shift is no longer short:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T08:20:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Only shifts shorter than 15 minutes can be discarded",
  "path": "/api/v1/shifts/100/discard"
}

5. Shift Join
Join shift by code

Only WORKER.

POST /api/v1/shifts/join

Headers:

Authorization: Bearer <token>

Rules:

- joinCode is normalized with trim and uppercase.
- The shift must have status OPEN or ACTIVE.
- A WORKER should join an OPEN shift before it starts, or may join an ACTIVE shift as a late worker.
- CLOSED, CANCELLED, and DISCARDED shifts cannot be joined and return 409.
- The worker must already be a member of the company that owns the shift.
- A worker can join the same shift only once.
- A worker never sets hourlyRate.
- The backend copies shift.defaultHourlyRate into shift_attendance.hourly_rate as a rate snapshot.
- If a client includes hourlyRate in the JSON, it is ignored and cannot change the assigned rate.
- breakMinutes is copied from the shift defaultBreakMinutes, which defaults to 0 if omitted during shift creation.
- joinedAt is set by the backend to the current server time in UTC.

Request:

{
  "joinCode": "ABCD12"
}

Response:

Status: 200 OK

{
  "attendanceId": 500,
  "shiftId": 100,
  "workerId": 1,
  "status": "JOINED",
  "hourlyRate": 15.00,
  "currencyLabel": "EUR"
}

Validation error:

Status: 400 Bad Request

{
  "timestamp": "2026-07-01T07:55:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "joinCode: must not be blank",
  "path": "/api/v1/shifts/join"
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-01T07:55:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/shifts/join"
}

FOREMAN or ADMIN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-01T07:55:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/shifts/join"
}

Unknown join code:

Status: 404 Not Found

{
  "timestamp": "2026-07-01T07:55:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Shift not found",
  "path": "/api/v1/shifts/join"
}

Duplicate join:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T07:55:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Worker has already joined this shift",
  "path": "/api/v1/shifts/join"
}

Shift is not joinable:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T07:55:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Workers can only join shifts with status OPEN or ACTIVE",
  "path": "/api/v1/shifts/join"
}

Worker is not a company member:

Status: 403 Forbidden

{
  "timestamp": "2026-07-01T07:55:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Worker must join the company before joining this shift",
  "path": "/api/v1/shifts/join"
}

Worker is not a company member:

Status: 403 Forbidden

{
  "timestamp": "2026-07-01T07:55:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Worker must join the company before joining this shift",
  "path": "/api/v1/shifts/join"
}

List shift attendance

Only FOREMAN or ADMIN.

GET /api/v1/shifts/{shiftId}/attendance

Headers:

Authorization: Bearer <token>

Rules:

- FOREMAN can list attendance only for a shift they created.
- ADMIN can list attendance for any shift.
- WORKER is not allowed.
- The endpoint is available while the shift is OPEN, ACTIVE, CLOSED, CANCELLED, or DISCARDED.
- Results are sorted by joinedAt ascending, then attendanceId ascending.
- Worker data is returned through the attendance DTO; passwordHash and the User entity are never exposed.
- Authorization to list attendance does not by itself grant access to worker PayCalculation audit snapshots.
- Only the owner FOREMAN may receive the optional `payCalculation` property, and only for CLOSED, APPROVED attendance with finalized calculatedSalary and an existing persisted PayCalculation snapshot.
- When returned, `payCalculation` has the canonical PayCalculation DTO shape and COMPLETE/UNAVAILABLE semantics documented in the `PayCalculation DTO` section below. An existing degraded snapshot is returned with `snapshotStatus: "UNAVAILABLE"`; it is not legacy absence.
- ADMIN responses omit `payCalculation` entirely, even though ADMIN can list attendance for any shift. ADMIN worker-breakdown visibility remains deferred for REST/mobile responses.
- The property is omitted for non-final attendance and for legacy CLOSED APPROVED attendance without a snapshot; the legacy persisted calculatedSalary remains authoritative.
- This endpoint reads persisted fields only. It must never calculate, backfill, or reconstruct a PayCalculation snapshot.

Response:

Status: 200 OK

[
  {
    "attendanceId": 500,
    "workerId": 10,
    "firstName": "John",
    "lastName": "Worker",
    "status": "JOINED",
    "paymentStatus": "UNPAID",
    "hourlyRate": 15.00,
    "currencyLabel": "EUR",
    "breakMinutes": 0,
    "payableStartTime": null,
    "pauseMinutes": null,
    "workedMinutes": null,
    "calculatedSalary": null,
    "pauseState": {
      "allPaused": false,
      "allPauseStartedAt": null,
      "personallyPaused": false,
      "personalPauseStartedAt": null,
      "effectivePauseMinutes": null
    },
    "joinedAt": "2026-07-06T18:00:00Z",
    "approvedAt": null
  }
]

For APPROVED attendance after the shift is closed, pauseMinutes, workedMinutes, and calculatedSalary contain the close-time calculation.
For JOINED, REJECTED, CANCELLED, and DISCARDED-shift attendance, pauseMinutes, workedMinutes, and calculatedSalary remain null.
For the owner FOREMAN, a finalized CLOSED APPROVED row with an existing snapshot may additionally include `payCalculation` in the canonical DTO shape. It is omitted, rather than null, for ADMIN, non-final rows, and legacy rows without a snapshot.
paymentStatus is separate from shift status and attendance approval status. Payroll endpoints are the source of truth for payout request and rounded payout fields.
payableStartTime is null until the worker has approved attendance and an effective payable start. For a worker approved before the shift starts, the effective payable start is the shift actualStartTime and may be returned after start. For a worker approved during an ACTIVE shift, payableStartTime is the approval time.
pauseState shows the all-pause state plus the listed worker's personal pause state. It does not expose foreman salary or rate fields.
currencyLabel is the nullable ShiftSession snapshot that applies to this attendance's hourly rate and calculated salary. It is null for a legacy shift with no stored label and must not be replaced with the current company label.

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/shifts/100/attendance"
}

WORKER or non-owner FOREMAN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/shifts/100/attendance"
}

Shift not found:

Status: 404 Not Found

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Shift not found",
  "path": "/api/v1/shifts/100/attendance"
}

Approve worker attendance

Only FOREMAN or ADMIN.

POST /api/v1/shifts/{shiftId}/attendance/{attendanceId}/approve

Headers:

Authorization: Bearer <token>

Rules:

- FOREMAN can approve attendance only for a shift they created.
- ADMIN can approve attendance for any shift.
- The shift must have status OPEN or ACTIVE.
- The attendance must belong to the shift identified by shiftId.
- Only the JOINED -> APPROVED transition is allowed.
- The request body is optional.
- If hourlyRate is omitted, the attendance keeps the rate snapshot assigned when the worker joined.
- If hourlyRate is provided, it overrides the rate only for this attendance.
- hourlyRate must be non-negative and have at most two decimal places.
- approvedAt is set by the backend to the current server time in UTC.
- If approval happens before the shift starts, the worker's payable start is shift actualStartTime.
- If approval happens while the shift is already ACTIVE, the worker's payable start is approvedAt.

Request without a rate override:

{}

The request body may also be omitted.

Request with an attendance-specific rate override:

{
  "hourlyRate": 18.50
}

Response:

Status: 200 OK

{
  "attendanceId": 500,
  "status": "APPROVED",
  "hourlyRate": 18.50,
  "currencyLabel": "EUR",
  "approvedAt": "2026-07-06T20:00:00Z"
}

Invalid hourlyRate:

Status: 400 Bad Request

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "hourlyRate: must be greater than or equal to 0.00",
  "path": "/api/v1/shifts/100/attendance/500/approve"
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/shifts/100/attendance/500/approve"
}

WORKER or non-owner FOREMAN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/shifts/100/attendance/500/approve"
}

Shift not found:

Status: 404 Not Found

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Shift not found",
  "path": "/api/v1/shifts/100/attendance/500/approve"
}

Attendance not found or does not belong to the shift:

Status: 404 Not Found

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Attendance not found",
  "path": "/api/v1/shifts/100/attendance/500/approve"
}

Shift is not approvable:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Attendance can only be approved while shift status is OPEN or ACTIVE",
  "path": "/api/v1/shifts/100/attendance/500/approve"
}

Attendance is not JOINED:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Attendance can only be approved when status is JOINED",
  "path": "/api/v1/shifts/100/attendance/500/approve"
}

6. Shift Pauses

Pause is implemented for ACTIVE shifts. Pause is separate from static defaultBreakMinutes; close-time salary calculation subtracts both static break minutes and backend-tracked dynamic pause minutes.

Pause endpoints do not accept a request body.

Start my pause

POST /api/v1/shifts/{shiftId}/pauses/me/start

End my pause

POST /api/v1/shifts/{shiftId}/pauses/me/end

Start pause for all

POST /api/v1/shifts/{shiftId}/pauses/all/start

End pause for all

POST /api/v1/shifts/{shiftId}/pauses/all/end

Access and state rules:

- `/pauses/me/*` is available to WORKER and FOREMAN.
- WORKER can start/end only their own personal pause after they have APPROVED attendance on the ACTIVE shift in their company.
- FOREMAN can start/end only their own personal pause on a shift they created.
- `/pauses/all/*` is available only to the owner FOREMAN.
- ADMIN is not allowed to pause through the REST/mobile API.
- Pause start/end is allowed only while shift status is ACTIVE.
- OPEN, CLOSED, CANCELLED, and DISCARDED shifts return 409 for pause start/end.
- Duplicate start for the same active scope/target returns 409.
- Ending when there is no active pause for that scope/target returns 409.
- All-pause applies to the foreman and all workers on the shift.
- All-pause affects late workers only inside their payable work interval.
- Personal pause applies only to the targeted current user.
- If personal and all-pause intervals overlap, close-time salary calculation subtracts the union of intervals without double-counting.
- Close auto-ends active pause intervals at actualEndTime before calculating salary.
- No client-side salary calculation is allowed.

Response:

Status: 200 OK

{
  "shiftId": 100,
  "pauseId": 700,
  "scope": "PERSONAL",
  "userId": 10,
  "active": true,
  "startedAt": "2026-07-01T09:15:00Z",
  "endedAt": null
}

All-pause responses omit userId:

{
  "shiftId": 100,
  "pauseId": 701,
  "scope": "ALL",
  "active": false,
  "startedAt": "2026-07-01T10:00:00Z",
  "endedAt": "2026-07-01T10:15:00Z"
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-01T09:15:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/shifts/100/pauses/me/start"
}

Forbidden role, non-owner FOREMAN, or worker who did not join the shift:

Status: 403 Forbidden

{
  "timestamp": "2026-07-01T09:15:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Worker must join this shift before pausing",
  "path": "/api/v1/shifts/100/pauses/me/start"
}

Shift not found:

Status: 404 Not Found

{
  "timestamp": "2026-07-01T09:15:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Shift not found",
  "path": "/api/v1/shifts/100/pauses/me/start"
}

Shift is not ACTIVE:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T09:15:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Pause is available only while shift status is ACTIVE",
  "path": "/api/v1/shifts/100/pauses/me/start"
}

Duplicate start:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T09:15:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Personal pause is already active",
  "path": "/api/v1/shifts/100/pauses/me/start"
}

End without an active pause:

Status: 409 Conflict

{
  "timestamp": "2026-07-01T09:15:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "No active personal pause to end",
  "path": "/api/v1/shifts/100/pauses/me/end"
}

7. Salary Calculation

The backend is the source of truth for salary. Mobile clients must display server fields and must not calculate worker salary, foreman salary, actual premium pay, overtime, rule matching, or pay breakdown totals locally. The separately documented Pay Rules editor example is not a payable-result calculation.

Static break minutes and dynamic pause minutes are both unpaid deductions. Dynamic pause minutes are calculated from persisted pause intervals and merged as a union for each participant so overlapping personal and all-participant pauses are not double-counted.

Worker salary formula after close:

worker_payable_start = actualStartTime for attendance approved before shift start, or approvedAt/payableStartTime for attendance approved while ACTIVE
worker_duration_minutes = actualEndTime - worker_payable_start
worker_unpaid_minutes = attendance.breakMinutes + attendance.pauseMinutes
worker_worked_minutes = max(0, worker_duration_minutes - worker_unpaid_minutes)
worker_salary = worker_worked_minutes / 60 * attendance.hourlyRate when no premium rules apply

Static break placement:

- Static break is applied after clipping the worker payable interval to payableStartTime/actualEndTime.
- Dynamic pause intervals are removed according to their actual timestamps first.
- Static break minutes are then deducted from the remaining payable intervals in chronological order, earliest to latest.
- Premium rules apply only to the remaining payable intervals after dynamic pause and static break removal.
- If static break exceeds the remaining payable duration, all payable intervals are removed and workedMinutes/calculatedSalary clamp to zero.
- This rule is deterministic and auditable.
- Future timed/manual breaks may replace aggregate earliest-first deduction, but the MVP uses earliest-first static break deduction.

With configurable pay rules, PayCalculation.totalAmount is the scale-8 audit calculation amount. ShiftAttendance.calculatedSalary is the currency-settlement amount: PayCalculation.totalAmount rounded once to scale 2 with HALF_UP. The calculation uses the shift's frozen PayPolicy version, applies rules only to payable work time after unpaid deductions, and stores PayCalculation/PaySegment snapshots for audit.

Worker worked minutes cannot be negative. Static break minutes, or static break plus pause minutes, that exceed a worker's payable duration clamp worker_worked_minutes and worker_salary to zero. Pause calculations are clipped to the worker payable work interval, so all-pause or personal pause time before a late worker's payable start is not deducted from that worker.

Foreman salary formula after close:

foreman_duration_minutes = actualEndTime - actualStartTime
foreman_unpaid_minutes = shift.defaultBreakMinutes + shift.foremanPauseMinutes
foreman_worked_minutes = max(0, foreman_duration_minutes - foreman_unpaid_minutes)
foreman_salary = foreman_worked_minutes / 60 * shift.foremanHourlyRate

Foreman worked minutes cannot be negative. Static break minutes, or static break plus pause minutes, that exceed the foreman's payable duration clamp foreman_worked_minutes and foreman_salary to zero.

Foreman salary does not use premium rules in the initial implementation.

ShiftAttendance.calculatedSalary is rounded once to 2 decimal places with HALF_UP from the persisted PayCalculation.totalAmount. It is calculated only when close succeeds.

Get shift summary

Only FOREMAN or ADMIN.

GET /api/v1/shifts/{shiftId}/summary

Headers:

Authorization: Bearer <token>

Rules:

- FOREMAN can get summary only for a shift they created.
- ADMIN can get worker summary for any shift.
- WORKER is not allowed.
- Summary is available only for CLOSED shifts.
- The endpoint reads persisted workedMinutes and calculatedSalary from shift_attendance. It must never calculate, backfill, or reconstruct a PayCalculation snapshot.
- A legacy APPROVED attendance on a CLOSED shift without a PayCalculation snapshot uses its persisted calculatedSalary as its authoritative historical final amount. For that attendance, totalBaseAmount equals calculatedSalary, totalPremiumAmount is 0, and `payCalculation` is omitted. The backend must not create a snapshot retrospectively or recalculate the legacy salary.
- Only APPROVED attendance is included in workers.
- JOINED, REJECTED, and CANCELLED attendance is excluded.
- totalWorkers is the number of included APPROVED attendance records.
- totalSalary is the sum of included worker calculatedSalary currency-settlement values with scale 2. With premium pay enabled, this is the premium-aware worker total.
- totalBaseAmount is the scale-8 audit sum of worker PayCalculation.totalBaseAmount values, or persisted calculatedSalary for a legacy attendance without a snapshot.
- totalPremiumAmount is the scale-8 audit sum of worker PayCalculation.totalPremiumAmount values, or 0 for a legacy attendance without a snapshot.
- Because totalSalary sums independently currency-rounded attendance salaries while totalBaseAmount and totalPremiumAmount are audit components, totalSalary need not equal totalBaseAmount + totalPremiumAmount when a rounding delta exists.
- Worker summary remains limited to APPROVED worker attendance.
- Salary results subtract static break minutes and effective pause minutes, then clamp paid minutes to zero when unpaid minutes exceed the payable duration.
- Late approved worker salary starts from the worker payable start time, not the global shift actualStartTime.
- Only the owner FOREMAN receives worker `payCalculation`, and only for CLOSED, APPROVED worker rows with finalized calculatedSalary and an existing persisted PayCalculation snapshot.
- An existing degraded snapshot is returned with the canonical `UNAVAILABLE` semantics; it is not treated as legacy absence.
- ADMIN summary responses omit private foreman fields and all worker `payCalculation` breakdowns. ADMIN worker-breakdown visibility remains deferred for REST/mobile responses unless a future canonical docs change adds it.
- CANCELLED and DISCARDED shifts do not return summary because salary is not calculated.
- Workers are sorted by lastName ascending, firstName ascending, then workerId ascending.
- If an APPROVED attendance has null workedMinutes or calculatedSalary, the endpoint returns 409.
- The owner FOREMAN receives private foreman salary fields separately from workers: foremanWorkedMinutes, foremanPauseMinutes, foremanHourlyRate, and foremanSalary.
- foremanWorkedMinutes uses max(0, actualEndTime - actualStartTime - ShiftSession.defaultBreakMinutes - foremanPauseMinutes).
- foremanSalary uses ShiftSession.foremanHourlyRate.
- WORKER never receives foreman salary fields.
- For the MVP REST/mobile API, ADMIN does not receive foreman salary fields.
- Future ADMIN/Vaadin visibility for foreman salary can be decided later.

Response for owner FOREMAN:

Status: 200 OK

{
  "shiftId": 100,
  "status": "CLOSED",
  "currencyLabel": "EUR",
  "totalWorkers": 1,
  "totalSalary": 120.00,
  "totalBaseAmount": 120.00000000,
  "totalPremiumAmount": 0.00000000,
  "foremanWorkedMinutes": 480,
  "foremanPauseMinutes": 0,
  "foremanHourlyRate": 25.00,
  "foremanSalary": 200.00,
  "workers": [
    {
      "attendanceId": 500,
      "workerId": 1,
      "firstName": "John",
      "lastName": "Worker",
      "workedMinutes": 480,
      "pauseMinutes": 0,
      "hourlyRate": 15.00,
      "salary": 120.00,
      "payCalculation": {
        "snapshotStatus": "COMPLETE",
        "totalRawSeconds": 28800,
        "totalRawMinutesExact": 480.0000,
        "totalBaseAmount": 120.00000000,
        "totalPremiumAmount": 0.00000000,
        "totalAmount": 120.00000000,
        "segments": [
          {
            "snapshotStatus": "COMPLETE",
            "start": "2026-07-01T08:05:00Z",
            "end": "2026-07-01T16:05:00Z",
            "payableSeconds": 28800,
            "payableMinutesExact": 480.0000,
            "payableMinutes": 480,
            "baseHourlyRate": 15.00,
            "appliedRules": [],
            "stackingStrategy": "ADD",
            "effectivePremiumPercent": 0.0,
            "effectiveHourlyRate": 15.00,
            "baseAmount": 120.00000000,
            "premiumAmount": 0.00000000,
            "totalAmount": 120.00000000
          }
        ]
      }
    }
  ]
}

Response for ADMIN:

Private foreman salary fields are omitted. ADMIN summary responses contain worker totals and worker rows only.

Status: 200 OK

{
  "shiftId": 100,
  "status": "CLOSED",
  "currencyLabel": "EUR",
  "totalWorkers": 1,
  "totalSalary": 120.00,
  "totalBaseAmount": 120.00000000,
  "totalPremiumAmount": 0.00000000,
  "workers": [
    {
      "attendanceId": 500,
      "workerId": 1,
      "firstName": "John",
      "lastName": "Worker",
      "workedMinutes": 480,
      "pauseMinutes": 0,
      "hourlyRate": 15.00,
      "salary": 120.00
    }
  ]
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/shifts/100/summary"
}

WORKER or non-owner FOREMAN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/shifts/100/summary"
}

Shift not found:

Status: 404 Not Found

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Shift not found",
  "path": "/api/v1/shifts/100/summary"
}

Shift is not CLOSED:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Shift summary is available only for CLOSED shifts",
  "path": "/api/v1/shifts/100/summary"
}

Approved attendance has incomplete salary calculation:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Approved attendance has incomplete salary calculation",
  "path": "/api/v1/shifts/100/summary"
}

Get my shift history

Only authenticated user.

GET /api/v1/me/shifts

Rules:

- WORKER sees only attendance records where the current user is the worker.
- FOREMAN and ADMIN also see only their own worker-attendance records for this endpoint, not shifts they manage.
- OPEN, ACTIVE, CLOSED, CANCELLED, and DISCARDED shifts are included.
- CLOSED shifts return workedMinutes and calculatedSalary when those values were already calculated and stored.
- OPEN, ACTIVE, CANCELLED, DISCARDED, and unapproved attendance may return null workedMinutes and calculatedSalary.
- Authorization to read personal attendance history does not by itself grant access to a PayCalculation audit snapshot. WORKER may receive `payCalculation` only for their own CLOSED, APPROVED attendance with finalized calculatedSalary and an existing persisted snapshot. FOREMAN may receive it under the same conditions only for their own worker attendance, never for managed workers through this endpoint.
- ADMIN may read only their own permitted attendance-history rows, but ADMIN responses omit `payCalculation` entirely. ADMIN REST/mobile worker audit-breakdown visibility remains deferred.
- The property is omitted for non-final attendance and for legacy CLOSED APPROVED attendance without a snapshot. Its omission does not remove or alter any other permitted persisted history fields.
- An existing degraded snapshot returned to a permitted WORKER or FOREMAN caller has canonical `snapshotStatus: "UNAVAILABLE"` semantics; it is not legacy absence.
- This endpoint reads persisted attendance and snapshot fields only. It must never calculate, backfill, or reconstruct a PayCalculation snapshot.
- When included, payCalculation totals and segment money fields are scale-8 audit data; calculatedSalary is the separately stored scale-2 currency-settlement value and can differ from those audit components by a rounding delta.
- For legacy CLOSED APPROVED attendance without a PayCalculation snapshot, calculatedSalary remains the authoritative historical final amount; any returned totalBaseAmount equals calculatedSalary, totalPremiumAmount is 0, and payCalculation/detailed breakdown is omitted according to the DTO's optional-field convention.
- CLOSED approved attendance includes paymentStatus so the worker can see whether the payroll item is UNPAID, PAYMENT_REQUESTED, or PAID.
- The response includes pauseState for active shift display and pauseMinutes after close-time salary calculation.
- The response includes payableStartTime when the backend knows the worker's effective salary start.
- Results are sorted by joinedAt descending, then attendanceId descending.
- Compatibility contract: this existing endpoint keeps its current top-level JSON array response and does not accept the new pagination contract. This change does not alter or later repurpose its body shape, default contents, ordering, authorization, or field visibility; any future deprecation requires a separate versioned decision. During the backend-first interval it remains available to the installed mobile, while the new dashboard/history uses the separate page endpoint below.
- The response does not expose User entities, worker records, email, or passwordHash.
- The repository fetches attendance with shift in one query to avoid N+1 loading.

Response for a WORKER or FOREMAN accessing their own finalized worker attendance:

[
  {
    "shiftId": 100,
    "attendanceId": 500,
    "companyId": 10,
    "companyName": "Acme Construction",
    "currencyLabel": "EUR",
    "title": "Tuesday 10:00 - Acme Construction",
    "location": "Cologne",
    "status": "CLOSED",
    "actualStartTime": "2026-07-01T08:05:00Z",
    "actualEndTime": "2026-07-01T17:00:00Z",
    "attendanceStatus": "APPROVED",
    "paymentStatus": "UNPAID",
    "paused": false,
    "globalPauseActive": false,
    "hourlyRate": 15.00,
    "breakMinutes": 0,
    "payableStartTime": "2026-07-01T08:05:00Z",
    "pauseMinutes": 0,
    "workedMinutes": 480,
    "calculatedSalary": 120.00,
    "payCalculation": {
      "snapshotStatus": "COMPLETE",
      "totalRawSeconds": 28800,
      "totalRawMinutesExact": 480.0000,
      "totalBaseAmount": 120.00000000,
      "totalPremiumAmount": 0.00000000,
      "totalAmount": 120.00000000,
      "segments": [
        {
          "snapshotStatus": "COMPLETE",
          "start": "2026-07-01T08:05:00Z",
          "end": "2026-07-01T16:05:00Z",
          "payableSeconds": 28800,
          "payableMinutesExact": 480.0000,
          "payableMinutes": 480,
          "baseHourlyRate": 15.00,
          "appliedRules": [],
          "stackingStrategy": "ADD",
          "effectivePremiumPercent": 0.0,
          "effectiveHourlyRate": 15.00,
          "baseAmount": 120.00000000,
          "premiumAmount": 0.00000000,
          "totalAmount": 120.00000000
        }
      ]
    },
    "pauseState": {
      "allPaused": false,
      "allPauseStartedAt": null,
      "personallyPaused": false,
      "personalPauseStartedAt": null,
      "effectivePauseMinutes": 0
    }
  }
]

Worker history never returns foremanHourlyRate, foremanWorkedMinutes, foremanPauseMinutes, or foremanSalary.
An ADMIN response retains the other permitted persisted history fields but omits payCalculation entirely.
Salary and premium pay remain backend-calculated. Mobile should display persisted workedMinutes, pauseMinutes, payableStartTime, calculatedSalary, and any returned payCalculation without recalculating them.
Rounded payout minutes and payout amounts are returned by payroll endpoints. Mobile must not derive them from worker history.

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/me/shifts"
}

Get my shift history page (planned compatibility endpoint)

GET /api/v1/me/shifts/page?limit=20&cursor=<opaque-cursor>

This endpoint uses the same authorization, privacy, item DTO, persisted-data rules, and field semantics as `GET /api/v1/me/shifts`; only its top-level response and pagination parameters differ.

Rules:

- `limit` is optional, defaults to 20, and must be an integer from 1 through 20. Omit `cursor` for the newest page.
- Results are ordered by joinedAt descending, then attendanceId descending. A continuation returns only rows strictly older than the last `(joinedAt, attendanceId)` key represented by the opaque cursor, preserving deterministic traversal when newer records arrive.
- A cursor is issued only by this endpoint and must not be parsed, edited, or reused with managed history. A malformed or endpoint-incompatible cursor, or an out-of-range limit, returns 400 Bad Request without falling back to the first page.
- Dashboard uses `limit=5`. Full personal history uses `limit=20` and follows `nextCursor` through visible `Load more` actions. Search and filters, including date search/filtering, are deferred.

Response DTO: `MyShiftHistoryPageResponse`

Status: 200 OK

{
  "items": [
    {
      "shiftId": 100,
      "attendanceId": 500,
      "companyId": 10,
      "companyName": "Acme Construction",
      "currencyLabel": "EUR",
      "title": "Tuesday 10:00 - Acme Construction",
      "location": "Cologne",
      "status": "CLOSED",
      "actualStartTime": "2026-07-01T08:05:00Z",
      "actualEndTime": "2026-07-01T17:00:00Z",
      "attendanceStatus": "APPROVED",
      "paymentStatus": "UNPAID",
      "workedMinutes": 480,
      "calculatedSalary": 120.00
    }
  ],
  "nextCursor": "opaque-next-page-token",
  "hasMore": true
}

Each `items` element has the complete same shape and conditional fields as the legacy endpoint; the shortened example does not remove `pauseState`, `payCalculation`, or any other documented item property. `hasMore` is true exactly when `nextCursor` is non-null. The oldest page returns `"nextCursor": null` and `"hasMore": false`.

### Get my weekly summary

`GET /api/v1/me/weekly-summary`

The owner approved this contract and the business rules in
[SPEC.md §4.6](SPEC.md#46-worker-dashboard-weekly-summary).
Read-only, no body or query parameters. Require `Authorization: Bearer <token>`
and role WORKER. Resolve worker and current company from authentication.
The client cannot choose a worker, company, period or currency. Return
`Cache-Control: no-store`. This read has no effect on attendance or payouts.

**200 OK — WorkerWeeklySummaryResponse**

```json
{
  "timeZone": "Europe/Berlin",
  "weekStart": "2026-12-27T23:00:00Z",
  "weekEndExclusive": "2027-01-03T23:00:00Z",
  "workedMinutes": 887,
  "amounts": [
    { "currencyLabel": "EUR", "earnings": 256.75, "unpaid": 116.75 }
  ],
  "hasUnknownCurrency": false
}
```

All fields are required. The server reads one consistent snapshot, using its
current time, the company's IANA `timeZone` and active `weekStartsOn`. Return
UTC instants for the inclusive local week start and exclusive next local week
start. Select all own current-company CLOSED + APPROVED attendance with
`actualEndTime` in that interval. No history cursor, page limit or payment
filter applies. The existing history endpoints keep their contracts.

- `workedMinutes` is the non-negative integer sum of stored minutes across
  all eligible rows, or null if any are missing.
- `amounts` contains one entry for each distinct non-null persisted shift
  `currencyLabel`, in ascending Unicode code-point order. Preserve the exact
  label. Each monetary field is a non-negative scale-2 JSON decimal or null.
  Use exact decimal addition of stored `calculatedSalary` without rounding
  again. `earnings` includes every payment state. `unpaid` includes only
  `UNPAID` and `PAYMENT_REQUESTED`. A missing salary makes `earnings` null
  and also makes `unpaid` null for either included status. A missing or
  unrecognized payment status makes that group's `unpaid` null. A paid-only
  group has `unpaid: 0.00`. Never use `payoutAmount` or rounded minutes.
- `hasUnknownCurrency` is true if any eligible row has a null label. Include
  its minutes but omit its money. A true flag requires an explicit warning
  even when known labels exist. An empty week returns `workedMinutes: 0`,
  `amounts: []`, `hasUnknownCurrency: false`. Zero results on eligible rows
  retain their groups and numeric zero values.

After the requested 116.75 EUR row in the example becomes PAID, only
`unpaid` changes to `0.00`. A separate mixed-label example with incomplete
data and an unknown historical label returns the following. A paid EUR row
is complete. An `UNPAID` грн row lacks minutes and salary. A third row has
no stored currency label.

```json
{
  "timeZone": "Europe/Berlin",
  "weekStart": "2026-12-27T23:00:00Z",
  "weekEndExclusive": "2027-01-03T23:00:00Z",
  "workedMinutes": null,
  "amounts": [
    { "currencyLabel": "EUR", "earnings": 140.00, "unpaid": 0.00 },
    { "currencyLabel": "грн", "earnings": null, "unpaid": null }
  ],
  "hasUnknownCurrency": true
}
```

**Errors.** Use the standard error envelope with `timestamp`, `status`,
`error`, `message`, `path` and the indicated `code` where applicable. Return
no totals on error.

- 401 for missing, invalid, expired or revoked authentication. Preserve
  `SESSION_REVOKED` handling. 403 for FOREMAN or ADMIN.
- 409 `COMPANY_REQUIRED` for a WORKER without a company. 409
  `PAY_POLICY_REQUIRED` if no current policy can be resolved.
- 409 `WEEKLY_SUMMARY_UNAVAILABLE` if the company timezone or week start
  is invalid or a scoped CLOSED + APPROVED record has no end instant.
- 5xx for server failures. Do not return an empty week for a failed read.

Get my managed shifts

GET /api/v1/me/managed-shifts

Purpose:

- The Foreman mobile dashboard needs a list of shifts created and managed by the current foreman.
- This endpoint must stay separate from `GET /api/v1/me/shifts`.
- `GET /api/v1/me/shifts` remains personal worker attendance history only.

Access rules:

- FOREMAN can list shifts where `createdBy` is the current user.
- ADMIN can call this endpoint and receives shifts where `createdBy` is the current user. Because ADMIN cannot create shifts through the REST/mobile API, this is normally empty for admins. Full admin listing is deferred to the Vaadin admin UI.
- WORKER is not allowed.
- Missing, invalid, or expired JWT returns 401.
- The endpoint does not include attendance data and does not recalculate salary.
- Results are sorted by createdAt descending, then shift id descending.
- Compatibility contract: this existing endpoint keeps its current top-level JSON array response and does not accept the new pagination contract. This change does not alter or later repurpose its body shape, default contents, ordering, authorization, or field visibility; any future deprecation requires a separate versioned decision. During the backend-first interval it remains available to the installed mobile, while the new dashboard/history uses the separate page endpoint below.
- The response uses shift DTO fields and does not expose User entities, passwordHash, company entity, createdAt, or updatedAt.

Response for owner FOREMAN:

Status: 200 OK

[
  {
    "id": 100,
    "companyId": 10,
    "companyName": "Acme Construction",
    "currencyLabel": "EUR",
    "title": "Tuesday 10:00 - Acme Construction",
    "location": "Cologne",
    "status": "OPEN",
    "joinCode": "ABCD12",
    "actualStartTime": null,
    "actualEndTime": null,
    "defaultBreakMinutes": 0,
    "defaultHourlyRate": 15.00,
    "foremanHourlyRate": 25.00,
    "pauseState": {
      "allPaused": false,
      "allPauseStartedAt": null,
      "personallyPaused": false,
      "personalPauseStartedAt": null,
      "effectivePauseMinutes": null
    },
    "createdBy": 5
  }
]

foremanHourlyRate is included only for FOREMAN users who own the managed shift. WORKER cannot call this endpoint. For the MVP REST/mobile API, ADMIN does not receive foremanHourlyRate.

Response for ADMIN:

Status: 200 OK

[]

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/me/managed-shifts"
}

WORKER:

Status: 403 Forbidden

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/me/managed-shifts"
}

Get my managed shifts page (planned compatibility endpoint)

GET /api/v1/me/managed-shifts/page?limit=20&cursor=<opaque-cursor>

This endpoint uses the same authorization, privacy, item DTO, persisted-data rules, and owner filtering as `GET /api/v1/me/managed-shifts`; only its top-level response and pagination parameters differ.

Rules:

- `limit` is optional, defaults to 20, and must be an integer from 1 through 20. Omit `cursor` for the newest page.
- Results are ordered by createdAt descending, then shift id descending. A continuation returns only records strictly older than the cursor's `(createdAt, shiftId)` key. The sort fields need not be exposed in each item.
- A cursor is issued only by this endpoint and cannot be reused with personal history. Malformed or endpoint-incompatible cursors and out-of-range limits return 400 Bad Request.
- Dashboard uses `limit=5`. Full FOREMAN Shifts uses `limit=20` and visible `Load more` until `nextCursor` is null. Search and filters, including date search/filtering, are deferred.

Response DTO: `ManagedShiftPageResponse`

Status: 200 OK

{
  "items": [
    {
      "id": 100,
      "companyId": 10,
      "companyName": "Acme Construction",
      "currencyLabel": "EUR",
      "title": "Tuesday 10:00 - Acme Construction",
      "location": "Cologne",
      "status": "OPEN",
      "joinCode": "ABCD12",
      "actualStartTime": null,
      "actualEndTime": null
    }
  ],
  "nextCursor": "opaque-next-page-token",
  "hasMore": true
}

Each `items` element has the complete same shape and role-conditioned fields as the legacy endpoint; the shortened example does not remove rates, `pauseState`, or `createdBy`. `hasMore` is true exactly when `nextCursor` is non-null. The oldest page returns `"nextCursor": null` and `"hasMore": false`. ADMIN receives the same empty page envelope when no owned shifts exist; WORKER still receives 403.

8. Pay Policies and Premium Pay

### Configurable Pay Rules / Premium Pay

Premium pay is backend-owned. Mobile must not calculate premium pay, rule matches, overtime, or pay breakdown totals.

The sole client-side calculation exception is an illustrative editor preview on the FOREMAN Pay Rules screen. When `Company.defaultWorkerHourlyRate` is configured and the foreman enters one rule percentage, mobile may display `base rate * entered percentage / 100` as the premium per hour and `base rate + that one premium` as the example rate if only that rule applied. For 20 and 25%, the permitted copy is `Premium: +5.00 EUR/hour` and `Rate with this rule only: 25.00 EUR/hour`, using the current Company.currencyLabel. The preview is non-authoritative and must not evaluate rule applicability, time segments, stacking across rules, daily/weekly/monthly overtime, salary, payout, or totals. It must not use `defaultForemanHourlyRate`, because foreman premium pay is deferred. Persisted calculations and all payable results remain backend-owned.

Domain contract:

- Company owns an immutable, versioned PayPolicy.
- Editing a policy creates a new version and does not mutate old versions.
- Company must always have a current default PayPolicy after company creation or migration.
- Backend creates a default empty PayPolicy version for a company if needed by onboarding or migration.
- Shift start freezes/resolves the current company PayPolicy version onto the shift.
- If shift start cannot resolve a current PayPolicy version because the invariant is broken, the backend returns 409 Conflict with code PAY_POLICY_REQUIRED.
- The backend must not silently start a shift without a frozen PayPolicy version.
- Historical CLOSED calculations must not change when the current policy changes later.
- Initial implementation applies premium rules only to worker attendance payroll.
- Foreman premium pay is deferred unless a later docs update explicitly specifies it.
- MVP supports percentage premiums only.
- Percentages support decimals such as 37.5 and must use decimal-safe backend types such as BigDecimal.
- premiumPercent must be a decimal from 0.0000 to 1000.0000 inclusive.
- premiumPercent supports a maximum scale of 4 decimal places.
- Invalid premiumPercent values return 400 validation errors.
- 0 is allowed to support temporary/no-op enabled rules, but UI may warn.
- No legal, country, Saturday, Sunday, night, overtime, or holiday premium values are hardcoded.
- No default premium applies unless explicitly configured.
- Company.timeZone is the source of truth for policy day, week, and holiday boundaries.
- PayPolicy defines weekStartsOn. Recommended default is MONDAY.
- Holiday dates are manual company-configured local dates in the company/policy timezone. No country-specific holiday calendars are included in the MVP.
- Work crossing midnight or DST boundaries must use real instants/durations and policy timezone-local boundaries.

Rule types:

MVP:

TIME_OF_DAY
DAILY_OVERTIME
WEEKLY_OVERTIME
MONTHLY_OVERTIME
DAY_OF_WEEK
HOLIDAY

Future/deferred:

fixed amount per hour
site/project rules
worker-specific overrides
travel/on-call/consecutive-hours rules

Stacking:

ADD
HIGHEST_ONLY

ADD sums all applicable percentage premiums against the base rate. HIGHEST_ONLY applies only the highest applicable premium. Stacking is PayPolicy.stackingStrategy.

The API enum names and persisted policy model are `ADD`, `HIGHEST_ONLY`, `TIME_OF_DAY`, `DAILY_OVERTIME`, `WEEKLY_OVERTIME`, `MONTHLY_OVERTIME`, `DAY_OF_WEEK`, and `HOLIDAY`. Mobile presentation copy may be friendlier, but must not rename these contract values. `thresholdMinutes` remains the API representation for overtime conditions even when mobile presents hours. For example, 180 payable hours is `10800` minutes, a configurable threshold rather than a hardcoded default.

Calculation pipeline:

approved payable intervals -> payableStartTime/actualEndTime clipping -> dynamic pause removal by timestamp -> earliest-first static break deduction -> time segmentation -> rule evaluation -> stacking -> pay breakdown -> totals

Premium rules apply only to payable work time after unpaid deductions. Existing static breaks and dynamic pauses remain unpaid. Late workers use backend payableStartTime. CANCELLED and DISCARDED shifts are non-payable and excluded. Short saved CLOSED shifts can still produce zero payable and premium amounts.

Static break placement:

- Static break is applied after clipping the worker payable interval to payableStartTime/actualEndTime.
- Dynamic pause intervals are removed according to their actual timestamps first.
- Static break minutes are then deducted from the remaining payable intervals in chronological order, earliest to latest.
- Premium rules apply only to the remaining payable intervals after dynamic pause and static break removal.
- If static break exceeds the remaining payable duration, all payable intervals are removed and workedMinutes/calculatedSalary clamp to zero.
- This rule is deterministic and auditable.
- Future timed/manual breaks may replace aggregate earliest-first deduction, but the MVP uses earliest-first static break deduction.

Static break examples:

- Shift 20:00-04:00 local time with static break 60 and no pauses: the break removes 20:00-21:00 local payable time. Premiums start applying only to the remaining payable intervals.
- Shift 20:00-04:00 local time with dynamic pause 22:00-22:30 and static break 60: remove 22:00-22:30 first, then remove 60 minutes from the earliest remaining payable time.

Backend splits work whenever applicable rules may change:

- shift/payable interval start and end
- midnight/day boundary in Company.timeZone
- week boundary based on PayPolicy.weekStartsOn
- calendar-month boundary at local midnight on the first day of each month in Company.timeZone
- TIME_OF_DAY start/end, including ranges crossing midnight
- DAY_OF_WEEK boundary
- HOLIDAY date boundary
- DAILY_OVERTIME threshold crossing
- WEEKLY_OVERTIME threshold crossing
- MONTHLY_OVERTIME threshold crossing
- pause/break-adjusted payable interval boundaries if needed by the existing implementation

Overtime context:

- DAILY_OVERTIME, WEEKLY_OVERTIME, and MONTHLY_OVERTIME consider all relevant approved payable intervals for the same worker and company in the policy day/week/calendar month respectively.
- Daily, weekly, and monthly overtime threshold allocation is based on chronological payable interval/piece order in the company/policy timezone. The monthly counter resets at the company-local start of each calendar month, including for work crossing that boundary; it is not a rolling 30-day window.
- Ordering keys are payable interval/piece start, then attendancePayableStartTime falling back to payable interval start, then required stable DB/test id, then current flag only as the final deterministic fallback.
- shiftActualStartTime may be included as metadata, but it must not drive overtime allocation before payable interval ordering.
- Authoritative final calculation uses persisted/closing approved intervals only.
- Previous finalized payable minutes come from CLOSED shifts only. Other ACTIVE shifts are excluded from authoritative final overtime context except the shift currently being closed.
- ACTIVE in-progress estimate endpoints are not part of the MVP. If added later, they must be clearly non-authoritative.
- For the MVP, overtime calculation for a closing shift uses that shift's frozen PayPolicy version and includes previous finalized payable minutes in the same company timezone period as context.
- Previous finalized calculations are not rewritten.
- Existing finalized closed calculations are not automatically reopened/recalculated in the MVP.
- Therefore teams should close shifts in chronological order for exact overtime allocation until batch recalculation is added.

PayCalculation DTO:

{
  "snapshotStatus": "COMPLETE",
  "totalRawSeconds": 28800,
  "totalRawMinutesExact": 480.0000,
  "totalBaseAmount": 160.00000000,
  "totalPremiumAmount": 45.00000000,
  "totalAmount": 205.00000000,
  "segments": [
    {
      "snapshotStatus": "COMPLETE",
      "start": "2026-07-05T20:00:00Z",
      "end": "2026-07-05T22:00:00Z",
      "payableSeconds": 7200,
      "payableMinutesExact": 120.0000,
      "payableMinutes": 120,
      "baseHourlyRate": 20.00,
      "appliedRules": [],
      "stackingStrategy": "ADD",
      "effectivePremiumPercent": 0.0,
      "effectiveHourlyRate": 20.00,
      "baseAmount": 40.00000000,
      "premiumAmount": 0.00000000,
      "totalAmount": 40.00000000
    },
    {
      "snapshotStatus": "COMPLETE",
      "start": "2026-07-05T22:00:00Z",
      "end": "2026-07-06T04:00:00Z",
      "payableSeconds": 21600,
      "payableMinutesExact": 360.0000,
      "payableMinutes": 360,
      "baseHourlyRate": 20.00,
      "appliedRules": [
        {
          "id": 3001,
          "name": "Night",
          "type": "TIME_OF_DAY",
          "premiumPercent": 37.5
        }
      ],
      "stackingStrategy": "ADD",
      "effectivePremiumPercent": 37.5,
      "effectiveHourlyRate": 27.50,
      "baseAmount": 120.00000000,
      "premiumAmount": 45.00000000,
      "totalAmount": 165.00000000
    }
  ]
}

PayCalculation field descriptions:

- snapshotStatus is `COMPLETE` when the persisted calculation and all of its segment rule snapshots are readable; it is `UNAVAILABLE` when any persisted applied-rule snapshot is unavailable. `UNAVAILABLE` is audit-data degradation, not evidence that no premium rule applied.
- totalRawSeconds is the backend-calculated payable duration in seconds after unpaid deductions.
- totalRawMinutesExact is the exact payable duration in decimal minutes for audit.
- totalBaseAmount is an audit calculation amount at decimal scale 8 and is exactly the sum of persisted segment baseAmount values.
- totalPremiumAmount is an audit calculation amount at decimal scale 8 and is exactly the sum of persisted segment premiumAmount values.
- totalAmount is an audit calculation amount at decimal scale 8, exactly equals totalBaseAmount + totalPremiumAmount, and exactly equals the sum of persisted segment totalAmount values.
- ShiftAttendance.calculatedSalary is the separate currency-settlement value: totalAmount rounded once to scale 2 with HALF_UP.
- segments contains explainable PaySegment rows/snapshots.

PaySegment field descriptions:

- snapshotStatus is `COMPLETE` when the persisted appliedRules snapshot is readable and complete. It is `UNAVAILABLE` when the persisted appliedRulesSnapshot JSON is invalid or unreadable.
- start and end are UTC instants for the segment.
- payableSeconds is the backend-calculated segment duration in seconds.
- payableMinutesExact is the exact segment duration in decimal minutes for audit.
- payableMinutes is display-oriented integer minutes.
- baseHourlyRate is the attendance base hourly rate snapshot.
- When snapshotStatus is `COMPLETE`, appliedRules is the complete persisted snapshot of rules that affected the segment and may be `[]` only when the complete snapshot records no applicable rules. When snapshotStatus is `UNAVAILABLE`, appliedRules is `null`, never `[]`; persisted duration and money fields may still be returned. Clients must not infer that premium rules were absent.
- stackingStrategy is the policy stacking strategy used for the segment.
- effectivePremiumPercent is the resulting premium percentage after stacking.
- effectiveHourlyRate is the base hourly rate plus effective premium.
- baseAmount, premiumAmount, and totalAmount are audit calculation amounts at decimal scale 8. The backend computes each segment once from seconds/exact duration at this scale and must not currency-round individual segments to scale 2. Each segment totalAmount exactly equals baseAmount + premiumAmount.

Seconds, exact minutes, and PayCalculation/PaySegment money amounts are backend-calculated audit fields. Amount math uses seconds/exact duration, not display-oriented payableMinutes. Persisted calculation header values are sums of persisted segment values, and the four audit identities must hold exactly at scale 8: totalBaseAmount = sum(segment baseAmount), totalPremiumAmount = sum(segment premiumAmount), totalAmount = totalBaseAmount + totalPremiumAmount, and totalAmount = sum(segment totalAmount). Mobile may display simplified hours/minutes and format audit amounts, but must not calculate premium pay or derive amounts locally.

Backend must persist enough PayCalculation and PaySegment snapshot data to explain historical calculations after policy changes. appliedRules are snapshots with rule id, name, type, and premium percent. If appliedRulesSnapshot JSON cannot be read, the backend must expose `snapshotStatus: "UNAVAILABLE"` and `appliedRules: null`, and log/observe the persistence corruption; it must never serialize it as an empty list. This is distinct from a legacy attendance with no PayCalculation at all, whose payCalculation remains null or absent under the legacy fallback contract.

Acceptance examples:

A. Simple regular shift: 20.00/h, 08:00-16:00, no premium => 8h base.
B. Night boundary: 18:00-04:00, night 22:00-06:00 +25% => regular segment then night segment.
C. Configurable percentage: night +37.5% must be used exactly.
D. Daily overtime: 08:00-20:00, after 8h +50% => first 8h regular, 4h overtime.
E. Multiple sessions: 08:00-12:00 and 14:00-20:00 => daily total 10h, final 2h overtime.
F. ADD stacking: night +25%, Sunday +50%, overtime +50%, base 20.00 => effective hourly rate 45.00.
G. HIGHEST_ONLY stacking with the same rules and base 20.00 => effective hourly rate 30.00.
H. Saturday to Sunday shift: Sunday premium starts at the policy timezone day boundary.
I. Policy modification: old finalized calculations preserve old rule values.

Validation:

- enabled rule must have valid condition config
- premiumPercent must be a decimal from 0.0000 to 1000.0000 inclusive
- premiumPercent supports a maximum scale of 4 decimal places
- invalid premiumPercent values return 400 validation errors
- 0 is allowed to support temporary/no-op enabled rules
- TIME_OF_DAY start/end cannot be equal
- TIME_OF_DAY may cross midnight
- DAILY_OVERTIME/WEEKLY_OVERTIME/MONTHLY_OVERTIME thresholds are stored as integer minutes; UI may accept decimal hours
- overtime threshold must be greater than 0
- DAY_OF_WEEK supports any weekday set, not hardcoded Saturday/Sunday
- HOLIDAY requires explicit local dates and optional labels
- invalid configs return 400 with field errors
- updating policy creates a new version and does not mutate old versions

Authorization and privacy:

- FOREMAN can manage pay policy for their current company.
- WORKER cannot edit policy.
- WORKER can read only calculation results relevant to their own attendance after close.
- ADMIN REST/mobile policy endpoints are deferred.
- Worker never sees foreman salary/rate.
- Foreman sees worker premium breakdown for managed shifts and payouts.
- Company defaults and currency used by the editor are loaded from `GET /api/v1/me/company`; they are not part of immutable PayPolicyVersion data.

### Get my pay policy

Only FOREMAN.

GET /api/v1/me/pay-policy

Headers:

Authorization: Bearer <token>

Response:

Status: 200 OK

{
  "id": 2000,
  "companyId": 10,
  "version": 3,
  "active": true,
  "timeZone": "Europe/Berlin",
  "weekStartsOn": "MONDAY",
  "stackingStrategy": "ADD",
  "rules": [
    {
      "id": 3001,
      "name": "Night",
      "type": "TIME_OF_DAY",
      "enabled": true,
      "premiumPercent": 37.5,
      "condition": {
        "startTime": "22:00",
        "endTime": "06:00"
      }
    },
    {
      "id": 3002,
      "name": "Daily overtime after 8h",
      "type": "DAILY_OVERTIME",
      "enabled": true,
      "premiumPercent": 50.0,
      "condition": {
        "thresholdMinutes": 480
      }
    },
    {
      "id": 3003,
      "name": "Sunday",
      "type": "DAY_OF_WEEK",
      "enabled": true,
      "premiumPercent": 50.0,
      "condition": {
        "weekdays": ["SUNDAY"]
      }
    },
    {
      "id": 3004,
      "name": "Company holiday",
      "type": "HOLIDAY",
      "enabled": false,
      "premiumPercent": 100.0,
      "condition": {
        "dates": [
          {
            "date": "2026-12-25",
            "label": "Christmas"
          }
        ]
      }
    }
  ],
  "createdAt": "2026-07-01T10:00:00Z"
}

### Update my pay policy

Only FOREMAN.

PUT /api/v1/me/pay-policy

`PUT /api/v1/me/pay-policy` is the canonical update endpoint for the MVP. Do not add ADMIN REST policy endpoints unless a later docs update explicitly requires them.

Headers:

Authorization: Bearer <token>

Updating a policy creates a new immutable version. The response returns the new current version.

Request:

{
  "weekStartsOn": "MONDAY",
  "stackingStrategy": "HIGHEST_ONLY",
  "rules": [
    {
      "name": "Night",
      "type": "TIME_OF_DAY",
      "enabled": true,
      "premiumPercent": 25.0,
      "condition": {
        "startTime": "22:00",
        "endTime": "06:00"
      }
    },
    {
      "name": "Weekly overtime after 40h",
      "type": "WEEKLY_OVERTIME",
      "enabled": true,
      "premiumPercent": 50.0,
      "condition": {
        "thresholdMinutes": 2400
      }
    },
    {
      "name": "Monthly overtime after 180h",
      "type": "MONTHLY_OVERTIME",
      "enabled": true,
      "premiumPercent": 50.0,
      "condition": {
        "thresholdMinutes": 10800
      }
    }
  ]
}

Response:

Status: 200 OK

{
  "id": 2001,
  "companyId": 10,
  "version": 4,
  "active": true,
  "timeZone": "Europe/Berlin",
  "weekStartsOn": "MONDAY",
  "stackingStrategy": "HIGHEST_ONLY",
  "rules": [
    {
      "id": 3010,
      "name": "Night",
      "type": "TIME_OF_DAY",
      "enabled": true,
      "premiumPercent": 25.0,
      "condition": {
        "startTime": "22:00",
        "endTime": "06:00"
      }
    },
    {
      "id": 3011,
      "name": "Weekly overtime after 40h",
      "type": "WEEKLY_OVERTIME",
      "enabled": true,
      "premiumPercent": 50.0,
      "condition": {
        "thresholdMinutes": 2400
      }
    }
  ],
  "createdAt": "2026-07-02T10:00:00Z"
}

Validation error:

Status: 400 Bad Request

{
  "timestamp": "2026-07-02T10:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "rules[0].condition.endTime: must be different from startTime",
  "path": "/api/v1/me/pay-policy"
}

### List my pay policy versions

Only FOREMAN.

GET /api/v1/me/pay-policy/versions

Headers:

Authorization: Bearer <token>

Response:

Status: 200 OK

[
  {
    "id": 2001,
    "companyId": 10,
    "version": 4,
    "active": true,
    "timeZone": "Europe/Berlin",
    "weekStartsOn": "MONDAY",
    "stackingStrategy": "HIGHEST_ONLY",
    "ruleCount": 2,
    "createdAt": "2026-07-02T10:00:00Z"
  },
  {
    "id": 2000,
    "companyId": 10,
    "version": 3,
    "active": false,
    "timeZone": "Europe/Berlin",
    "weekStartsOn": "MONDAY",
    "stackingStrategy": "ADD",
    "ruleCount": 4,
    "createdAt": "2026-07-01T10:00:00Z"
  }
]

No separate `GET /api/v1/shifts/{shiftId}/pay-breakdown` endpoint is required for the MVP. Pay breakdown is exposed through shift summary, worker history/details, and optional detailed payroll DTO fields where documented.

9. Payroll Requests

Payroll Requests MVP adds a payment lifecycle separate from ShiftStatus.

ShiftStatus values are:

OPEN
ACTIVE
CLOSED
CANCELLED
DISCARDED

Do not add PAID or NOT_PAID to ShiftStatus.
Use CANCELLED only for pre-start cancellation. Use DISCARDED for an active short shift that the foreman explicitly chooses not to save.

Attendance payment status:

UNPAID
PAYMENT_REQUESTED
PAID

paymentStatus is stored on every ShiftAttendance row. New attendance starts as UNPAID, but only CLOSED, APPROVED, UNPAID attendance with persisted workedMinutes and calculatedSalary is payable. DISCARDED shift attendance is never payable.

Payout request status for MVP:

PENDING
APPROVED

REJECTED and CANCELLED are reserved future statuses. Do not expose reject or cancel endpoints in the MVP unless a later docs update explicitly adds them.

Backend is the source of truth for payroll. Mobile must not calculate salary, premium pay, overtime, rounded payable minutes, or payout amounts.

Data model proposal:

shift_attendance additions:

- paymentStatus
- paidAt

payout_requests:

- id
- companyId
- workerId
- managerForemanId
- currencyLabel snapshot (non-null for every new request)
- status
- rawPayableMinutesTotal
- payoutRoundedMinutesTotal
- totalBaseAmount
- totalPremiumAmount
- exactCalculatedAmountTotal, the existing persisted/response naming for request-level totalCalculatedSalary
- payoutAmount
- requestedAt
- approvedBy
- approvedAt
- paidAt
- createdAt
- updatedAt

payout_request_items:

- id
- payoutRequestId
- attendanceId
- shiftSessionId
- rawPayableMinutes
- payoutRoundedMinutes
- hourlyRate
- calculatedSalary
- totalBaseAmount
- totalPremiumAmount
- roundedItemAmountExact
- payoutAmount
- createdAt
- paidAt
- optional payCalculation snapshot/reference fields for detailed audit views

Payroll rounding:

- rawPayableMinutes is the already persisted ShiftAttendance.workedMinutes from the close flow.
- calculatedSalary is the persisted currency-settlement amount from the close flow. For policy-based attendance it is PayCalculation.totalAmount rounded once to scale 2 with HALF_UP; it is not a separately rounded sum of segments.
- payoutRoundedMinutes is calculated per attendance item by rounding rawPayableMinutes to the nearest 5 minutes with half-up midpoint behavior.
- If rawPayableMinutes is 0, payoutRoundedMinutes is 0.
- If rawPayableMinutes is greater than 0 and rounding would otherwise produce 0, payoutRoundedMinutes is 5.
- For non-premium attendance, roundedItemAmountExact is `payoutRoundedMinutes / 60 * hourlyRate`.
- For premium-aware attendance, the payout basis is stored attendance.calculatedSalary according to the backend payroll service.
- Rounded minutes remain informational/audit fields for payout rules and display, but they must not rescale or recalculate premium-aware salary on mobile.
- Mobile must not derive payout totals locally.
- payoutAmount is a whole-number money amount with no cents, calculated per attendance item by the backend payroll service using RoundingMode.CEILING.
- Because amounts are non-negative, CEILING means round up to the next whole currency unit when there is any fractional part.
- Item totalBaseAmount and totalPremiumAmount are scale-8 audit component totals copied/summed from the PayCalculation snapshot. Request totalBaseAmount and totalPremiumAmount are the corresponding scale-8 sums of persisted item audit components.
- Item calculatedSalary is the persisted currency-rounded attendance salary. Request exactCalculatedAmount (the existing response name for totalCalculatedSalary) is the sum of persisted item calculatedSalary values; payoutAmount is the sum of persisted item payoutAmount values.
- Audit component totals and currency-settlement calculatedSalary/payout totals are distinct views and need not be identical when the once-per-attendance rounding creates a delta.
- Preview, create, list, and approve responses include request-level aggregate totalBaseAmount, totalPremiumAmount, exactCalculatedAmount, and payoutAmount when their examples show premium totals.
- Payable-attendance rows use the nullable currencyLabel snapshotted on their shift. A payout preview/request may contain only items with the same non-null label. The created PayoutRequest persists that one label, which is authoritative for all its items; PayoutRequestItem does not duplicate it because mixed-label requests are forbidden. Later company setting changes cannot relabel historical money.
- currencyLabel remains display-only. Payroll never converts between labels or infers arithmetic rules from the text.
- Preview and create use the same backend calculation rules. Preview is non-binding; create always revalidates and recalculates server-side.
- Examples for payoutRoundedMinutes: 0 -> 0, 1 -> 5, 4 -> 5, 5 -> 5, 7 -> 5, 8 -> 10, 11 -> 10, 13 -> 15, 25 -> 25, 28 -> 30.

Example:

- rawPayableMinutes 467, hourlyRate 15.00
- payoutRoundedMinutes 465
- calculatedSalary from close flow: 116.75
- roundedItemAmountExact: 116.25
- payoutAmount: 117

Zero example:

- rawPayableMinutes 0, hourlyRate 15.00
- payoutRoundedMinutes 0
- calculatedSalary from close flow: 0.00
- roundedItemAmountExact: 0.00
- payoutAmount: 0

Audit-versus-settlement example for a premium-aware attendance:

- persisted PayCalculation.totalBaseAmount: 90.00400000
- persisted PayCalculation.totalPremiumAmount: 10.00000000
- persisted PayCalculation.totalAmount: 100.00400000
- persisted ShiftAttendance.calculatedSalary and payout basis: 100.00 (totalAmount rounded once with HALF_UP)
- item totalBaseAmount and totalPremiumAmount remain 90.00400000 and 10.00000000 as audit components; they must not be independently currency-rounded to make their sum equal calculatedSalary

Accordingly, payout response `totalBaseAmount`/`totalPremiumAmount` are scale-8 audit component totals, whereas `calculatedSalary`/`exactCalculatedAmount` and `payoutAmount` are currency-settlement totals derived from persisted attendance/item values. They may differ by a rounding delta.

### List my payable attendances

Only WORKER.

GET /api/v1/me/payable-attendances

Headers:

Authorization: Bearer <token>

Rules:

- Returns only attendance records owned by the current user.
- Returns only APPROVED attendance on CLOSED shifts.
- Returns only attendance with paymentStatus UNPAID.
- Results are sorted by shift actualEndTime descending, then attendanceId descending.
- Worker must belong to the same company as the attendance shift.
- The endpoint reads persisted workedMinutes and calculatedSalary. It does not recalculate close-time salary.
- The endpoint calculates payoutRoundedMinutes and payoutAmount on the backend for display and selection.
- The endpoint may include totalBaseAmount and totalPremiumAmount for detailed views as scale-8 audit components. They are distinct from the scale-2 calculatedSalary/payout basis when a rounding delta exists. For legacy CLOSED APPROVED attendance without a PayCalculation snapshot, totalBaseAmount equals persisted calculatedSalary and totalPremiumAmount is 0; its payout basis remains that persisted calculatedSalary. Payroll cards should keep showing raw payable time and final payoutAmount.
- `currencyLabel` is the nullable ShiftSession snapshot. A legacy row with `currencyLabel: null` remains visible for historical transparency, but it cannot be submitted in a new payout request because the backend cannot truthfully snapshot a request currency.
- Zero-minute, zero-amount attendance may be returned when it is otherwise payable so the worker can include it in a payout request and clear the payroll state.
- Worker never receives foremanHourlyRate, foremanWorkedMinutes, foremanPauseMinutes, or foremanSalary.

Response:

Status: 200 OK

[
  {
    "attendanceId": 500,
    "shiftId": 100,
    "companyId": 10,
    "companyName": "Acme Construction",
    "currencyLabel": "EUR",
    "title": "Tuesday 10:00 - Acme Construction",
    "location": "Cologne",
    "actualStartTime": "2026-07-01T08:05:00Z",
    "actualEndTime": "2026-07-01T17:00:00Z",
    "paymentStatus": "UNPAID",
    "rawPayableMinutes": 467,
    "payoutRoundedMinutes": 465,
    "hourlyRate": 15.00,
    "calculatedSalary": 116.75,
    "totalBaseAmount": 116.75000000,
    "totalPremiumAmount": 0.00000000,
    "payoutAmount": 117
  },
  {
    "attendanceId": 501,
    "shiftId": 101,
    "companyId": 10,
    "companyName": "Acme Construction",
    "currencyLabel": "EUR",
    "title": "Wednesday 10:00 - Acme Construction",
    "location": "Cologne",
    "actualStartTime": "2026-07-02T10:00:00Z",
    "actualEndTime": "2026-07-02T10:00:00Z",
    "paymentStatus": "UNPAID",
    "rawPayableMinutes": 0,
    "payoutRoundedMinutes": 0,
    "hourlyRate": 15.00,
    "calculatedSalary": 0.00,
    "totalBaseAmount": 0.00000000,
    "totalPremiumAmount": 0.00000000,
    "payoutAmount": 0
  }
]

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/me/payable-attendances"
}

FOREMAN or ADMIN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/me/payable-attendances"
}

### Preview my payout request

Only WORKER.

POST /api/v1/me/payout-requests/preview

Headers:

Authorization: Bearer <token>

Request:

{
  "attendanceIds": [500, 501]
}

Rules:

- attendanceIds is explicit selection by the worker.
- attendanceIds must not be empty.
- Duplicate attendanceIds return 400 Bad Request. The backend must not silently de-duplicate them.
- All selected attendance records must belong to the current worker.
- All selected attendance records must belong to the worker's current company.
- All selected attendance records must be APPROVED attendance on CLOSED shifts.
- DISCARDED shift attendance cannot be previewed because it is not payable.
- All selected attendance records must have workedMinutes and calculatedSalary already persisted.
- For legacy selected attendance without a PayCalculation snapshot, persisted calculatedSalary is the authoritative payout basis; item totalBaseAmount equals calculatedSalary and totalPremiumAmount is 0. Preview does not create a snapshot or recalculate that legacy salary.
- All selected attendance records must have paymentStatus UNPAID.
- Attendance with rawPayableMinutes 0 and payoutAmount 0 is allowed when it otherwise satisfies the payable rules.
- Already PAID attendance cannot be previewed for a new request.
- PAYMENT_REQUESTED attendance cannot be previewed for another pending request.
- For the MVP, all selected attendance records must belong to shifts created by the same foreman so one foreman can approve the whole request.
- Every selected attendance record must have a non-null shift currencyLabel. A null label is an unknown legacy value and returns 409 Conflict with the message `Attendance has no stored currency label and cannot be included in a payout request`; configuring the company now must not relabel that historical shift.
- All selected attendance records must have exactly the same non-null shift currencyLabel. Different labels return 409 Conflict with code `MIXED_CURRENCY_LABELS`; the worker must create separate requests. Comparison is exact over the preserved post-boundary-trimming code-point sequence stored at label creation; the backend does not normalize case or convert labels.
- Preview does not create PayoutRequest rows, does not create PayoutRequestItem rows, and does not change attendance paymentStatus.
- Preview is non-binding. Create revalidates and recalculates server-side because attendance payment state can change after preview.

Response:

Status: 200 OK

{
  "currencyLabel": "EUR",
  "rawPayableMinutes": 467,
  "payoutRoundedMinutes": 465,
  "exactCalculatedAmount": 116.75,
  "totalBaseAmount": 116.75000000,
  "totalPremiumAmount": 0.00000000,
  "payoutAmount": 117,
  "items": [
    {
      "attendanceId": 500,
      "shiftId": 100,
      "title": "Tuesday 10:00 - Acme Construction",
      "actualStartTime": "2026-07-01T08:05:00Z",
      "actualEndTime": "2026-07-01T17:00:00Z",
      "paymentStatus": "UNPAID",
      "rawPayableMinutes": 467,
      "payoutRoundedMinutes": 465,
      "hourlyRate": 15.00,
      "calculatedSalary": 116.75,
      "totalBaseAmount": 116.75000000,
      "totalPremiumAmount": 0.00000000,
      "payoutAmount": 117
    },
    {
      "attendanceId": 501,
      "shiftId": 101,
      "title": "Wednesday 10:00 - Acme Construction",
      "actualStartTime": "2026-07-02T10:00:00Z",
      "actualEndTime": "2026-07-02T10:00:00Z",
      "paymentStatus": "UNPAID",
      "rawPayableMinutes": 0,
      "payoutRoundedMinutes": 0,
      "hourlyRate": 15.00,
      "calculatedSalary": 0.00,
      "totalBaseAmount": 0.00000000,
      "totalPremiumAmount": 0.00000000,
      "payoutAmount": 0
    }
  ]
}

Premium-aware preview responses may include item-level or request-level `payCalculation` details in a future detailed view. For legacy items without a snapshot, any such optional payCalculation/detailed breakdown remains null or absent according to the DTO convention. Payroll cards should continue to show raw payable time and final payoutAmount only.

`currencyLabel` on this response is the one non-null label common to all selected shifts. It is the label that creation will snapshot on the PayoutRequest; item DTOs rely on that request-level label rather than repeat it.

Validation error:

Status: 400 Bad Request

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "attendanceIds: must not be empty",
  "path": "/api/v1/me/payout-requests/preview"
}

Duplicate attendanceIds:

Status: 400 Bad Request

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "attendanceIds: must not contain duplicates",
  "path": "/api/v1/me/payout-requests/preview"
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/me/payout-requests/preview"
}

FOREMAN or ADMIN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/me/payout-requests/preview"
}

Attendance not owned by current worker or not found:

Status: 404 Not Found

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Attendance not found",
  "path": "/api/v1/me/payout-requests/preview"
}

Attendance is not payable:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Attendance is not payable",
  "path": "/api/v1/me/payout-requests/preview"
}

Attendance is already included in another pending request:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Attendance is already included in a pending payout request",
  "path": "/api/v1/me/payout-requests/preview"
}

Attendance is already paid:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Attendance is already paid",
  "path": "/api/v1/me/payout-requests/preview"
}

Selected attendances have different approvers:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Payout request items must belong to shifts managed by the same foreman",
  "path": "/api/v1/me/payout-requests/preview"
}

Selected attendances have different currency labels:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Payout request items must use the same currency label",
  "path": "/api/v1/me/payout-requests/preview",
  "code": "MIXED_CURRENCY_LABELS"
}

The create endpoint returns the same `MIXED_CURRENCY_LABELS` conflict with path `/api/v1/me/payout-requests` when the selected shift snapshots differ.

Selected attendance has no stored currency label:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Attendance has no stored currency label and cannot be included in a payout request",
  "path": "/api/v1/me/payout-requests/preview"
}

### Create my payout request

Only WORKER.

POST /api/v1/me/payout-requests

Headers:

Authorization: Bearer <token>

Request:

{
  "attendanceIds": [500, 501]
}

Rules:

- attendanceIds is explicit selection by the worker.
- attendanceIds must not be empty.
- Duplicate attendanceIds return 400 Bad Request. The backend must not silently de-duplicate them.
- All selected attendance records must belong to the current worker.
- All selected attendance records must belong to the worker's current company.
- All selected attendance records must be APPROVED attendance on CLOSED shifts.
- DISCARDED shift attendance cannot be requested because it is not payable.
- All selected attendance records must have workedMinutes and calculatedSalary already persisted.
- For legacy selected attendance without a PayCalculation snapshot, persisted calculatedSalary is the authoritative payout basis; item totalBaseAmount equals calculatedSalary and totalPremiumAmount is 0. Create does not create a snapshot or recalculate that legacy salary.
- All selected attendance records must have paymentStatus UNPAID.
- Attendance with rawPayableMinutes 0 and payoutAmount 0 is allowed when it otherwise satisfies the payable rules.
- Already PAID attendance cannot be included in a new request.
- PAYMENT_REQUESTED attendance cannot be included in another pending request.
- For the MVP, all selected attendance records must belong to shifts created by the same foreman so one foreman can approve the whole request.
- Every selected attendance record must have a non-null shift currencyLabel; an unknown legacy label returns the same 409 Conflict described for preview.
- All selected attendance records must have exactly the same non-null shift currencyLabel, using the same exact comparison over the preserved post-boundary-trimming code-point sequence documented for preview. Mixed labels return 409 Conflict with code `MIXED_CURRENCY_LABELS`; the worker must create separate requests.
- Creation is transactional. If any selected attendance is invalid, no request is created and no attendance paymentStatus changes.
- Create recalculates all totals server-side and does not trust preview totals or client-side totals.
- On success, the backend creates a PENDING payout request, creates payout request items, snapshots exact and rounded item values, and sets selected attendance paymentStatus to PAYMENT_REQUESTED.
- On success, the backend also snapshots the selected common currencyLabel on PayoutRequest. Existing payout requests created before this feature keep `currencyLabel: null`; reads never infer a label from the current company.
- Request totalBaseAmount and totalPremiumAmount are sums of the item totals, including the legacy fallback values; the request exactCalculatedAmount and payoutAmount use the same persisted legacy salary basis.
- Premium totals and payCalculation references/snapshots may be included for detailed audit views.
- requestedAt is set by the backend to the current server time in UTC.

Response:

Status: 201 Created

{
  "id": 900,
  "companyId": 10,
  "companyName": "Acme Construction",
  "currencyLabel": "EUR",
  "workerId": 1,
  "workerFirstName": "John",
  "workerLastName": "Worker",
  "status": "PENDING",
  "rawPayableMinutes": 467,
  "payoutRoundedMinutes": 465,
  "exactCalculatedAmount": 116.75,
  "totalBaseAmount": 116.75000000,
  "totalPremiumAmount": 0.00000000,
  "payoutAmount": 117,
  "requestedAt": "2026-07-06T20:00:00Z",
  "approvedAt": null,
  "paidAt": null,
  "items": [
    {
      "attendanceId": 500,
      "shiftId": 100,
      "title": "Tuesday 10:00 - Acme Construction",
      "actualStartTime": "2026-07-01T08:05:00Z",
      "actualEndTime": "2026-07-01T17:00:00Z",
      "paymentStatus": "PAYMENT_REQUESTED",
      "rawPayableMinutes": 467,
      "payoutRoundedMinutes": 465,
      "hourlyRate": 15.00,
      "calculatedSalary": 116.75,
      "totalBaseAmount": 116.75000000,
      "totalPremiumAmount": 0.00000000,
      "payoutAmount": 117
    },
    {
      "attendanceId": 501,
      "shiftId": 101,
      "title": "Wednesday 10:00 - Acme Construction",
      "actualStartTime": "2026-07-02T10:00:00Z",
      "actualEndTime": "2026-07-02T10:00:00Z",
      "paymentStatus": "PAYMENT_REQUESTED",
      "rawPayableMinutes": 0,
      "payoutRoundedMinutes": 0,
      "hourlyRate": 15.00,
      "calculatedSalary": 0.00,
      "totalBaseAmount": 0.00000000,
      "totalPremiumAmount": 0.00000000,
      "payoutAmount": 0
    }
  ]
}

Validation error:

Status: 400 Bad Request

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "attendanceIds: must not be empty",
  "path": "/api/v1/me/payout-requests"
}

Duplicate attendanceIds:

Status: 400 Bad Request

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "attendanceIds: must not contain duplicates",
  "path": "/api/v1/me/payout-requests"
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/me/payout-requests"
}

FOREMAN or ADMIN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/me/payout-requests"
}

Attendance not owned by current worker or not found:

Status: 404 Not Found

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Attendance not found",
  "path": "/api/v1/me/payout-requests"
}

Attendance is not payable:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Attendance is not payable",
  "path": "/api/v1/me/payout-requests"
}

Attendance is already included in another pending request:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Attendance is already included in a pending payout request",
  "path": "/api/v1/me/payout-requests"
}

Attendance is already paid:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Attendance is already paid",
  "path": "/api/v1/me/payout-requests"
}

Selected attendances have different approvers:

Status: 409 Conflict

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Payout request items must belong to shifts managed by the same foreman",
  "path": "/api/v1/me/payout-requests"
}

### List my payout requests

Only WORKER.

GET /api/v1/me/payout-requests

Optional query:

status=PENDING
status=APPROVED

Rules:

- Returns payout requests created by the current worker.
- Worker sees only own payroll data.
- Worker never receives foreman salary or rate fields.
- Detailed views may include the worker's own premium totals and payCalculation snapshots after close.
- Legacy items without a PayCalculation snapshot keep their persisted calculatedSalary as the final amount, totalBaseAmount equal to that amount, totalPremiumAmount 0, and an optional payCalculation/detailed breakdown null or absent; list responses must not manufacture a snapshot.
- `currencyLabel` is the PayoutRequest's persisted label and is nullable only for a request created before the migration. It is never replaced with the current Company.currencyLabel.
- Results are sorted by requestedAt descending, then request id descending.

Response:

Status: 200 OK

[
  {
    "id": 900,
    "companyId": 10,
    "companyName": "Acme Construction",
    "currencyLabel": "EUR",
    "workerId": 1,
    "workerFirstName": "John",
    "workerLastName": "Worker",
    "status": "PENDING",
    "rawPayableMinutes": 467,
    "payoutRoundedMinutes": 465,
    "exactCalculatedAmount": 116.75,
    "totalBaseAmount": 116.75000000,
    "totalPremiumAmount": 0.00000000,
    "payoutAmount": 117,
    "requestedAt": "2026-07-06T20:00:00Z",
    "approvedAt": null,
    "paidAt": null,
    "items": [
      {
        "attendanceId": 500,
        "shiftId": 100,
        "title": "Tuesday 10:00 - Acme Construction",
        "actualStartTime": "2026-07-01T08:05:00Z",
        "actualEndTime": "2026-07-01T17:00:00Z",
        "paymentStatus": "PAYMENT_REQUESTED",
        "rawPayableMinutes": 467,
        "payoutRoundedMinutes": 465,
        "hourlyRate": 15.00,
        "calculatedSalary": 116.75,
        "totalBaseAmount": 116.75000000,
        "totalPremiumAmount": 0.00000000,
        "payoutAmount": 117
      }
    ]
  }
]

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/me/payout-requests"
}

FOREMAN or ADMIN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/me/payout-requests"
}

### List managed payout requests

Only FOREMAN.

GET /api/v1/me/managed-payout-requests

Optional query:

status=PENDING
status=APPROVED

Rules:

- Returns payout requests for the current foreman's company and shifts created by the current foreman.
- Default status filter is PENDING if status is omitted.
- A foreman does not see payout requests for another company.
- A foreman does not see payout requests containing shifts they do not manage.
- Worker identity, selected shifts/days, raw hours/minutes, exactCalculatedAmount, totalBaseAmount, totalPremiumAmount, payoutRoundedMinutes, and whole-number payoutAmount are available to the approving foreman through payroll DTOs for approval/audit data.
- Foreman detailed views may include worker premium totals and payCalculation snapshots for managed shifts/payouts.
- Legacy items without a PayCalculation snapshot use the same fallback in managed responses: persisted calculatedSalary is final, totalBaseAmount equals it, totalPremiumAmount is 0, and optional payCalculation/detailed breakdown is null or absent. Approval uses the payout request's persisted item/request amounts and does not recalculate or backfill legacy salary.
- `currencyLabel` is the PayoutRequest's persisted label and is nullable only for a request created before the migration. It is never replaced with the current Company.currencyLabel.
- Mobile request cards should display only raw payable time, whole-number payoutAmount, status, and selected days/items. They should hide exactCalculatedAmount and payoutRoundedMinutes unless a later detailed audit view is added.
- Foreman never receives another foreman's private salary or rate fields through payroll request DTOs.
- Results are sorted by requestedAt ascending, then request id ascending for PENDING requests.

Response:

Status: 200 OK

[
  {
    "id": 900,
    "companyId": 10,
    "companyName": "Acme Construction",
    "currencyLabel": "EUR",
    "workerId": 1,
    "workerFirstName": "John",
    "workerLastName": "Worker",
    "status": "PENDING",
    "rawPayableMinutes": 467,
    "payoutRoundedMinutes": 465,
    "exactCalculatedAmount": 116.75,
    "totalBaseAmount": 116.75000000,
    "totalPremiumAmount": 0.00000000,
    "payoutAmount": 117,
    "requestedAt": "2026-07-06T20:00:00Z",
    "approvedAt": null,
    "paidAt": null,
    "items": [
      {
        "attendanceId": 500,
        "shiftId": 100,
        "title": "Tuesday 10:00 - Acme Construction",
        "actualStartTime": "2026-07-01T08:05:00Z",
        "actualEndTime": "2026-07-01T17:00:00Z",
        "paymentStatus": "PAYMENT_REQUESTED",
        "rawPayableMinutes": 467,
        "payoutRoundedMinutes": 465,
        "hourlyRate": 15.00,
        "calculatedSalary": 116.75,
        "totalBaseAmount": 116.75000000,
        "totalPremiumAmount": 0.00000000,
        "payoutAmount": 117
      }
    ]
  }
]

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/me/managed-payout-requests"
}

WORKER or ADMIN:

Status: 403 Forbidden

{
  "timestamp": "2026-07-06T20:00:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/me/managed-payout-requests"
}

### Approve managed payout request

Only FOREMAN.

POST /api/v1/me/managed-payout-requests/{requestId}/approve

Headers:

Authorization: Bearer <token>

This endpoint does not accept a request body.

Rules:

- FOREMAN can approve only payout requests for their current company.
- FOREMAN can approve only payout requests where every selected attendance belongs to a shift created by that FOREMAN.
- The payout request must be PENDING.
- Every selected attendance must still have paymentStatus PAYMENT_REQUESTED.
- Approval is transactional. If any selected attendance is no longer PAYMENT_REQUESTED, the request is not approved.
- On success, the backend sets payout request status to APPROVED, sets approvedBy and approvedAt, sets item paidAt, and sets every selected attendance paymentStatus to PAID.
- Attendance paidAt is set to approvedAt in the MVP because approval is the payment-completion event.
- Future payment processing may separate approvedAt from paidAt.

Response:

Status: 200 OK

{
  "id": 900,
  "companyId": 10,
  "companyName": "Acme Construction",
  "currencyLabel": "EUR",
  "workerId": 1,
  "workerFirstName": "John",
  "workerLastName": "Worker",
  "status": "APPROVED",
  "rawPayableMinutes": 467,
  "payoutRoundedMinutes": 465,
  "exactCalculatedAmount": 116.75,
  "totalBaseAmount": 116.75000000,
  "totalPremiumAmount": 0.00000000,
  "payoutAmount": 117,
  "requestedAt": "2026-07-06T20:00:00Z",
  "approvedAt": "2026-07-07T09:30:00Z",
  "paidAt": "2026-07-07T09:30:00Z",
  "items": [
    {
      "attendanceId": 500,
      "shiftId": 100,
      "title": "Tuesday 10:00 - Acme Construction",
      "actualStartTime": "2026-07-01T08:05:00Z",
      "actualEndTime": "2026-07-01T17:00:00Z",
      "paymentStatus": "PAID",
      "rawPayableMinutes": 467,
      "payoutRoundedMinutes": 465,
      "hourlyRate": 15.00,
      "calculatedSalary": 116.75,
      "totalBaseAmount": 116.75000000,
      "totalPremiumAmount": 0.00000000,
      "payoutAmount": 117
    }
  ]
}

Missing, invalid, or expired token:

Status: 401 Unauthorized

{
  "timestamp": "2026-07-07T09:30:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Unauthorized",
  "path": "/api/v1/me/managed-payout-requests/900/approve"
}

WORKER, ADMIN, non-owner FOREMAN, or wrong company:

Status: 403 Forbidden

{
  "timestamp": "2026-07-07T09:30:00Z",
  "status": 403,
  "error": "Forbidden",
  "message": "Forbidden",
  "path": "/api/v1/me/managed-payout-requests/900/approve"
}

Payout request not found:

Status: 404 Not Found

{
  "timestamp": "2026-07-07T09:30:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Payout request not found",
  "path": "/api/v1/me/managed-payout-requests/900/approve"
}

Payout request is not pending:

Status: 409 Conflict

{
  "timestamp": "2026-07-07T09:30:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Payout request can only be approved when status is PENDING",
  "path": "/api/v1/me/managed-payout-requests/900/approve"
}

Selected attendance changed payment state:

Status: 409 Conflict

{
  "timestamp": "2026-07-07T09:30:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Payout request attendance is no longer payment requested",
  "path": "/api/v1/me/managed-payout-requests/900/approve"
}

10. Error Response Format

All API errors should use this format:

{
  "timestamp": "2026-07-01T10:00:00",
  "status": 409,
  "error": "Conflict",
  "message": "Shift can only be closed when status is ACTIVE",
  "path": "/api/v1/shifts/100/close"
}

11. Authorization Rules
WORKER:
- can see own profile
- can update only own first and last name through `PUT /api/v1/users/me`
- can read, start, confirm, resend, or cancel only their own verified email-change flow through `/api/v1/users/me/email-change` endpoints
- can change only their own password through `PUT /api/v1/users/me/password`; successful email/password changes revoke all earlier credential-version tokens
- can join company by company join code
- cannot read or update Company Settings or company default rates
- can join OPEN shifts and ACTIVE shifts in their company
- can see own shift history
- can see own premium pay breakdown after close where exposed by backend
- can pause/resume self on ACTIVE shifts where they have approved attendance
- can list own payable CLOSED attendance
- can create payout requests only from own CLOSED, APPROVED, UNPAID attendance in their company
- can list own payout requests

FOREMAN:
- can update only own first and last name through `PUT /api/v1/users/me`
- can use the same own email-verification and password-change endpoints and session-revocation rules as WORKER
- can create own company
- can get and update Company Settings only for own company through `GET`/`PUT /api/v1/me/company`
- can manage pay policy for their current company
- can create shift
- can start shift
- can close shift
- can save or discard an own short ACTIVE shift after backend short-shift validation
- can cancel own OPEN shift before start
- can approve attendance
- can see own managed shifts
- can see shift summary
- can see worker premium breakdown for managed shifts and payouts
- can pause/resume self on own ACTIVE shifts
- can pause/resume all participants on own ACTIVE shifts
- can list payout requests for their company and shifts they created
- can approve only PENDING payout requests for their company and shifts they created

ADMIN:
- cannot use the mobile-MVP `PUT /api/v1/users/me` name update
- cannot use the mobile-MVP own email/password update endpoints
- can read shift detail, list attendance, approve attendance, and see worker-only shift summary through current REST endpoints
- cannot create, start, close, cancel, or pause shifts through the REST/mobile API
- can call `GET /api/v1/me/managed-shifts`, normally returning an empty list because ADMIN REST shift creation is disabled
- does not receive foremanHourlyRate, foremanWorkedMinutes, foremanPauseMinutes, or foremanSalary through the MVP REST/mobile API
- cannot create or approve payout requests through the MVP REST/mobile API
- cannot manage pay policies through the MVP REST/mobile API
- cannot read or update Company Settings through the MVP REST/mobile API
- full user management is deferred until after the mobile MVP and should be implemented through the Vaadin admin dashboard
- mobile MVP has no ADMIN flow
