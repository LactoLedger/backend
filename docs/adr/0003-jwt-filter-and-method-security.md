# ADR-0003: JWT filter, deny-by-default and method security (SRS §3.1, §5.3, §5.5)

- **Status:** **Accepted — E1 to E7 below. TBD-06 and TBD-07 stay open in SRS Appendix G.**
- **Date:** 2026-10-05
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- Prompt 1 (ADR-0002) delivered `JwtTokenProvider`, `Role`, `AuthenticatedPrincipal` and the string-`error` envelope.
  Nothing yet verifies a token on incoming requests.
- REQ-FUNC-AUTH.5 requires a 401 for an expired, malformed or signature-invalid JWT *before any business logic runs*.
  REQ-FUNC-AUTH.6 requires a 403 when the caller's role does not permit the action. REQ-NF-SEC-3.3 requires JWT
  validation on every protected request and no raw database errors or stack traces in responses. REQ-NF-RELY-5.3
  requires a global error layer that logs and returns a standard 500.
- Until now `SecurityConfig` ended with `denyAll()`, so a forgotten authorization rule failed closed. Replacing it with
  "any authenticated caller" would fail open for new endpoints unless something else guards them.

## Decisions

**E1. Filter location.** `lk.lactoledger.common.security.JwtAuthenticationFilter`; `SecurityConfig` stays in
`lk.lactoledger.common`. `common.security` depends on `auth` (`JwtTokenProvider`); accepted for this task.

**E2. One place writes the 401.** Missing header: the filter does nothing and the chain's `authenticated()` rule produces
the 401 through the existing `AuthenticationEntryPoint`. Present but invalid header: the filter calls that same
`AuthenticationEntryPoint` bean. The 401 body is written nowhere else.

**E3. Strict header parsing.** Exactly one `Authorization` header, scheme `Bearer` (case-insensitive), one space, one
non-blank token with no whitespace. Anything else (Basic, `Bearer` alone, extra spaces, two headers) is an invalid-token 401.

**E4. Public paths in one holder.** `PublicEndpoints` (GET `/api/v1/health` only for now; Prompt 3 adds the login routes).
`SecurityConfig` permits them and the filter's `shouldNotFilter` skips them, both from that holder, so a stale or bad
token cannot block a public endpoint. The filter also skips CORS preflight (`OPTIONS`).

**E5. Secure by default.** `.anyRequest().denyAll()` becomes `.anyRequest().authenticated()`, with `@EnableMethodSecurity`.
An ArchUnit rule (`EndpointAuthorizationArchTest`) requires every mapped method of a `@RestController` to carry
`@PreAuthorize` (directly or via a meta-annotation), unless its class is on a one-constant whitelist
(`HealthController` now). A new endpoint therefore cannot be open to every logged-in role by accident. A second rule
keeps `SecurityContextHolder` inside `common.security`.

**E6. Meta-annotations** in `lk.lactoledger.auth`: `@RequiresFarmer`, `@RequiresCollectionCenterRole` (STAFF or ADMIN),
`@RequiresAggregatorManagement`, each a `@PreAuthorize` over the `ROLE_` authority of the matching `Role` values.
Nothing else. **No Admin-only annotation** exists (TBD-07); Staff and Admin are treated the same via the empty
`AdminOnlyActions` seam.

**E7. The filter is not a bean.** It is built inside the `SecurityFilterChain` configuration, so Boot cannot also
register it as a servlet filter. A test asserts there is no such bean or `FilterRegistrationBean`, that the chain holds
exactly one instance, and that a request validates its token once.

### Global exception handler

`GlobalExceptionHandler` (`@RestControllerAdvice`) returns the envelope with fixed messages: authentication errors →
401, `AccessDeniedException` → 403 (mapped explicitly, otherwise the catch-all would turn method-security denials
inside controllers into 500s), bean-validation and unreadable body → 400 "Invalid request", unmapped route → 404,
wrong method → 405, anything else → 500 "An unexpected error occurred". The 500 is logged with the throwable plus
request method and path only; no headers, body or parameters.

## What stays open

- **TBD-06** token expiry: still the 60-minute placeholder from ADR-0002.
- **TBD-07** Staff vs Admin: no Admin-only annotation or permission exists.

## Consequences

- Every new endpoint needs an explicit `@Requires...` annotation or a conscious whitelist entry; the build fails otherwise.
- `AccessDeniedHandler` is now reachable only for URL-level rules (none exist yet); method-security denials inside
  controllers are answered by the advice. Both produce the same 403 body.
- Spring's own request errors (415, 406, missing or mistyped parameters, `ResponseStatusException`) keep their status with a fixed generic message; only unexpected failures are logged as errors, and the log carries class names and stack frames but never exception messages (ADR-0004, H1 and H2).

## Confirmation

Owner decision: [x] Accepted as recommended  [ ] Amended to: ______  Date: 2026-10-05
