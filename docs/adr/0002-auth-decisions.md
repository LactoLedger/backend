# ADR-0002: Authentication & RBAC foundation decisions (SRS §3.1)

- **Status:** **Accepted — D1 to D7 below. TBD-06, TBD-07, TBD-08 and TBD-13 stay open in SRS Appendix G.**
- **Date:** 2026-10-05
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- SRS §3.1 (REQ-FUNC-AUTH.1–7) defines JWT authentication for three identity tiers, mapped to four role values in
  §4.3.1: `FARMER`, `COLLECTION_CENTER_STAFF`, `COLLECTION_CENTER_ADMIN`, `AGGREGATOR_MANAGEMENT`.
- Appendix B has no login identifier for Collection Center Staff/Admin (B.3 holds only `credentials_hash`), and no
  table at all for Aggregator Management identities, although REQ-FUNC-AUTH.4 requires them to authenticate
  separately. The SRS gives no way to create the first Collection Center Admin.
- SRS REQ-FUNC-AUTH.5 shows the 401 body as `{ "success": false, "error": "..." }` (two fields), while §4.3.2 defines a
  four-field envelope (`success`, `data`, `error`, `meta`) with `error` as a string. The code today serialises `error`
  as an object (`ApiError`), which matches neither.
- SRS §4.3.3 requires parameterized queries and forbids SQL string interpolation. TBD-13 (data-access library) is
  partially resolved by ADR-0001 (Flyway only).

## Decisions

**D1. Error bodies.** `error` is a plain string, as §4.3.2 says. The full four-field envelope is kept on errors, so a
401 serialises as
`{"success":false,"data":null,"error":"Invalid or expired authentication token","meta":null}`. The `ApiError` record is
removed. *Note:* AUTH.5 (and AUTH.6) show a two-field body while §4.3.2 defines four fields; this ADR resolves the
difference in favour of §4.3.2, which is the contract for "all internal API endpoints". The AUTH.5/6 text is not edited.

**D2. Staff login identifier.** `collection_center_staff` gets `username VARCHAR(50) NOT NULL` directly after
`staff_id`, with unique index `idx_staff_username` (migration V8). Appendix B.3 is updated to match.

**D3. Aggregator Management identity table.** New table `aggregator_management_official` (migration V9):
`official_id VARCHAR(36)` PK; `username VARCHAR(50) NOT NULL`; `credentials_hash VARCHAR(255) NOT NULL`;
`created_at` / `updated_at` with the same defaults as the other tables; unique index
`idx_aggregator_official_username`. No Collection Center column (cross-center by definition). Same ENGINE / CHARSET /
COLLATE as the other tables. Appendix B gains B.10; the table count becomes ten. How these identities are provisioned
is unspecified and is recorded as new TBD-18.

**D4. JWT role claim.** The claim uses the §4.3.1 values (`FARMER`, `COLLECTION_CENTER_STAFF`,
`COLLECTION_CENTER_ADMIN`, `AGGREGATOR_MANAGEMENT`). The database enum `collection_center_staff.role`
(`'STAFF'`, `'ADMIN'`) is mapped to these in exactly one place in code (`StaffRole`).

**D5. Data access for this component (TBD-13, second half).** Spring `JdbcClient` with named, parameterized SQL; no
JPA. This is the recommendation the owner accepted for the Auth component. It satisfies §4.3.3's parameterized-query
rule (the SRS wording "ORM or query-builder layer" is read as "parameterized access"). **TBD-13 stays open** for the
other components; this ADR does not choose their data-access library.

**D6. Libraries.**
- JWT: Spring Security's Nimbus-based support, `org.springframework.security:spring-security-oauth2-jose`, rather than
  a third-party JWT library. The signature algorithm is pinned to HS256 for both encode and decode.
- Passwords: BCrypt from `spring-security-crypto` (already on the classpath through Spring Security). Strength is
  configurable (`lactoledger.security.bcrypt-strength`, default 12). No Argon2 for now, since it needs BouncyCastle.

**D7. First Collection Center Admin.** The SRS has no creation path for it. No bootstrap migration and no default
account are added. Test fixtures only. The production bootstrap question is open (recorded under TBD-18).

### Verification of new dependencies (2026-10-05)

- `spring-security-oauth2-jose` 7.1.1 is managed: the Spring Boot 4.1.1 BOM imports `spring-security-bom`
  (`spring-security.version` = 7.1.1) and that BOM lists the artifact. Its POM brings `nimbus-jose-jwt` 10.9.1
  (compile). Sources: https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/4.1.1/spring-boot-dependencies-4.1.1.pom ,
  https://repo.maven.apache.org/maven2/org/springframework/security/spring-security-bom/7.1.1/spring-security-bom-7.1.1.pom ,
  https://repo.maven.apache.org/maven2/org/springframework/security/spring-security-oauth2-jose/7.1.1/spring-security-oauth2-jose-7.1.1.pom .
  The Boot starter `spring-boot-starter-oauth2-resource-server` also exists, but it adds resource-server auto-configuration
  that this component does not want, so the library is used directly.
- `net.jqwik:jqwik` and `com.tngtech.archunit:archunit-junit5` are **not** managed by the Boot 4.1.1 BOM (no entry).
  Versions are explicit in `pom.xml`, taken from Maven Central metadata: jqwik 1.10.1, archunit-junit5 1.5.1.
- The BOM manages JUnit Jupiter 6.0.3 (JUnit Platform 6.x), while jqwik-engine 1.10.1 declares JUnit Platform 1.14.4.
  Compatibility was proven by running, not assumed: `./mvnw dependency:tree` resolves jqwik-engine against
  `junit-platform-engine` 6.0.3, the jqwik properties execute under Surefire (1000 tries each), and a deliberately
  broken property fails the build. ArchUnit's core API is used for `ForbiddenNamesArchTest`.
- Implementation note: `spring.autoconfigure.exclude` in `application.yml` drops Boot's `UserDetailsServiceAutoConfiguration`,
  whose generated default-user password was being written to the log at startup. Identities come from the database
  and JWTs, so the default user is never wanted.

## What stays open

- **TBD-06** JWT / Farmer Portal Session expiry: `lactoledger.jwt.expiry-minutes` defaults to 60 as a placeholder.
- **TBD-07** Staff vs Admin permission split: the Admin-only action set exists as an empty seam; no permission is invented.
- **TBD-08** Single affiliation: one `collectionCenterId` per staff principal is assumed.
- **TBD-13** Data-access library for the other components (D5 covers Auth only).
- **TBD-18 (new)** How Aggregator Management identities, and the first Collection Center Admin, are provisioned.

## Consequences

- Clients get one error shape everywhere (§4.3.2). The frontend must read `error` as a string.
- Schema grows to ten tables; V8 and V9 are the first post-Appendix-B migrations. V1–V7 are untouched.
- Staff log in by `username`, not by `staff_id`.
- Three code paths must never drift: the DB enum, the `Role` enum and the JWT claim. The single mapping and an
  ArchUnit rule guard that and the forbidden names (REQ-FUNC-AUTH.7).
- No account can exist in production until TBD-18 is decided. This blocks the first real login, not development.

## Confirmation

Owner decision: [x] Accepted as recommended  [ ] Amended to: ______  Date: 2026-10-05
