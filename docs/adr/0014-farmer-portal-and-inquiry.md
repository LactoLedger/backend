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

## Stage 2: dashboard analytics (REQ-FUNC-PORTAL.4, .5; Invariant 9; REQ-FUNC-PDPA.10; TBD-35)

Every decision below is an ASSUMPTION unless it quotes the SRS. TBD-35 in SRS Appendix G records them and stays open.

**D6. Route and window (ASSUMPTION).** `GET /api/v1/portal/dashboard?months=6`, Farmer only, `PortalScopeGuard` first. `months`
is 1 to 24, default 6; anything else is `InvalidRequestException` (400). The list is bounded, so there is no pagination `meta`.
The window is `months` calendar months ending with the current month, in UTC, from the injected `Clock`:
`[first day of the oldest month 00:00, first day of next month 00:00)`. Every month in the window gets a point (gap-filled):
zeros for totals, `null` for averages when the month has no Intake.

**D7. UTC month buckets (ASSUMPTION).** Intake timestamps are stored in UTC (`IntakeRepository` converts to UTC), so months are
UTC months. A delivery between 00:00 and 05:30 Sri Lanka time falls on the previous UTC day, so near a month boundary it is
counted in the previous month. Disbursement dates are plain dates and are bucketed as stored.

**D8. Quality trend (ASSUMPTION).** The simple average per Intake, not volume-weighted. SQL returns `SUM(fat_percent)`,
`SUM(snf_percent)` and `COUNT(*)`; Java divides with scale 2 and `RoundingMode.HALF_UP`. No SQL `AVG`, no `float` or `double`.

**D9. Earnings trend (ASSUMPTION; checked against ADR-0008, ADR-0011 and `DisbursementService`).**
- `earnedAmount`: sum of the stored `payout_amount` by `intake_timestamp` month. Pricing stays in `PricingEngine`; nothing is
  recomputed.
- `paidAmount`: sum of `disbursement.amount` for originals (`reversal_of_disbursement_id IS NULL`) in `CONFIRMED`, `DISPUTED`
  or `FLAGGED`, by `disbursement_date` month. The Ledger decrease is applied at the CONFIRMED transition and a flag does not undo
  it (the Ledger is touched only by the Reversal), so all three statuses are money that has moved.
- `reversedAmount`: sum of `amount` for Reversal Disbursements (`reversal_of_disbursement_id IS NOT NULL`, `CONFIRMED`), by
  `disbursement_date` month. A Reversal row is inserted as `CONFIRMED` with its `REVERSAL_INCREASE`.
- `INITIATED` and `PROOF_UPLOADED` rows count nowhere. The Ledger balance is never read or shown.

**D10. Module placement (ASSUMPTION; same pattern as D3).** `lk.lactoledger.intake.FarmerIntakeTrendRepository` and
`lk.lactoledger.disbursement.FarmerDisbursementTrendRepository` are public, scope-taking read repositories, one method each.
`IntakeRepository` and `DisbursementRepository` stay as they are (their package rules say only their service uses them), and
neither `ledger_entry` nor `ledger_balance` is read. Both take `FarmerScope` only (`CenterScope` and `AggregateScope` throw
`AccessDeniedException`); the WHERE clause is `farmer_id = :scopeId` plus the date range; `GROUP BY` the month expression only;
no JOIN and no second table. `DashboardAssembler` in `portal` is pure (no I/O) and builds `DashboardView`. These are the
structural guarantees for Invariant 9: a static test reads the SQL constants and fails on any JOIN, second table or missing
`farmer_id = :scopeId`; an architecture test limits what `FarmerPortalService` and the portal package may depend on.

**D11. No new index (ASSUMPTION).** `idx_intake_farmer` and `idx_disbursement_farmer` are enough for one Farmer's rows. A
composite `(farmer_id, intake_timestamp)` index is a possible later improvement; it is not built and there is no migration.

**D12. Window and cap (ASSUMPTION).** Default 6 months, cap 24.

## Stage 2 outcome

Built: `GET /api/v1/portal/dashboard?months=6` (REQ-FUNC-PORTAL.4, .5) with `FarmerIntakeTrendRepository`,
`FarmerDisbursementTrendRepository`, `DashboardAssembler`, `DashboardWindow`, the view records, `FarmerPortalService.dashboard` and
one controller method. No migration. SRS Appendix F rows PORTAL.4 and .5 are `Done`; .6 to .9 are unchanged.

Test mapping: PORTAL.4, TC-BB-PORTAL-04: `PortalDashboardIntegrationTest`, `DashboardAssemblerTest`, `FarmerPortalServiceTest`,
`FarmerTrendRepositoriesIntegrationTest`. PORTAL.5, TC-BB-PORTAL-05 and TC-WB-PORTAL-01: `PortalDashboardIntegrationTest`
(isolation, key set), `PortalDashboardIsolationPropertyIntegrationTest`, `TrendQueryRulesTest` (SQL rules, shown to fail on
fixtures), `PortalStructureArchTest`.

Gates: full suite 840 tests, 0 failures, 2 skipped (the same two as before). CRAP: no method of the new code above 5; ten
existing methods elsewhere are above 5 (unchanged). Scoped PIT on `DashboardAssembler`, `DashboardWindow`, `FarmerPortalService`
and the two trend repositories killed 37 of 37 (MSI 100%).

Notes:
- `CredentialsAccessArchTest.JDBC_CLIENT_USERS` gained both trend repositories.
- `FarmerPortalService`'s constructor gained five parameters; `FarmerPortalServiceTest` was updated.
- An empty `months=` is treated by Spring as absent, so the default of 6 applies (not a 400).
- The DB-backed property test follows the existing pattern (seeded `java.util.Random`, 6 tries) because jqwik cannot take the Spring context.
