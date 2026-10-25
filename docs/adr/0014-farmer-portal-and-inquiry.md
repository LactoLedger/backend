# ADR-0014: Farmer Portal and Inquiry (SRS §3.7, Appendix B.7, B.9)

- **Status:** **Accepted for stage 1 (D1 to D5 below). Every decision is an ASSUMPTION unless it quotes the SRS. TBD-17 and TBD-22 stay open in SRS Appendix G; TBD-20 stays open. Later stages append to this file.**
- **Date:** 2026-10-25
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- Component 7 has four stages: (1) read side, receipt history and profile (REQ-FUNC-PORTAL.1, .2, .3, .10); (2) dashboard
  (REQ-FUNC-PORTAL.4, .5); (3) Inquiry submission and reply (REQ-FUNC-PORTAL.6 to .9); (4) hardening.
- SRS §4.3.4 had no `/api/v1/portal/*` routes. Knowledge base §2 (Farmer Portal Session) grants the Farmer read access to
  receipt history and profile/contact details; Constraint 8 and 8a say the Portal shows a Farmer their own data and nothing more.
- Scope comes from the verified token only (ADR-0002, ADR-0005 G1 to G7): `CallerScope.from(currentCaller.require())` is a
  `FarmerScope` for a Farmer token. ADR-0006 addendum 4 already keeps bank fields and the balance out of Farmer views.

## Decisions

**D1. Route contract (ASSUMPTION).** The Inquiry routes keep the SRS shape (`POST /api/v1/inquiries`,
`PUT /api/v1/inquiries/:id/reply`) and are built in stage 3. This stage adds `GET /api/v1/portal/receipts?page&limit` and
`GET /api/v1/portal/profile`. Both are Farmer-only (`@RequiresFarmer`) and are documented in SRS §4.3.4.

**D2. Foreign-scope parameter (ASSUMPTION; TBD-22 stays open).** A portal request that carries a `farmerId` query parameter
different from the caller's own, or any `collectionCenterId` parameter, is rejected with 403 and the REQ-FUNC-PORTAL.10 text
`Not authorized to access this resource`, inside the four-field envelope. The text lives in one constant,
`NotAuthorizedResourceException.MESSAGE`. A `farmerId` equal to the caller's own is ignored, not an error. The parameter never
changes the scope in any case. The check is one pure method on `PortalScopeGuard`, called first on every portal route. A
non-Farmer token never reaches it: method security answers 403 `Insufficient privileges for this action` first.

**D3. Receipt read placement (ASSUMPTION).** `SmsReceiptRepository` stays package-private (ADR-0009). Receipt history is read
through a new public `SmsReceiptHistoryRepository` in `lk.lactoledger.notification`, whose methods all take a `CallerScope`.
It joins `sms_receipt` to `milk_intake_record` and filters by `milk_intake_record.farmer_id`, so the receipt is found by the
Farmer who owns the Intake, not by the mobile number stored on the receipt (a number can change; the Intake cannot).
`FarmerScope` is the only supported scope. `ReceiptHistoryRow` has no mobile number. The notification package still depends on
neither `ledger` nor `pricing`, because the balance is read from the receipt row, not from the Ledger.

**D4. Profile fields (ASSUMPTION).** The profile returns only `mobileNumber`, `phoneType`, `contactDetails`,
`consentSignatureCaptured` and `consentTimestamp`. Never bank fields, the Ledger balance, `portal_credentials_hash`,
`collection_center_id` or `farmer_id` (REQ-FUNC-PDPA.10, Constraint 8). `FarmerRepository.findProfile` takes a `FarmerScope`
only and selects exactly those columns; it does not reuse `FarmerDetail`.

**D5. TBD-17 value set (ASSUMPTION; not built yet).** For stage 3 the Inquiry `status` is assumed to be `OPEN` and `REPLIED`.
TBD-17 is not resolved.

## Open and deferred

- TBD-20 (how Farmer Portal credentials are issued) is untouched.
- Stage 2 (dashboard), stage 3 (Inquiry write and reply) and stage 4 (hardening, mutation run) are not built.

## Stage 1 outcome

Built: `GET /api/v1/portal/receipts` and `GET /api/v1/portal/profile` (REQ-FUNC-PORTAL.2, .3, .10), with
`PortalScopeGuard`, `FarmerPortalService`, `SmsReceiptHistoryRepository`, `FarmerRepository.findProfile` and one handler in
`GlobalExceptionHandler`. No migration was needed. SRS Appendix F rows PORTAL.1, .2, .3 and .10 are `Done`; .4 to .9 are unchanged.

Test mapping (the Appendix F column keeps the TC IDs; the test classes are):

- PORTAL.1, TC-BB-PORTAL-01: shown by the AUTH.2 tests, no new test needed. `LoginEndpointsIntegrationTest`
  (`reqFuncAuth2_tcBbAuth02_givenSmartphoneFarmer_whenLogin_thenFarmerOnlyTokenAndOneFingerprintRow` and
  `..._givenNotEligibleFarmers_whenLogin_then401ExactBodyAndNoSession`) and `AuthServiceTest` prove a session exists only
  for a `SMARTPHONE` Farmer and carries only that Farmer's id; the PORTAL.2 and .10 tests below show the scope in use.
- PORTAL.2, TC-BB-PORTAL-02: `PortalReadIntegrationTest`, `SmsReceiptHistoryRepositoryIntegrationTest`,
  `FarmerPortalServiceTest`.
- PORTAL.3, TC-BB-PORTAL-03: `PortalReadIntegrationTest` (exact key set), `FarmerPortalServiceTest`.
- PORTAL.10, TC-BB-PORTAL-10 and TC-WB-PORTAL-03: `PortalReadIntegrationTest`, `PortalScopeGuardPropertyTest`,
  `PortalStructureArchTest`.

Gates: full suite 803 tests, 0 failures, 2 skipped (both skipped before this stage). The CRAP check lists no method of the
new code above 5. A scoped PIT run on `PortalScopeGuard`, `FarmerPortalService` and `SmsReceiptHistoryRepository` killed 13 of
13 mutations (MSI 100%); the repository was included only for this check, using its Testcontainers tests, although the
`mutation` profile does not target database-bound repositories (ADR-0007 L6).

New assumptions from this stage:

- `CredentialsAccessArchTest.JDBC_CLIENT_USERS` gained `SmsReceiptHistoryRepository`. That rule lists every class allowed to
  use `JdbcClient`, and the new repository genuinely is one; it touches receipt columns only.
- A repeated `farmerId` parameter counts as foreign if any value differs from the caller's own.
- A `farmerId` or `collectionCenterId` parameter with an empty value is still a named parameter, so it is rejected (empty
  `farmerId` differs from the caller's id).
- Parameter names are matched case-sensitively, as the servlet container does; a differently cased name is never read, so it
  cannot change the scope.
