# LactoLedger UAT script

**Purpose.** Walk each SRS functional requirement (REQ-FUNC-*) through its Gherkin scenario with a real tester, the real backend and the PWA. Nothing here is pre-marked as passed: the Pass/Fail column is filled in by the tester.

| Field | Value |
|---|---|
| Build / commit (backend) | |
| Build / commit (frontend) | |
| Tester | |
| Date | |
| Data | Fake data only. Never use a real Farmer, real phone number or real bank account. |

## Environment setup

1. MySQL and backend: backend [README](../README.md) ("Run locally", "Local MySQL with Docker").
2. First Admin: set the four `BOOTSTRAP_*` variables (backend README, "First Collection Center and Admin").
3. Frontend: `npm run dev` in `lactoledger-frontend` with `VITE_USE_MOCKS` not `true` and `VITE_API_BASE_URL=` empty (frontend README, real-backend setup).
4. Staff account: sign in as the bootstrap Admin, open `/collection-centers`, use Create Staff/Admin account with role Staff.
5. Second Collection Center and its Admin (needed for isolation cases): Register a Collection Center, then create its Admin (verify how the new center's first Admin is provisioned, TBD-18).
6. **SMS (textit.biz).** A real `TEXTIT_API_KEY` sends paid messages: use only team-owned phones. With a dummy key an `sms_receipt` row still exists, so **a row does NOT prove delivery**; confirm delivery on the phone or in the textit.biz account.

Screens used: `/login`, `/intake/new`, `/farmers` (`?farmer=<id>`), `/collection-centers`, `/disbursements`, `/inquiries`, `/portal/login`, `/portal/dashboard`, `/portal/receipts`, `/portal/inquiries`, `/aggregator/login`, `/aggregator/dashboard`, `/403`, `/404`.

## Known blockers

| ID | Limit | Effect on this script |
|---|---|---|
| B1 | Backend has no `GET /api/v1/disbursements` or `/{id}`; the PWA list and detail cannot work against it | Disbursement cases are Manual API: `POST` create, `PUT /{id}/proof-of-payment`, `POST /{id}/flag`, `POST /{id}/reversal`, `GET /{id}/history` |
| B2 | No screen or API sets a Farmer portal password (TBD-20) | Manual SQL workaround, frontend README "Testing the Farmer Portal against the real backend" |
| B3 | No Aggregator provisioning (TBD-18) | Manual SQL insert into `aggregator_management_official` (`official_id`, `username`, `credentials_hash` = BCrypt hash; hash helper in the same README) |
| B4 | `X-Recorded-At` is ignored (TBD-25) | A queued Intake shows the sync time, not the entry time |
| B5 | No PWA screen for PDPA data subject requests or the ledger audit | Manual API |
| B6 | Real backend Farmer search needs the exact full mobile number (server ignores spaces, hyphens, leading `+`) | Find Farmers with the full number. How the Intake Farmer picker behaves with a full number: verify and record here: ____ |

## 1. Collection Center Staff

Sign in at `/login` as the Staff account unless stated.

| UAT ID | REQ ID | Type | Preconditions | Steps | Expected | Pass/Fail | Notes |
|---|---|---|---|---|---|---|---|
| UAT-STF-01 | REQ-FUNC-AUTH.1 | Manual UI | Staff account exists | Sign in at `/login` | Lands on `/intake/new`; own center shown; no center selector; only own center's data | | Wrong password: "Sign-in failed. Check your username and password." |
| UAT-STF-02 | REQ-FUNC-FARMCC.1 | Manual UI | Signed in | `/farmers` > Register New Farmer: mobile number, phone type | Farmer created with an ID; "Registration complete" only after consent; balance zero | | Balance not shown on this screen (verify) |
| UAT-STF-03 | REQ-FUNC-FARMCC.2 | Manual UI | Farmer registered, no consent | Open Intake and look for the Farmer; then tick consent in the register flow; try again | Before consent: "Consent not recorded", cannot be picked. After: can record an Intake | | Server logs the consent time |
| UAT-STF-04 | REQ-FUNC-FARMCC.7 | Manual UI | Signed in | Register Farmer with the mobile number empty | Rejected; message that the mobile number is required | | Exact text: verify |
| UAT-STF-05 | REQ-FUNC-PRICE.1 | Manual UI | Consented Farmer | `/intake/new`: LR 30, Fat 4.0, volume 10; Record intake | Server NF shown = 9.10 | | Needs the real formula, not a mock |
| UAT-STF-06 | REQ-FUNC-PRICE.2 | Manual UI | As above | Same Intake; read SNF | SNF = (CLR / 4) + (0.22 x Fat) + 0.72 | | TBD-01: CLR vs LR open; record what the system logged |
| UAT-STF-07 | REQ-FUNC-PRICE.3 | Manual UI | As above | Same Intake; read Payout | Payout = volume x base rate x fat multiplier x SNF multiplier | | Placeholder rates (TBD-04); compare with configured tiers |
| UAT-STF-08 | REQ-FUNC-PRICE.5 | Manual UI | Tiers known (default Fat 3.0/3.5/4.0) | Record Intakes with Fat exactly 3.5 and just below | 3.5 gets the Tier 2 multiplier, below gets Tier 1 | | Compare payouts |
| UAT-STF-09 | REQ-FUNC-PRICE.7 | Manual UI | Consented Farmer | Try Fat negative, LR empty, volume non-numeric | Inline errors, no request saved, no SMS, balance unchanged | | |
| UAT-STF-10 | REQ-FUNC-PRICE.8 | Manual UI | Consented Farmer, team phone | Record one valid Intake | One Intake saved; Farmer balance rises by the payout; exactly one SMS Receipt | | Check the phone, not only the DB (see SMS note). Balance check by API: verify |
| UAT-STF-11 | REQ-FUNC-SMS.1 | Manual UI | Team phone registered | Record an Intake | Exactly one SMS with Volume, LR, Fat%, SNF, balance, time | | Delivery proof is the phone |
| UAT-STF-12 | REQ-FUNC-SMS.2 | Manual UI | One FEATURE_PHONE Farmer | Record an Intake for them | SMS dispatched to the registered number | | Same as above |
| UAT-STF-13 | REQ-FUNC-SMS.3 | Manual UI | Signed in | Record an Intake; note the time to the success message | Response returns without waiting for the gateway | | Compare with a slow or dummy key |
| UAT-STF-14 | REQ-FUNC-AUTH.6 | Manual UI | Staff signed in | Open `/collection-centers` and `/inquiries` | Admin-only controls are absent and a notice is shown | | TBD-07 open: Staff/Admin split is an assumption. Backend 403 on a direct call: see UAT-SYS-02 area, verify |

## 2. Collection Center Admin

Sign in as the Admin. "Admin Y" is the Admin of a second Collection Center.

| UAT ID | REQ ID | Type | Preconditions | Steps | Expected | Pass/Fail | Notes |
|---|---|---|---|---|---|---|---|
| UAT-ADM-01 | REQ-FUNC-AUTH.3 | Manual UI | Farmer at center Y has sent an Inquiry; Admin X signed in | Open `/inquiries` as Admin X | Y's Inquiry is not listed | | Direct fetch by id should be not found or not authorized (verify path) |
| UAT-ADM-02 | REQ-FUNC-FARMCC.3 | Manual UI | Farmer with no bank details | Farmer panel: add bank name, number, holder | Farmer eligible for Bank; without details "Cash only" | | Account number must not appear in the page |
| UAT-ADM-03 | REQ-FUNC-FARMCC.4 | Manual UI | FEATURE_PHONE Farmer | Farmer panel: change phone type to Smartphone | Portal eligibility text follows; SMS eligibility unchanged | | |
| UAT-ADM-04 | REQ-FUNC-FARMCC.5 | Manual UI | Admin signed in | `/collection-centers` > Register a Collection Center: name, region | Center created | | Not visible to the creator (TBD-18) |
| UAT-ADM-05 | REQ-FUNC-FARMCC.6 | Manual UI | Admin X | Create Staff/Admin account | Account belongs to center X only; appears in X's list | | |
| UAT-ADM-06 | REQ-FUNC-DISB.11 | Manual API | Two centers | `PUT /api/v1/collection-centers/{id}/disbursement-frequency` body `{"frequency":"WEEKLY"}` for one center | Each center keeps its own cadence | | Body field name: verify against the README. Admin only |
| UAT-ADM-07 | REQ-FUNC-DISB.1 | Manual API | Farmer with balance | `POST /api/v1/disbursements` (body per README/SRS 4.3.4: farmerId, method, amount, date, frequency; header `Idempotency-Key`) | Status INITIATED; balance unchanged | | B1: no list/detail to check; use `GET /{id}/history` |
| UAT-ADM-08 | REQ-FUNC-DISB.2 | Manual API | Farmer with no bank details | Create with method BANK | Rejected; CASH still works | | |
| UAT-ADM-09 | REQ-FUNC-DISB.3 | Manual API | INITIATED Disbursement | `PUT /{id}/proof-of-payment` with no file part | Rejected; status and balance unchanged | | Test for BANK and CASH |
| UAT-ADM-10 | REQ-FUNC-DISB.4 | Manual API | INITIATED | `PUT /{id}/proof-of-payment` with a small PDF | Ends CONFIRMED (via PROOF_UPLOADED) | | Check `GET /{id}/history` |
| UAT-ADM-11 | REQ-FUNC-DISB.5 | Manual API | Known balance | Create (balance same), then upload proof | Balance drops by the amount only at CONFIRMED | | Read balance by API: verify route |
| UAT-ADM-12 | REQ-FUNC-DISB.6 | Manual API | CONFIRMED | `POST /{id}/flag` body with a reason | Core fields unchanged; record kept | | Body field name: verify |
| UAT-ADM-13 | REQ-FUNC-DISB.7 | Manual API | Flagged amount X | `POST /{id}/reversal` with justification file | Balance rises by exactly X | | |
| UAT-ADM-14 | REQ-FUNC-DISB.8 | Manual API | Same Admin flagged | Flag and reverse as the same Admin | Reversal takes effect with no second approver | | Adopted behaviour pending TBD-03, not a settled design |
| UAT-ADM-15 | REQ-FUNC-DISB.9 | Manual API | Reversed Disbursement | Create a new Disbursement for the corrected amount | New id, new INITIATED lifecycle; original not reopened | | |
| UAT-ADM-16 | REQ-FUNC-DISB.10 | Manual API | Flagged and reversed | `GET /{id}/history` | Original, dispute reason, Reversal, correction all visible and linked | | |
| UAT-ADM-17 | REQ-FUNC-PORTAL.7 | Manual UI | Inquiry from center Y Farmer | Admin X opens `/inquiries` | Not listed | | Same data as UAT-ADM-01; use a different Inquiry |
| UAT-ADM-18 | REQ-FUNC-PORTAL.8 | Manual UI | Open Inquiry at own center | `/inquiries`: write reply, two-step Send | Reply and time shown on the Inquiry | | |
| UAT-ADM-19 | REQ-FUNC-SMS.4 | Manual UI | Inquiry from a team-phone Farmer | Send a reply | Reply persisted; SMS reaches the phone | | Delivery proof is the phone |
| UAT-ADM-20 | REQ-FUNC-SMS.6 | Manual UI | As above | Send a reply; time the response | Response returns without waiting for the gateway | | |
| UAT-ADM-21 | REQ-FUNC-PDPA.2 | Manual UI | New Farmer | Register Farmer, then record the signed consent | Consent logged with a server time; registration complete only after | | Paper signature is outside the system |
| UAT-ADM-22 | REQ-FUNC-PDPA.3 | Manual API | Farmer exists | `POST /api/v1/pdpa/requests` (body: verify against SRS 4.3.4 / ADR-0015) | Request logged with `due_at` = `received_at` + 21 days | | B5: no screen. Staff or Admin logs it, Admin fulfils |
| UAT-ADM-23 | REQ-FUNC-PDPA.9 | Manual UI | Admin signed in | Open the bank details form | Only bank name, account number, holder name | | |
| UAT-ADM-24 | REQ-FUNC-DISB.1 (screen) | Blocked | Admin signed in | Open `/disbursements` against the real backend | List cannot load | | B1: the PWA screen works only against mocks |

## 3. Farmer (Portal)

Preconditions for the real backend: a SMARTPHONE Farmer with a portal password set by the B2 SQL workaround, at least two Intakes, one Inquiry replied to. A Farmer with a reload is signed out (session is in memory).

| UAT ID | REQ ID | Type | Preconditions | Steps | Expected | Pass/Fail | Notes |
|---|---|---|---|---|---|---|---|
| UAT-FRM-01 | REQ-FUNC-AUTH.2 (smartphone) | Manual UI | B2 done | `/portal/login` with the mobile number and password | Lands on `/portal/dashboard`; shell "Farmer Portal" | | |
| UAT-FRM-02 | REQ-FUNC-AUTH.2 (feature phone) | Manual UI | FEATURE_PHONE Farmer | Try to sign in at `/portal/login` | Rejected, same message as a wrong password, URL stays `/portal/login` | | |
| UAT-FRM-03 | REQ-FUNC-PORTAL.1 | Manual UI | Signed in | Browse Dashboard, Receipts, Inquiries | Only own records; reload ends the session | | |
| UAT-FRM-04 | REQ-FUNC-PORTAL.2 | Manual UI | Receipts exist | `/portal/receipts` | Only own receipts, newest first | | SMS Receipt rows may not exist with a dummy key: verify. Check time zone (open question P8) |
| UAT-FRM-05 | REQ-FUNC-PORTAL.3 | Blocked | Signed in | Look for own profile | No Profile screen in the portal nav | | Backend profile route exists per SRS: Manual API path verify |
| UAT-FRM-06 | REQ-FUNC-PORTAL.4 | Manual UI | Intakes recorded | `/portal/dashboard` | Volume, quality and earnings trends; no balance | | |
| UAT-FRM-07 | REQ-FUNC-PORTAL.5 | Automated evidence | | See `PortalDashboardIntegrationTest`, `FarmerTrendRepositoriesIntegrationTest` | Own data only | | Query inspection is not a UI step |
| UAT-FRM-08 | REQ-FUNC-PORTAL.6 | Manual UI | Signed in | `/portal/inquiries`: send "Please call me back" | Inquiry saved; no center choice offered; Admin of own center sees it | | |
| UAT-FRM-09 | REQ-FUNC-PORTAL.9 | Manual UI | Inquiry replied (UAT-ADM-18) | Sign in again, open `/portal/inquiries` | Reply and time shown beside the Inquiry | | |
| UAT-FRM-10 | REQ-FUNC-SMS.5 | Manual UI | Same | As UAT-FRM-09, and confirm SMS also arrived (UAT-ADM-19) | Portal copy is additional to SMS | | |
| UAT-FRM-11 | REQ-FUNC-PORTAL.10 | Manual API | Two portal Farmers A, B | With A's token, request B's data (route and id: verify, portal API reads own data from the token) | Rejected with "Not authorized to access this resource" | | PWA never sends a farmer id |
| UAT-FRM-12 | REQ-FUNC-PDPA.10 | Automated evidence | | See `PortalDashboardIsolationPropertyIntegrationTest` | No cross-Farmer aggregation | | |

## 4. Aggregator Management

Preconditions: B3 SQL insert done (BCrypt hash).

| UAT ID | REQ ID | Type | Preconditions | Steps | Expected | Pass/Fail | Notes |
|---|---|---|---|---|---|---|---|
| UAT-AGG-01 | REQ-FUNC-AUTH.4 | Manual UI | B3 done; data in two centers | `/aggregator/login`, then `/aggregator/dashboard` | Aggregate cross-center figures only; no forms, links or record-level data | | Paging in the real UI: verify |
| UAT-AGG-02 | REQ-FUNC-AUTH.4 (write rejected) | Manual API | Aggregator token (`POST /api/v1/auth/aggregator/login`) | `POST /api/v1/intakes` with that token | 403 "Insufficient privileges for this action" | | Also try one other center-scoped write |

## 5. System checks (evidence only)

Run `./mvnw -B -ntp test` and record the commit. Test classes found by method prefix (`grep -rl "reqFuncXxx" src/test`); the list is a sample of the first two matches, not all.

| UAT ID | REQ ID | Type | Preconditions | Steps | Expected | Pass/Fail | Notes |
|---|---|---|---|---|---|---|---|
| UAT-SYS-01 | REQ-FUNC-AUTH.5 | Automated evidence | | `JwtTokenProviderTest`, `UnhappyPathIntegrationTest`, `ApiEnvelopeContractIntegrationTest` | Expired or bad JWT gives 401 with the standard body before any write | | No Gherkin in SRS |
| UAT-SYS-02 | REQ-FUNC-AUTH.7 | Automated evidence | | `ForbiddenNamesArchTest`, `AuthenticatedPrincipalTest` | Only the three roles exist | | No Gherkin |
| UAT-SYS-03 | REQ-FUNC-FARMCC.8 | Automated evidence | | `Component2AttributesWhiteBoxTest` | No undocumented Farmer or center attribute | | No Gherkin |
| UAT-SYS-04 | REQ-FUNC-PRICE.4 | Automated evidence | | `PricingConfigTest`, `PricingEngineTest` | Rates and tiers come from configuration | | |
| UAT-SYS-05 | REQ-FUNC-PRICE.6 | Automated evidence | | `IntakeComputedColumnsGuardTest`, `IntakeControllerTest` | Only the documented Intake fields stored | | |
| UAT-SYS-06 | REQ-FUNC-LEDGER.1 | Automated evidence | | `LedgerBalanceIntegrationTest`, `LedgerArithmeticPropertyTest` | Ledger holds only documented attributes | | |
| UAT-SYS-07 | REQ-FUNC-LEDGER.2 | Automated evidence | | `IntakeIntegrationTest`, `ConstraintBehaviourTest` | Balance rises only on Intake or Reversal | | |
| UAT-SYS-08 | REQ-FUNC-LEDGER.3 | Automated evidence | | `LedgerConcurrencyIntegrationTest`, `LedgerArithmeticTest` | Balance falls only at CONFIRMED | | |
| UAT-SYS-09 | REQ-FUNC-LEDGER.4 | Automated evidence | | `UnhappyPathIntegrationTest`, `LedgerArithmeticTest` | Over-balance Disbursement refused, balance unchanged | | |
| UAT-SYS-10 | REQ-FUNC-LEDGER.5 | Automated evidence | | `LedgerIntegrationTest`, `FarmerLedgerWriteGuardTest` | One Ledger-mutation module | | |
| UAT-SYS-11 | REQ-FUNC-LEDGER.6 | Automated evidence | | `LedgerErrorBodyTest`, `LedgerServiceTest` | Unauthorized mutation rejected (403, ADR-0008) | | |
| UAT-SYS-12 | REQ-FUNC-LEDGER.7 | Automated evidence | | `LedgerAppendOnlyGuardTest`, `LedgerArithmeticTest` | Append-only, replayable history | | Ledger audit has no PWA screen (B5) |
| UAT-SYS-13 | REQ-FUNC-SMS.7 | Automated evidence | | `UnhappyPathIntegrationTest`, `TextitSmsGatewayClientTest`, `TextitSmsGatewayClientWireTest`, `TextitBaseUrlContractTest`, `SmsReceiptDispatchIntegrationTest` | Gateway failure never rolls back Intake or reply | | Retry policy still TBD |
| UAT-SYS-14 | REQ-FUNC-PDPA.1 | Automated evidence | | `FarmerDataSameProtectionAsLedgerIntegrationTest` | Same protection for PII and ledger data | | |
| UAT-SYS-15 | REQ-FUNC-PDPA.4 | Automated evidence | | `AesGcmPiiProtectorTest`, `AesGcmPiiProtectorPropertyTest` | AES-256 at rest (consent flag and time are the plaintext exception) | | |
| UAT-SYS-16 | REQ-FUNC-PDPA.5 | Automated evidence | | `CorsAndSecurityHeadersTest`, `SecurityConfigStartupTest` | Security headers and config | | TLS termination is deployment, not tested here: verify |
| UAT-SYS-17 | REQ-FUNC-PDPA.6 | Automated evidence | | `NoDpoOrSuperAdminTest` | No DPO needed at pilot scale | | Scale threshold is an open question |
| UAT-SYS-18 | REQ-FUNC-PDPA.7 | Automated evidence | | `SmsCostEstimatorTest`, `SmsCostPropertiesTest` | Cost estimate uses the configured rate (0.90 is a placeholder) | | textit.biz rate to be confirmed (ADR-0017) |
| UAT-SYS-19 | REQ-FUNC-PDPA.8 | Blocked | | No latency test found for the under-5-second target | | | Verify; measure with a real key if required (NF-PERF-1.1) |
| UAT-SYS-20 | REQ-NF-RELY-5.2 | Automated evidence | | `UnhappyPathIntegrationTest` | Same key replays, different body conflicts, nothing written on 401 | | End-to-end with the PWA queue not proved; B4 |
| UAT-SYS-21 | REQ-NF-RELY-5.3 | Automated evidence | | `ApiEnvelopeContractIntegrationTest` | Errors use the standard envelope, never a bare 500 | | |

## REQ to UAT matrix

- AUTH.1 STF-01; AUTH.2 FRM-01, FRM-02; AUTH.3 ADM-01; AUTH.4 AGG-01, AGG-02; AUTH.5 SYS-01; AUTH.6 STF-14; AUTH.7 SYS-02
- FARMCC.1 STF-02; .2 STF-03; .3 ADM-02; .4 ADM-03; .5 ADM-04; .6 ADM-05; .7 STF-04; .8 SYS-03
- PRICE.1 STF-05; .2 STF-06; .3 STF-07; .4 SYS-04; .5 STF-08; .6 SYS-05; .7 STF-09; .8 STF-10
- LEDGER.1 to .7: SYS-06 to SYS-12
- SMS.1 STF-11; .2 STF-12; .3 STF-13; .4 ADM-19; .5 FRM-10; .6 ADM-20; .7 SYS-13
- DISB.1 ADM-07, ADM-24; .2 ADM-08; .3 ADM-09; .4 ADM-10; .5 ADM-11; .6 ADM-12; .7 ADM-13; .8 ADM-14; .9 ADM-15; .10 ADM-16; .11 ADM-06
- PORTAL.1 FRM-03; .2 FRM-04; .3 FRM-05; .4 FRM-06; .5 FRM-07; .6 FRM-08; .7 ADM-17; .8 ADM-18; .9 FRM-09; .10 FRM-11
- PDPA.1 SYS-14; .2 ADM-21; .3 ADM-22; .4 SYS-15; .5 SYS-16; .6 SYS-17; .7 SYS-18; .8 SYS-19; .9 ADM-23; .10 FRM-12

## Sign-off

| Role | Name | Date | Signature | Result |
|---|---|---|---|---|
| Collection Center Staff | | | | |
| Collection Center Admin | | | | |
| Farmer | | | | |
| Aggregator Management | | | | |
| Project owner | | | | |
