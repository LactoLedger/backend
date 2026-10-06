# ADR-0006: Farmer & Collection Center Management decisions (SRS §3.2, Appendix B.1–B.3)

- **Status:** **Accepted — D1 to D8 below. TBD-21 is resolved by D1. TBD-16, TBD-18, TBD-07, TBD-08 and TBD-13 stay open in SRS Appendix G; D2, D3, D4 and D5 record the assumption made for each.**
- **Date:** 2026-10-07
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- Component 2 (REQ-FUNC-FARMCC.1 to .8) is the first component with real write endpoints behind the authorization model
  of ADR-0002 to ADR-0005. Nine tables already exist (Flyway V1 to V9); the Farmer, Collection_Center and
  Collection_Center_Staff tables need no new columns except the one decided in D1 and the width change in D3.
- ADR-0005 G3 says every repository method takes a `CallerScope` and the scope decides the SQL. For a Collection
  Center caller that means `collection_center_id = :scopeId`. The `farmer` table has no such column (TBD-21), so a
  Farmer could not be scoped, and an Admin could not register a Farmer "at" a center.
- SRS §4.3.4 has no endpoint table for Component 2. The paths in D8 are taken from the task description.
- The `intake` package is empty. The consent gate can therefore only be built as a check that Epic 5 will call, plus a
  test that proves it.

## Decisions

**D1. Farmer to Collection Center link (resolves TBD-21).** Add `farmer.collection_center_id VARCHAR(36) NOT NULL`,
`FK -> collection_center(collection_center_id)`, with `INDEX idx_farmer_collection_center (collection_center_id)`, in
migration `V10`. The value is the registering Admin's own center, taken from the token, never from the request body.
`knowledge_base.md` §2 (Farmer) gains "registered Collection Center" and SRS Appendix B.1 gains the column, so
REQ-FUNC-FARMCC.8 is respected (the attribute is added to the knowledge base first). Backfill risk: none before the
pilot (the table is empty), same reasoning as V8. A Farmer is registered to exactly one center.

**D2. First Collection Center and first Admin (TBD-18 stays open).** Assumption: no public route creates the first
Admin. An environment-driven, idempotent bootstrap runner (built in Prompt 3) creates one Collection Center and one
first Admin when its variables are set, and does nothing otherwise. `POST /api/v1/collection-centers` is limited to a
Collection Center Admin through the Admin-only seam (D5); Aggregator Management stays read-only (ADR-0005 G7); no
SuperAdmin exists (REQ-FUNC-AUTH.7). Marked as an assumption in code and in Appendix G.

**D3. Bank account number protection (TBD-16 stays open).** Assumption: application-layer AES-256-GCM behind one
interface, `BankAccountProtector`, which is the only place that encrypts or decrypts. Key from an environment variable
(`BANK_ACCOUNT_ENCRYPTION_KEY`, 32 bytes, base64), random 12-byte IV per value, stored as text with a version prefix so
the scheme can change later. The column is widened from `VARCHAR(50)` in a later migration (Prompt 2), and Appendix B.1
is updated then. The API never returns the full number (last four digits only), and it is never logged. Still open:
plaintext length and format validation, key rotation.

**D4. Data access for Component 2 (TBD-13, second half).** Spring `JdbcClient` with named, parameterized SQL, the same
pattern as `InquiryRepository`. No JPA. TBD-13 stays open for the remaining components, as in ADR-0002 D5.

**D5. Staff-account creation is Admin-only (partly decides TBD-07).** One entry is added to the `AdminOnlyActions`
seam for creating a Collection Center Staff/Admin account, and one entry for creating a Collection Center, enforced
through a new `@RequiresCollectionCenterAdmin` annotation (Prompt 3). Every other Component 2 action stays open to
Staff and Admin with identical permissions, as TBD-07 already assumes (Farmer registration, consent, bank details,
phone type). TBD-07 stays open for everything else.

**D6. Consent capture (REQ-FUNC-FARMCC.2, REQ-FUNC-PDPA.2).**
- A separate call, `POST /api/v1/farmers/{farmerId}/consent`, records consent. Registration itself creates the Farmer
  with `consent_signature_captured = false` and `consent_timestamp = NULL`.
- The timestamp comes from a server-side `Clock`, never from the client, so the log cannot be back-dated.
- First writer wins: the update is conditional on `consent_signature_captured = FALSE`. A second call changes nothing and
  returns the original timestamp. This is also safe under two concurrent calls.
- "Registration complete" means `consent_signature_captured = TRUE` and `consent_timestamp IS NOT NULL`.
- Intake gate: `FarmerCCService` exposes a check that throws a 404 with `"Farmer not found or registration incomplete"`
  (SRS §4.3.4) when the Farmer does not exist, belongs to another center, or has no consent. The three cases are
  indistinguishable. Epic 5 must call it.

**D7. Error contract.**
- Missing or blank mobile number: 400 with the exact text `Registered mobile number is required`
  (REQ-FUNC-FARMCC.7), inside the four-field envelope chosen in ADR-0002 D1 (the requirement's two-field example is
  read as shorthand). Checked in the service, not by bean validation, because bean validation maps to the generic
  "Invalid request".
- Duplicate mobile number: 409. This tells a caller that the number exists in the system, possibly at another center.
  Accepted, because the unique index is global (Appendix B.1); recorded as a known minor disclosure.
- No mobile number format rule is added: the SRS defines none (REQ-FUNC-FARMCC.8 spirit). Only "required, at most 20
  characters, unique".
- Other malformed input stays the generic 400 "Invalid request".

**D8. Endpoint paths (documented in SRS §4.3.4 in Prompt 4).**

| Method | Path | Caller | Requirement |
|---|---|---|---|
| POST | `/api/v1/farmers` | Collection Center Staff/Admin | FARMCC.1, .7 |
| POST | `/api/v1/farmers/{farmerId}/consent` | Collection Center Staff/Admin | FARMCC.2 |
| PUT | `/api/v1/farmers/{farmerId}/bank-details` | Collection Center Staff/Admin | FARMCC.3 |
| PATCH | `/api/v1/farmers/{farmerId}/phone-type` | Collection Center Staff/Admin | FARMCC.4 |
| POST | `/api/v1/collection-centers` | Collection Center Admin | FARMCC.5 |
| POST | `/api/v1/collection-centers/{id}/staff` | Collection Center Admin, own center only | FARMCC.6 |

All return the Standard Response Envelope. A caller outside the center gets the generic 404 (ADR-0005 G5).

## What stays open

- **TBD-16** plaintext length/format and key rotation; **TBD-18** how the first Admin really gets provisioned in
  production; **TBD-07** the Staff/Admin split beyond D5; **TBD-08** single affiliation is enforced as the adopted default;
  **TBD-13** data access for later components; **TBD-20** Farmer Portal credential issuance (not touched here: phone type
  only changes eligibility, REQ-FUNC-FARMCC.4).
- Mobile number format validation and normalization (not specified in the SRS).

## Consequences

- Migration `V10`, then a second one for D3. `SchemaMatchesAppendixBTest`, `DbFixtures` and every test that inserts a
  `farmer` row must be updated for the new NOT NULL column.
- Documents to update: `knowledge_base.md` §2, SRS Appendix B.1, Appendix G (TBD-21, TBD-16, TBD-18, TBD-07, TBD-13
  notes), SRS §4.3.4 (D8 table; §4.3.3 is the database interface), Appendix F traceability, OpenAPI.

## Addendum (Prompt 2): bank details and phone type

Details of D3 and D5 settled while building REQ-FUNC-FARMCC.3 and .4. TBD-16 stays open.

- **Ciphertext bound to the Farmer.** The Farmer id is the AES-GCM associated data, so a stored value copied to another
  Farmer's row fails to decrypt. Stored form: `v1:` + base64(iv || ciphertext || tag).
- **Column widened.** `farmer.bank_account_number` becomes `VARCHAR(255)` in migration `V11`.
- **Plaintext.** At most 50 characters, no format rule (TBD-16 stays open for length and format).
- **Masked output.** The API returns the last four characters only when the plaintext has at least 8 characters,
  otherwise a fully masked value. Never the full number or the ciphertext. Assumption.
- **Replace, not remove.** Bank details can be replaced (all three columns in one update) but not removed in this
  version. A Farmer with no bank details on file is eligible for Cash Disbursement only (Rule 5).
- **Not gated on consent.** Bank details can be added before consent is captured. Open question for the project owner.
- **Eligibility seam.** `FarmerCCService.isBankEligible` is true only when `bank_account_number IS NOT NULL`; the
  Disbursement module (REQ-FUNC-DISB.2, Epic 8) consumes it. `reveal` has no production caller until Epic 8.
- **Phone type.** Changing it never affects SMS Receipt eligibility and neither issues nor clears Farmer Portal
  credentials (TBD-20 stays open). An existing Portal token stays valid until it expires (TBD-06).
- **Key rotation** is out of scope; the `v1:` prefix leaves room for it.

## Addendum 2 (Prompt 3): Collection Center and Staff/Admin account creation

Settled while building REQ-FUNC-FARMCC.5 and .6. TBD-07, TBD-08 and TBD-18 stay open; TBD-23 is new.

- **(a) Own center only.** `POST /api/v1/collection-centers/{id}/staff` works only when `{id}` is the caller's own center.
  Any other id, known or unknown, gets the same generic 404 (ADR-0005 G5) before any hashing, and no row is created.
- **(b) Center from the token.** A `collectionCenterId` in a request body is ignored. The center comes only from the token.
- **(c) Password rules (assumption, TBD-23).** Required, at least 8 characters, at most 72 UTF-8 bytes (the BCrypt
  limit, `WithinBcryptLimit`). The username uses the same pattern as the login request, so every created account can
  log in.
- **(d) Role.** The request role is `STAFF` or `ADMIN`, mapped through `StaffRole`.
- **(e) Admin-only seam.** `@RequiresCollectionCenterAdmin(action = "...")` names the action. `AdminOnlyActions` holds
  `CREATE_COLLECTION_CENTER` and `CREATE_STAFF_ACCOUNT` (D5). An arch test keeps the annotation values and the set in step.
- **(f) credentials_hash rule.** The three login repositories read it. `StaffAccountRepository` may mention it only in
  an INSERT, never in a SELECT.
- **(g) Bootstrap moves to Prompt 4.** Known gap: a Collection Center created through the API has no Admin until the
  runner provisions one. Open question for the project owner.
- **(h) 150-byte cap.** The plaintext limit of Prompt 2 is a storage-size rule (the true limit is about 161 bytes for
  `VARCHAR(255)`), not a format rule.
- **(i) Duplicate names.** Collection Center names may repeat, because Appendix B.2 has no unique constraint.
- **(j) Scope.** "Collection Center CRUD" in the epic goal exceeds the listed requirements. Only creation is built.

## Addendum 3 (Prompt 4): first-Admin bootstrap runner

Settles how the first Admin exists (TBD-18 stays open: this is the adopted assumption).

- **(a) Pre-hashed password.** The runner takes `BOOTSTRAP_ADMIN_PASSWORD_HASH`, a BCrypt value, never a plaintext
  password, so no plaintext is ever stored in configuration. This changes the wording of D2.
- **(b) One center per run.** It finds or creates a Collection Center by name and region and creates that center's
  first Admin. A second center needs a second run with different variables.
- **(c) Enabled by configuration.** Disabled when all four variables are empty. Partly set or invalid values stop
  startup with a message naming the variables, never their values.
- **(d) Safe re-runs.** Two or more centers with the same name and region stop startup. An existing admin username
  changes nothing and logs a warning.
- **(e) Pre-authentication repositories.** `BootstrapCenterRepository` and `BootstrapAdminRepository` take no
  `CallerScope`: they run before any caller exists. This is a new exception to ADR-0005 G3, used only by
  `FirstAdminBootstrap` and enforced by an arch test. `BootstrapAdminRepository` is a second INSERT-only writer of
  `credentials_hash`.
- **(f) Advisory lock.** A MySQL advisory lock serializes concurrent instances.
- **(g) Known gap.** No password change or reset exists for Staff/Admin accounts (TBD-23). It must be solved before
  pilot go-live.

## Addendum 4 (Prompt 5): read side, contact-details update and consent integrity

Settled while adding the Component 2 read routes. No TBD is resolved.

- **(a) Why reads.** REQ-NF-PERF-1.4 (paginated list endpoints) and Appendix E.3 (the `/farmers` and
  `/collection-centers` views) need them, and the SRS has no read route for Component 2.
- **(b) No DELETE.** Farmer rows are referenced by Ledger, Intake and Disbursement history, which is append-only, and
  erasure belongs to the PDPA component. Updating or deleting Collection Centers and Staff accounts is not built.
- **(c) Farmer detail.** The detail view never contains the account number (masked or not), the ledger balance or any
  credential. It shows `bankName`, `accountHolderName` and `bankDisbursementEligible` only.
- **(d) Own center only.** Collection Center reads are limited to the caller's own center (REQ-FUNC-AUTH.3), so a center
  created through the API is invisible to its creator until it has an Admin. This is the TBD-18 gap, still open.
- **(e) Contact details.** `PATCH /api/v1/farmers/{farmerId}/contact-details` is an assumption drawn from the word
  "profile management" in the §3.2 description. It touches only the existing `contact_details` column.
- **(f) Roles.** Staff and Admin may both call the read routes (TBD-07).
- **(g) V12.** `chk_farmer_consent_consistency` makes `consent_signature_captured` TRUE exactly when
  `consent_timestamp` is not NULL, so a half-captured consent can no longer be stored (REQ-FUNC-FARMCC.2).
