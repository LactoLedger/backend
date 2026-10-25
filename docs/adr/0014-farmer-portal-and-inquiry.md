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

## Stage 3: Inquiry submission, inbox and reply (REQ-FUNC-PORTAL.6 to .9; REQ-FUNC-SMS.4 to .6; Rule 6; Invariant 6; TBD-36)

Every decision below is an ASSUMPTION unless it quotes the SRS. TBD-36 in SRS Appendix G records them; TBD-07, TBD-17 and TBD-26 stay open.

**D13. Routes (ASSUMPTION).** `POST /api/v1/inquiries` (Farmer, 201); `GET /api/v1/portal/inquiries` (Farmer, own Inquiries with
reply, through `PortalController` and `PortalScopeGuard`, so a foreign `farmerId` or any `collectionCenterId` is the PORTAL.10 403);
`GET /api/v1/inquiries` and `GET /api/v1/inquiries/{id}` (Staff and Admin, own Collection Center); `PUT /api/v1/inquiries/{id}/reply`
(Admin). A `collectionCenterId`, `farmerId` or `status` query parameter on the inbox is never read. Closing, editing a reply,
deleting and filtering by status are out of scope.

**D14. Roles (ASSUMPTION; TBD-07).** Reply is Admin-only, as BR-06 and REQ-FUNC-PORTAL.8 say literally: `REPLY_TO_INQUIRY` is added to
`AdminOnlyActions` and enforced through `@RequiresCollectionCenterAdmin`. Staff may read the inbox (the SRS view table says
Staff/Admin; `InquiryQueryService` already allows both). A Staff token on the reply route is 403 `Insufficient privileges for this
action`.

**D15. Status (ASSUMPTION; TBD-17).** `InquiryStatus { OPEN, REPLIED }` in the inquiry package is the only place the strings exist.
`OPEN` on submit, `REPLIED` on reply. The column stays `VARCHAR(50)`; no database `ENUM`, no migration.

**D16. One reply per Inquiry (ASSUMPTION).** `InquiryWriteRepository.recordReply` is one compare-and-set:
`UPDATE inquiry SET ... WHERE inquiry_id = :id AND collection_center_id = :scopeId AND status = 'OPEN'`. One changed row means this
caller replied; zero means the Inquiry is missing, in another center (both 404), or already replied (409 `Inquiry already
replied`). Two Admins racing for the same Inquiry: exactly one wins, the other gets 409. No event is published for 404 or 409.

**D17. Validation (ASSUMPTION).** `inquiryText` and `replyText`: required, not blank after trimming, 1 to 1000 characters after
trimming, stored trimmed; the stored reply is never truncated (the SMS cut stays as ADR-0009 A1 and TBD-26). Blank: fixed
`Inquiry text is required` (SRS text) and `Reply text is required` (ASSUMPTION; the SRS gives only the first). Too long: generic
`Invalid request`.

**D18. Strict submit body (ASSUMPTION).** The body accepts only `inquiryText`. Any other property is 400 `Invalid request` and
nothing is stored (Spring Boot ignores unknown JSON properties by default, so `SubmitInquiryRequest` collects them with `@JsonAnySetter` and the controller refuses the request). No code path reads a Collection
Center id from the request.

**D19. Center inheritance in SQL (ASSUMPTION).** `InquiryWriteRepository.insertForFarmer` is one `INSERT ... SELECT` from the
Farmer's own `farmer` row, so the Inquiry's Collection Center is whatever that row says; the caller supplies no center. Zero rows
inserted (Farmer missing) is 404. `FarmerScope` only for submit, `CenterScope` only for reply; other scopes throw
`AccessDeniedException`. `InquiryRepository` stays read-only.

**D20. 404 for another center (ASSUMPTION).** An Inquiry of another Collection Center is the same 404 as a missing one
(ADR-0005 G5). The old SRS error row (403 for a non-affiliated Admin) is replaced.

**D21. Reply and SMS (REQ-FUNC-SMS.4 to .7).** In one transaction: compare-and-set, read the row back with the same scope, read the
Farmer's mobile number through the existing center-scoped `FarmerCCService.getFarmer` (no new Farmer query), publish
`InquiryReplySubmittedEvent` through `ApplicationEventPublisher`. The existing AFTER_COMMIT async listener sends the SMS, so the
response never waits for the gateway and a gateway failure never rolls the reply back. The mobile number goes to the event only,
never to a log, response or `toString()`.

**D22. No package cycle (ASSUMPTION).** `portal` depends on `inquiry`; `inquiry` depends on neither `portal` nor `notification`.
The inquiry controller depends on `CurrentCaller` and services only. The Farmer's `FarmerCCService` is reached from `inquiry`
for the mobile number (the `farmer` package does not depend on `inquiry`).

## Stage 3 outcome

Built: `POST /api/v1/inquiries`, `GET /api/v1/inquiries`, `GET /api/v1/inquiries/{id}`, `PUT /api/v1/inquiries/{id}/reply` and
`GET /api/v1/portal/inquiries` (REQ-FUNC-PORTAL.6 to .9) with `InquiryWriteRepository`, `InquiryService`, `InquiryController`,
`InquiryStatus`, `InquiryTextRules`, three fixed-message exceptions, three handler mappings, the `REPLY_TO_INQUIRY` Admin-only
action and `FarmerPortalService.inquiries`. No migration. SRS Appendix F rows PORTAL.6 to .9 are `Done`; PORTAL.10 and the SMS rows
are unchanged.

Test mapping: PORTAL.6, TC-BB-PORTAL-06: `InquiryApiIntegrationTest`, `InquiryTextRulesTest`, `InquiryWriteRepositoryIntegrationTest`
(non-SMARTPHONE token: `LoginEndpointsIntegrationTest`). PORTAL.7, TC-BB-PORTAL-07 and TC-WB-PORTAL-02: `InquiryApiIntegrationTest`
(isolation matrix), `InquiryStructureArchTest`. PORTAL.8, TC-BB-PORTAL-08: `InquiryApiIntegrationTest`, `InquiryReplySmsIntegrationTest`
(including the two-Admin race), `InquiryServiceTest`, `InquiryWriteRepositoryIntegrationTest`. PORTAL.9, TC-BB-PORTAL-09:
`InquiryApiIntegrationTest`, `FarmerPortalServiceTest`. SMS wiring (SMS.4 to .7): `InquiryReplySmsIntegrationTest`.

Gates: full suite 896 tests, 0 failures, 2 skipped (the same two). CRAP: no method of the new or changed inquiry and portal code
above 5; the ten existing methods above 5 elsewhere are unchanged. Scoped PIT on `InquiryService`, `InquiryTextRules`,
`InquiryStatus`, `InquiryWriteRepository` and `SubmitInquiryRequest` killed 25 of 25 (MSI 100%).

Notes:
- `CredentialsAccessArchTest.JDBC_CLIENT_USERS` gained `InquiryWriteRepository`.
- Status strings are bound as parameters from `InquiryStatus`, not written as SQL literals.
- The strict submit body uses `@JsonAnySetter` (Spring Boot ignores unknown properties by default).
- SMS.4 to .6 are proven end to end by `InquiryReplySmsIntegrationTest`; stage 4 should decide whether to mark them Done.

## Component 7 closing summary (stage 4)

No feature was added in this stage. It adds `Component7EndToEndTest` (HTTP, real login flow, real MySQL, fake SMS gateway only; the
Collection Centers, Staff, Aggregator, Farmer Portal credentials (TBD-20) and one FEATURE_PHONE Farmer's Inquiry are seeded; the Clock is
settable and every phase logs in again), the gates below, a review, and documentation. D18 above was corrected to say `@JsonAnySetter`.

### Requirement to proof

| Requirement | Tests that prove it (class names) |
| ----------- | --------------------------------- |
| PORTAL.1 (smartphone-only, own scope) | `LoginEndpointsIntegrationTest`, `AuthServiceTest`, `Component7EndToEndTest` |
| PORTAL.2 (receipt history) | `PortalReadIntegrationTest`, `SmsReceiptHistoryRepositoryIntegrationTest`, `FarmerPortalServiceTest`, `Component7EndToEndTest` |
| PORTAL.3 (profile) | `PortalReadIntegrationTest`, `FarmerPortalServiceTest`, `Component7EndToEndTest` |
| PORTAL.4 (dashboard) | `PortalDashboardIntegrationTest`, `DashboardAssemblerTest`, `FarmerTrendRepositoriesIntegrationTest`, `FarmerPortalServiceTest`, `Component7EndToEndTest` |
| PORTAL.5 (own data only, Invariant 9) | `TrendQueryRulesTest`, `PortalStructureArchTest`, `PortalDashboardIsolationPropertyIntegrationTest`, `PortalDashboardIntegrationTest`, `Component7EndToEndTest` |
| PORTAL.6 (submit, center inherited) | `InquiryApiIntegrationTest`, `InquiryWriteRepositoryIntegrationTest`, `InquiryTextRulesTest`, `InquiryServiceTest`, `Component7EndToEndTest` |
| PORTAL.7 (center isolation, Invariant 6) | `InquiryApiIntegrationTest`, `InquiryStructureArchTest`, `DataLayerRbacIntegrationTest`, `Component7EndToEndTest` |
| PORTAL.8 (reply persisted) | `InquiryApiIntegrationTest`, `InquiryReplySmsIntegrationTest` (race), `InquiryServiceTest`, `InquiryWriteRepositoryIntegrationTest`, `Component7EndToEndTest` |
| PORTAL.9 (reply visible in the portal) | `InquiryApiIntegrationTest`, `FarmerPortalServiceTest`, `Component7EndToEndTest` |
| PORTAL.10 (cross-Farmer rejection) | `PortalReadIntegrationTest`, `PortalScopeGuardPropertyTest`, `PortalDashboardIntegrationTest`, `InquiryApiIntegrationTest`, `Component7EndToEndTest` |
| SMS.4, SMS.6 (reply SMS, non-blocking) | `InquiryReplySmsIntegrationTest`, `InquiryReplyDispatchIntegrationTest`, `Component7EndToEndTest` |
| SMS.5 (portal visibility, additive) | `InquiryApiIntegrationTest`, `Component7EndToEndTest` |
| SMS.7 (gateway failure keeps the Intake and the reply) | `SmsReceiptDispatchIntegrationTest` (Intake), `InquiryReplySmsIntegrationTest`, `Component7EndToEndTest` (reply) |

Architecture tests green in the full run: `PortalStructureArchTest`, `InquiryStructureArchTest`, `NotificationPackageRulesTest`,
`DataLayerAuthorizationArchTest`, `EndpointAuthorizationArchTest`, `AdminOnlyActionsArchTest`, `CredentialsAccessArchTest`,
`ForbiddenNamesArchTest`, `IntakePackageRulesTest`, `DisbursementPackageRulesTest`, `LedgerPackageRulesTest`, `PricingPackageRulesTest`,
`TrendQueryRulesTest` (SQL rules).

### Gate results (this stage)

- Full suite, `FNM_AUTORUN_GUARD=1 ./mvnw -o test`: 897 tests, 0 failures, 2 skipped (the same two as before).
- CRAP over the whole project: ten existing methods above 5 (`BootstrapProperties`, `NotifyProperties` twice, `CollectionCenterService.createStaffAccount`,
  `FarmerCCService.registerFarmer`, `AuthenticatedPrincipal.requireClaim`, `NotifyLkMobileNumbers.normalize`, `NotifyLkSmsGatewayClient` twice, `ErrorLogging.copy`); none from Component 7.
- Scoped PIT over all Component 7 classes (`DashboardAssembler`, `DashboardWindow`, `FarmerPortalService`, `PortalScopeGuard`,
  `NotAuthorizedResourceException`, `InquiryService`, `InquiryQueryService`, `InquiryTextRules`, `InquiryStatus`, `InquiryWriteRepository`,
  `SubmitInquiryRequest`, both trend repositories, `SmsReceiptHistoryRepository`): 77 of 77 killed, MSI 100%, no survivors. `FarmerRepository.findProfile`
  was not targeted: the class is large and mostly belongs to Component 2; the profile path is covered by `PortalReadIntegrationTest`.
- Standard mutation profile (`./mvnw -Pmutation test-compile org.pitest:pitest-maven:mutationCoverage`): 284 of 291 killed (98%), one mutant with no coverage.
  The seven survivors are exactly those ADR-0012 D5 already accepts (four in Disbursement, three `requireSupported` calls in `LedgerService`); no regression.

### Open TBDs that touch the component

- TBD-07: roles beyond the two decided actions; reply is Admin-only by assumption (`REPLY_TO_INQUIRY`).
- TBD-17: Inquiry status values; `OPEN` and `REPLIED` are implemented as assumed.
- TBD-19: no lockout or rate limit on login (and none on Inquiry submission).
- TBD-20: nobody can obtain Farmer Portal credentials yet, so the portal cannot be used in the pilot until this is decided.
- TBD-22: error texts differ from the §4.3.3 tables; the PORTAL.10 text is used for foreign-scope parameters.
- TBD-26: Inquiry-reply SMS length and cut (ADR-0009 A1).
- TBD-33: erasure versus permanent retention; no erasure path exists for Inquiry rows or replies.
- TBD-35: dashboard assumptions (UTC month buckets, simple average, paid/reversed, 6 and 24 months).
- TBD-36: Inquiry assumptions (1000 characters, one reply, Admin-only reply, 404 across centers, no duplicate protection).

### Review findings (security and PDPA lens)

- Scope and IDOR: no finding. Every Component 7 SQL carries `farmer_id = :scopeId` or `collection_center_id = :scopeId` (`TrendQueryRulesTest`,
  `InquiryStructureArchTest`); no parameter, header or body field feeds the scope (`InquiryApiIntegrationTest`, `Component7EndToEndTest`). `InquiryRepository.countByCollectionCenter`
  is aggregate-only by design. Info.
- Error bodies and logs: no leak found; the end-to-end test and two integration tests check logs for texts, numbers and tokens. Info.
- Request size: the submit and reply bodies are validated to 1000 characters only after Jackson has read the whole body; no explicit body-size limit is set, so an
  authenticated caller could send a very large text. Medium. **Fixed after closing: see "Post-closing hardening" (D23).**
- Abuse: no limit on Inquiry submissions per Farmer, and each reply costs one SMS (about LKR 0.90, REQ-FUNC-PDPA.7). Medium; relates to TBD-19 and TBD-36.
- Reply body ignores unknown properties; it carries no scope input, so this is acceptable. Low.
- PDPA: Inquiry text and replies are personal data and no erasure or retention path exists (TBD-33, REQ-FUNC-PDPA.3). High as a compliance gap, open.
- Data minimisation: Inquiry rows returned to a Farmer include `farmerId` and `collectionCenterId`, while the profile (D4) leaves ids out. Low; the Farmer's own ids, and the SRS says the record is returned as is.
- TBD-20: Info/blocker for the pilot, see above.
- Other: the dashboard buckets by UTC, so a late-night delivery near a month boundary can land in the previous month (TBD-35). Low.

## Post-closing hardening

**D23. Body-size cap on the Inquiry write routes (ASSUMPTION).** The JSON body of `POST /api/v1/inquiries` and
`PUT /api/v1/inquiries/{id}/reply` is limited to **8192 bytes** (1000 characters are at most 4000 bytes in UTF-8, plus JSON
overhead). The value is `InquiryBodyLimitFilter.DEFAULT_MAX_BYTES`, overridable with `INQUIRY_MAX_BODY_BYTES`
(`lactoledger.inquiry.max-body-bytes`). Nothing else is limited: Intake, Disbursement and the 10 MB proof upload are untouched.
- *Answer:* a body over the limit is `400 Invalid request`, the same answer as an over-long text (no new message, no 413). Nothing is
  stored, no event is published and no SMS is sent, because the controller method never runs.
- *Why a filter:* Spring binds `@RequestBody` before the method-level role check runs, so without a filter an authenticated Staff or
  Farmer could make the server read a huge body on a route they cannot use. Validation of the text also only runs after the whole
  body was read.
- *Mechanism:* `InquiryBodyLimitFilter` (package `common.security`, built inside `SecurityConfig` and not a bean, like
  `JwtAuthenticationFilter`) is added right after `JwtAuthenticationFilter`, so it runs after authentication. An unauthenticated caller
  is passed on untouched and gets the normal 401 (no `Authentication` in the context). For the two routes it wraps the request so that
  the input stream fails with `BodyTooLargeException` (an `IOException`) on the first read when the declared `Content-Length` is over
  the limit, and otherwise as soon as more than the limit has been read. That covers a missing (chunked) and an understated
  `Content-Length`. The failure reaches the existing `HttpMessageNotReadableException` mapping, which answers `400 Invalid request`; no
  new handler was needed (verified by `InquiryApiIntegrationTest`). The size decision is `BodySizeLimit.accepts(length)`.
- *Hygiene:* the filter never reads, logs or keeps the body; the exception message is fixed text.
- *Not decided here:* a per-Farmer submission limit stays an owner decision (TBD-19, TBD-36); the Medium "abuse" finding above stays open.
- *Tests:* `InquiryBodyLimitFilterTest`, `BodySizeLimitPropertyTest`, and the `findingBodySize_*` tests in `InquiryApiIntegrationTest`.
