# ADR-0004: Login endpoints, Farmer Portal Session rows and hardening (SRS §3.1, §5.3, §5.5)

- **Status:** **Accepted — F1 to F10 below, plus hardening H1 to H3. TBD-06, TBD-07, TBD-08 and TBD-18 stay open in SRS Appendix G.**
- **Date:** 2026-10-06
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- Prompts 1 and 2 (ADR-0002, ADR-0003) can issue and verify tokens, but nothing issues them to a caller.
- REQ-FUNC-AUTH.1, .2 and .4 define three separate authentications: Collection Center Staff/Admin, Farmer (via a Farmer
  Portal Session, smartphone-enabled Farmers only) and Aggregator Management. REQ-FUNC-PORTAL.1 requires a Farmer
  Portal Session scoped to the Farmer's own id. Appendix B.8 defines `farmer_portal_session`.
- The SRS names no URL for any login, defines no lockout, and does not say who sets `farmer.portal_credentials_hash`.
- The Prompt 2 review found that Spring's own request errors (415, 406, missing parameters) fell into the generic 500 and
  that the 500 log line could carry an exception message holding SQL values or personal data.

## Hardening carried over from the Prompt 2 review

- **H1.** `GlobalExceptionHandler` keeps the real status of Spring's request errors (anything implementing
  `ErrorResponse`, including `ResponseStatusException`) but returns a fixed generic message chosen by status (404, 405,
  406, 415, otherwise "Invalid request"). `MethodArgumentTypeMismatchException` maps to 400. Only unexpected failures are
  logged as errors. The error body is always written as JSON, even when the client's `Accept` header excludes JSON.
- **H2.** The 500 log line never contains an exception message. It logs a copy of the exception chain in which each
  message is replaced by its class name, plus the original stack frames, the request method and the path.
- **H3.** `EndpointAuthorizationArchTest` also rejects a mapped method whose direct `@PreAuthorize` is `permitAll()`
  (unless the class is whitelisted) and accepts a class-level `@PreAuthorize` or `@Requires...` annotation.

## Decisions

**F1. Routes** (assumption: the SRS names none): `POST /api/v1/auth/staff/login`, `POST /api/v1/auth/portal/login`,
`POST /api/v1/auth/aggregator/login`. All three are exact POST matchers in `PublicEndpoints`, and nothing else is added
there. Consequence: an anonymous GET on a login path is not public and gets 401; an authenticated GET gets 405.

**F2. Request bodies.** Staff and Aggregator Management: `{ "username", "password" }`. Portal: `{ "mobileNumber", "password" }`.
Records with bean validation: `username` matches `^\S{1,50}$`, `mobileNumber` matches `^\S{1,20}$`, `password` is not
blank and at most 72 UTF-8 bytes (BCrypt silently ignores anything beyond 72). A failure is the generic 400
"Invalid request"; the input is never echoed. Usernames are looked up with the table collation `utf8mb4_unicode_ci`,
which is case-insensitive and PAD SPACE (trailing spaces are ignored); that is why whitespace is forbidden in
identifiers.

**F3. Response data** inside the standard envelope: `{ "token", "tokenType": "Bearer", "expiresAt" (ISO-8601 UTC), "role" }`.
No other claims and no ids.

**F4. One failure message per endpoint family**, identical for every cause, HTTP 401: staff and Aggregator Management
"Invalid username or password"; portal "Invalid mobile number or password". This is not the token message
"Invalid or expired authentication token". Causes that give the same response: unknown identity, wrong password,
Farmer is `FEATURE_PHONE`, Farmer is `SMARTPHONE` but has no `portal_credentials_hash`.

**F5. Exception design.** `InvalidCredentialsException extends RuntimeException`, not `AuthenticationException`
(which is handled as a token failure). It carries only its fixed message; `GlobalExceptionHandler` maps it to 401.

**F6. Timing and enumeration.** When the identity is unknown, or the Farmer is not smartphone-enabled or has no portal
hash, the service runs exactly one dummy `PasswordEncoder.matches` against a hash made once at startup with the
configured strength, so response time does not reveal which case occurred. The dummy comparison is for timing only; it
never authenticates anyone. For `FEATURE_PHONE` Farmers the real stored hash is never loaded or compared
(REQ-FUNC-AUTH.2: reject before checking credentials); the repository query also restricts the hash lookup to
`phone_type = 'SMARTPHONE'`.

**F7. `farmer_portal_session` row** (Appendix B.8). On a successful portal login, after the credentials are verified (outside any
transaction, so BCrypt never holds a connection; ADR-0005, H4), one transaction issues the token and inserts one row: random UUID `session_id`, the `farmer_id`, `session_token` = lowercase hex
SHA-256 of the issued JWT (64 characters, never the raw token), `expires_at` = the token's expiry, `created_at` by
default. If the insert fails, no token is returned (generic 500). The row is an audit record only: the filter never
looks it up, so the application tier stays stateless (REQ-NF-SCAL-6.1). This is a clarification of B.8, not a schema
change; no migration.

**F8. Token issuance returns its expiry.** `JwtTokenProvider.issueToken` returns `IssuedToken(value, expiresAt)`;
`issue` delegates to it. Issue and expiry times are truncated to whole seconds so the reported expiry equals the token's
`exp` exactly.

**F9. Claims.** Staff: role from `StaffRole.fromDatabaseValue` (the single mapping), `collectionCenterId` from the staff
row, identity = `staff_id`. Farmer: role `FARMER`, `farmerId` = identity = `farmer_id`, no `collectionCenterId`.
Aggregator Management: role `AGGREGATOR_MANAGEMENT`, identity = `official_id`, no other claim.

**F10. Out of scope, recorded as risks.** No lockout, rate limiting or credential issuance in this change. See Risks.

## Implementation notes

- Data access is Spring `JdbcClient` with named, parameterized SQL (ADR-0002, D5), auto-configured by
  `spring-boot-starter-jdbc`. One repository per table, SQL only. Four classes use `JdbcClient`: the three login
  repositories and the portal session repository; an ArchUnit test fixes that list.
- Only the three login repositories mention the credential columns; an ArchUnit test searches the sources for it.
- `AuthController` is on the endpoint-authorization whitelist (and only it, besides `HealthController`).
- No new dependency.

## What stays open

- **TBD-06** token expiry: still the 60-minute placeholder.
- **TBD-07** Staff vs Admin: Staff and Admin log in the same way and receive different roles only.
- **TBD-08** single affiliation: one `collection_center_id` per staff row.
- **TBD-18** provisioning of Aggregator Management identities and the first Collection Center Admin.
- Two further gaps proposed to the owner, not yet added to Appendix G: login brute-force protection, and the Farmer
  Portal credential issuance flow (who sets `portal_credentials_hash`).

## Risks

- No lockout or rate limiting: online password guessing is limited only by BCrypt cost.
- No path sets `portal_credentials_hash` or any staff or Aggregator Management hash, so no real login exists until
  accounts can be created (Component 2, TBD-18).
- `farmer.mobile_number` is matched exactly as stored; the format (country code, leading zero) is a Component 2 question.
- The `farmer_portal_session` table grows by one row per portal login and nothing deletes expired rows.

## Confirmation

Owner decision: [x] Accepted as recommended  [ ] Amended to: ______  Date: 2026-10-06
