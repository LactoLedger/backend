# ADR-0005: Data-layer RBAC and the read-only Aggregator Management guard (SRS §3.1, §2.8)

- **Status:** **Accepted — G1 to G8 below, plus hardening H4. TBD-06, TBD-07, TBD-08 and TBD-18 stay open in SRS Appendix G; four new TBDs (TBD-19 to TBD-22) are added.**
- **Date:** 2026-10-06
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- REQ-FUNC-AUTH.3 requires a Collection Center Admin's scope to be limited to their own center "at the data-access/query
  layer, not merely hidden in the UI" (SRS Invariant 6). REQ-FUNC-AUTH.4 gives Aggregator Management read-only,
  aggregate-only access. Invariant 9 limits a Farmer to their own data. REQ-FUNC-PORTAL.7 applies Invariant 6 to Inquiries.
- Prompts 1 to 3 (ADR-0002 to ADR-0004) verify identity and role per request. Nothing yet stops a correctly
  authenticated Admin of Center X from reading Center Y's rows once real repositories exist.
- Component 7 (Inquiries) is not built. A proof case is needed that the pattern works on real SQL, without adding
  production endpoints.

## Hardening carried over from the Prompt 3 review

**H4. Narrower transaction.** `AuthService.authenticateFarmerPortal` verifies credentials first, with no transaction
open, so the BCrypt comparison never holds a database connection. Only "issue token + insert `farmer_portal_session`
row" runs in one transaction, through an injected `TransactionOperations` (the auto-configured `TransactionTemplate`).
Unit tests use `TransactionOperations.withoutTransaction()`; one test uses a recording double to prove the
comparison runs outside the callback and the insert inside it. ADR-0004 F7 still holds: if the insert fails, no token is
returned and no row exists.

## Decisions

**G1. `CallerScope`** (`lk.lactoledger.auth`): a sealed interface with `CenterScope(collectionCenterId)` for Staff and
Admin, `FarmerScope(farmerId)` for a Farmer and `AggregateScope()` for Aggregator Management. `CallerScope.from(principal)`
is the only factory and switches exhaustively on `Role`. The records never print their ids.

**G2. `CurrentCaller`** (`lk.lactoledger.common.security`): the only class besides the filter that reads the security
context. `require()` returns the `AuthenticatedPrincipal` or throws an `AuthenticationException` (401). Controllers call
`CallerScope.from(currentCaller.require())` and pass the scope down. An ArchUnit rule keeps `SecurityContextHolder` inside
`common.security`.

**G3. Repository contract.** Every public method of a `@Repository` outside the four pre-authentication auth
repositories takes a `CallerScope`, and the scope decides the SQL: `CenterScope` adds `collection_center_id = :scopeId`,
`FarmerScope` adds `farmer_id = :scopeId`, `AggregateScope` on an individual-record method throws `AccessDeniedException`.
SQL strings are fixed constants chosen by a switch on the sealed type; only values are bound, by name. This is the
data-access-layer enforcement of Invariant 6. An ArchUnit rule checks the signature contract.

**G4. Service contract.** Every public method of a `@Service` outside `AuthService` carries `@PreAuthorize` (direct or
meta). New meta-annotation `@RequiresIndividualRecordAccess` = Farmer, Staff or Admin (everything except Aggregator
Management); aggregate-only methods use `@RequiresAggregatorManagement`. Defence in depth: the service annotation and the
repository scope check both reject Aggregator Management for individual records. An ArchUnit rule checks the annotations.

**G5. Not found beats forbidden for cross-boundary reads.** Zero rows from the repository becomes `ResourceNotFoundException`,
mapped to 404 "Resource not found". A request for another center's Inquiry, another Farmer's Inquiry and a non-existent id
return byte-identical responses, so the API is not an existence oracle. REQ-FUNC-AUTH.3 allows "not found or not authorized".
`InvalidRequestException` (page below 1, limit outside 1..100) maps to the generic 400.

**G6. Proof case:** `lk.lactoledger.inquiry.InquiryRepository` (read-only: `findById`, `findPage` newest first, `countByCollectionCenter`
for `AggregateScope` only) and `InquiryQueryService` (`@Transactional(readOnly = true)`). No production controller is added;
Component 7 owns the endpoints. `InquiryRow` never prints inquiry or reply text. Test-only `InquiryProbeController` shows the
intended controller shape.

**G7. Read-only Aggregator Management.** An ArchUnit rule fails any POST, PUT, PATCH or DELETE route that carries
`@RequiresAggregatorManagement` (the public `AuthController` is exempt). Collection-Center-scoped write routes carry
`@RequiresCollectionCenterRole`, so Aggregator Management gets 403 there; tests prove it through the real login flow.

**G8. Farmer to Collection Center link** (open, no schema change): `farmer` has no `collection_center_id` (Appendix B.1),
while REQ-FUNC-AUTH.3 and REQ-FUNC-PORTAL.6/.7 scope Farmers and Inquiries by the Farmer's "registered" center. Today only
`inquiry.collection_center_id` carries the link, so Farmer-scoped Admin reads work for Inquiries but not for Farmers, Milk
Intake Records or Disbursements as such. Proposed as TBD-21.

## What stays open

- **TBD-06** token expiry (60-minute placeholder). Tokens stay valid until they expire, even after a role or center change.
- **TBD-07** Staff vs Admin: identical permissions; a test pins that Staff and Admin of one center see byte-identical results.
  The `AdminOnlyActions` seam stays empty.
- **TBD-08** single affiliation, **TBD-18** account provisioning.
- New: **TBD-19** login brute-force protection, **TBD-20** Farmer Portal credential issuance flow, **TBD-21** missing Farmer to
  Collection Center link, **TBD-22** error texts in the §4.3.3 tables versus the standardized bodies of REQ-FUNC-AUTH.5/.6
  (ADR-0002 D1 chose the AUTH.5/.6 texts).
- **REQ-FUNC-PORTAL.10** says a Farmer reading another Farmer's data gets "Not authorized to access this resource". This
  ADR returns the generic 404 for Inquiries instead (G5) and does **not** decide the PORTAL.10 wording; it is an open item
  for Component 7. Likewise the §4.3.3 table for the Inquiry reply route says 403 for a cross-center reply; that is a write
  and out of scope here.

## Consequences

- A repository method without a scope, or a service method without a role annotation, fails the build.
- Aggregator Management can only ever receive aggregate figures; adding a write route for it fails the build.
- Staff and Admin results are identical until TBD-07 is decided.

## Confirmation

Owner decision: [x] Accepted as recommended  [ ] Amended to: ______  Date: 2026-10-06
