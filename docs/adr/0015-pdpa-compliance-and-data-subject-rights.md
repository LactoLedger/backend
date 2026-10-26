# ADR-0015: PDPA Compliance and Data Subject Rights (SRS §3.8, REQ-NF-SEC-3.1 to 3.6, Appendix B.1, B.7, B.11)

- **Status:** **Accepted (D1 to D8). The owner accepted D2 and `erased_at` on 2026-10-26. Hash normalisation is accepted as part of D1. Every decision is an ASSUMPTION unless it quotes the SRS. TBD-16 and TBD-33 stay open in SRS Appendix G; the new assumptions are listed in TBD-37. Addenda D9 to D12 (Prompt 2), D13 to D18 (Prompt 3), D19 to D24 (Prompt 4) and D25 to D28 (Prompt 5) are at the end.**
- **Date:** 2026-10-26
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- Component 8 (PDPA Compliance & Data Subject Rights) has no code. `lk.lactoledger.pdpa` holds only `package-info.java`, there
  is no `data_subject_request` table (Appendix B ends at B.10), no `/api/v1/pdpa` route, and `@EnableScheduling` is not used.
  The last migration is V15.
- Already built and not redesigned here: `bank_account_number` is AES-256-GCM encrypted by `BankAccountProtector` under
  `BANK_ACCOUNT_ENCRYPTION_KEY` with a `v1:` prefix (ADR-0006 D3); Proof of Payment files are AES-256-GCM encrypted under
  `PROOF_ENCRYPTION_KEY` (ADR-0010). The data layer is Spring `JdbcClient`, no JPA, so no `AttributeConverter` exists
  (ADR-0006 D4).
- `farmer.mobile_number` is plaintext `VARCHAR(20)` with the unique index `idx_farmer_mobile_number` (V1). It is read in these
  places: `FarmerRepository` (single-row reads, the list with prefix search and `ORDER BY mobile_number`, the detail, the Portal
  profile), `PortalLoginRepository` (exact match for Farmer Portal login), and, through the Farmer record, `IntakeService`
  (SMS Receipt event), `InquiryService` (Inquiry-reply SMS) and `FarmerCCService`. It is copied into
  `sms_receipt.farmer_mobile_number` (V6).
- `consent_signature_captured` and `consent_timestamp` are tied by `chk_farmer_consent_consistency` (V12) and read by the
  consent gate in SQL.
- Constraint 3 (21-day window), Constraint 4 (AES-256 at rest, TLS in transit) and Constraint 8 (data minimization) are the
  source rules. The SRS does not define "authorized representative", a retention period, or a Farmer-facing route for a request.

## Decisions

**D1. Mobile number protection (ASSUMPTION).** `farmer.mobile_number` is stored as AES-256-GCM ciphertext with a version
prefix (`v1:` + base64, bound to the Farmer id as associated data, the same scheme as D3 of ADR-0006) and widened to
`VARCHAR(255)`. A new column `mobile_number_hash CHAR(64) NOT NULL` holds the lowercase hex HMAC-SHA256 of the normalised
number under a separate blind-index key. The unique index moves from `mobile_number` to `mobile_number_hash`. Portal login and
the duplicate check on registration use the hash. Two new environment variables: `PII_ENCRYPTION_KEY` (32 bytes, base64) and
`PII_BLIND_INDEX_KEY` (same format; length to be fixed in Prompt 2). `BANK_ACCOUNT_ENCRYPTION_KEY` is unchanged and existing
bank ciphertext is not migrated. Reasoning: the SRS requires AES-256 for the registered mobile number (REQ-FUNC-PDPA.4); a
plaintext column cannot satisfy that. Encryption with a random IV is not searchable, so login and uniqueness need a
deterministic, keyed value. A keyed HMAC (not a plain SHA-256) matters because Sri Lankan mobile numbers are a tiny space and an
unkeyed hash could be reversed by trying every number. Using two different keys means a leak of one does not open the other
function.

- *Normalisation (ASSUMPTION).* The hash input is the number in Notify.lk form (`94XXXXXXXXX`) when the existing rule A2 of
  ADR-0009 (`NotifyLkMobileNumbers`) recognises it, otherwise the trimmed input with spaces, hyphens and one leading `+`
  removed. Today `0712345678` and `+94712345678` are two different rows; after this change they are the same Farmer, so the
  duplicate check becomes stricter. This changes behaviour and is flagged in TBD-37 (TBD-27, the missing format validation,
  stays open).
- *`sms_receipt.farmer_mobile_number`.* Also stored as ciphertext (same scheme, same `PII_ENCRYPTION_KEY`), widened to
  `VARCHAR(255)`. Facts from the code: the only statement touching this column is the `INSERT` in `SmsReceiptRepository`;
  no query reads it back (`SmsReceiptHistoryRepository` does not select it, and the Portal receipt never contains the number).
  The SMS itself is addressed from `event.mobileNumber()` (`MilkIntakeRecordedEvent`, `InquiryReplySubmittedEvent`), which
  carries the plaintext number read from the Farmer row when the event is created. So the column becomes a write-only audit
  copy: it is encrypted on insert and nothing decrypts it. The plaintext number exists only in memory on the dispatch path, as
  it does today. `SmsReceiptRow` must also carry the Farmer id (needed as associated data); that is a Prompt 2 detail.
- *Consequence, stated plainly.* Prefix search and sort by mobile number cannot work on ciphertext. The Farmer list search
  becomes an exact match on the hash and the `mobileNumber` sort option is removed. Both are documented in SRS §4.3.4
  (`GET /api/v1/farmers`: the `search` row "Prefix of the mobile number" and the `sort` row "`mobileNumber` or `createdAt`");
  the exact edits are made in SRS §4.3.4 by this task. The code (`FarmerRepository.SEARCH_PREFIX`, `orderBy`,
  `FarmerSortField.MOBILE_NUMBER`) changes in Prompt 2. The `search` length limit of 20 characters stays; a `sort=mobileNumber`
  request becomes `400 Invalid request` like any unknown sort value.
- *Backfill risk.* Existing rows hold plaintext numbers, so a backfill migration (planned V16, see below) must encrypt and hash
  every row, then add the hash index, then drop the old unique index. Risks: (1) a duplicate hash after normalisation (two
  existing rows that were different strings before) makes the unique index fail, so the migration must first report such pairs;
  (2) the migration cannot be written in pure SQL because the key is held by the application, so it needs a Java-based Flyway
  migration or a one-off runner, which is new to this project (ADR-0001 uses SQL files); (3) rollback after the plaintext is
  overwritten is impossible without the keys and a backup. Rollback note: take a database backup first; keep the plaintext
  until a verification step passes; the reverse path is decrypt-and-restore with the same keys. Nothing is written now.

**D2. Consent fields stay in plaintext (ASSUMPTION; deviation from the SRS wording).** `consent_signature_captured` and
`consent_timestamp` are not encrypted. They hold no identity content beyond `farmer_id`, and `chk_farmer_consent_consistency`
(V12) and the SQL consent gate depend on comparing them in the database. REQ-FUNC-PDPA.4 and REQ-NF-SEC-3.1 list "consent
records" among the data to encrypt, so this is a deviation. It is not made silently: the owner accepted the amendment on 2026-10-26 and it is
applied to the two requirement rows (SRS §3.8 and §5.3). Wording: the registered mobile
number, bank account details and Proof of Payment files are encrypted with AES-256; the consent flag and consent timestamp
are stored in plaintext because they carry no identity content and the database enforces and queries them, and they are
protected by database access control only. The rejected alternative was encrypting only the
timestamp and keeping the flag, which would break the CHECK and the SQL gate.

**D3. Erasure versus retention, TBD-33 option (b) (ASSUMPTION; TBD-33 stays Open).** Erasure is implemented behind an
`ErasureHandler` interface (built in Prompt 3), so the policy can be swapped when the owner decides. On an `ERASURE` request
the handler pseudonymises the Farmer's personal fields, in one transaction with the request update:

- `mobile_number` and `mobile_number_hash`: replaced by a placeholder derived from the Farmer id (for example the ciphertext of
  `ERASED:<farmerId>` and the HMAC of the same text), so the unique hash index still holds and the number can never match a
  login or a new registration;
- `contact_details`, `bank_name`, `bank_account_number`, `bank_account_holder_name`: set to `NULL`;
- `portal_credentials_hash`: set to `NULL`, and the Farmer's rows in `farmer_portal_session` are deleted;
- `sms_receipt.farmer_mobile_number` of that Farmer's receipts: replaced by the same placeholder;
- a new nullable column `erased_at DATETIME` on `farmer` is set to the server UTC time.

Every `ledger_entry`, `milk_intake_record` and `disbursement` row is kept (REQ-FUNC-DISB.10, REQ-FUNC-LEDGER.7, Rule 7). Proof
of Payment files and Reversal justification files are **not touched**. That gap is **not solved**: those files may contain a
Farmer's name or bank details, there is no deletion path, and it stays listed in TBD-33. No retention period is defined. The
response to the Farmer must state that financial records are retained. This choice, the wording of the response and the legal
basis for keeping financial records must be checked with whoever advises on the PDPA before the pilot; nothing here is legal
advice. Two limits follow from the current design and are recorded rather than hidden: (1) Farmer Portal request
authentication is stateless (B.8 clarification, REQ-NF-SCAL-6.1), so deleting session rows does not invalidate a JWT that is
already issued; it stays valid until it expires (TBD-06) unless the authentication path is later made to check `erased_at`;
login itself stops working because the hash and the number are gone; (2) free text the Farmer wrote (`inquiry.inquiry_text`,
`inquiry.reply_text`) is not in the list above and is left as is; the owner must decide whether it counts as personal data to
erase. The erased Farmer's `erased_at` is the one new Farmer attribute: per REQ-FUNC-FARMCC.8 it is flagged in TBD-37 and in
knowledge_base.md §2 for the owner's confirmation.

**D4. Who logs a request (ASSUMPTION).** A Collection Center Staff or a Collection Center Admin logs a Data Subject request on
behalf of a Farmer of their own Collection Center, because many Farmers have feature phones and cannot use the Farmer Portal
(knowledge_base.md §2 says the Farmer "requests PDPA data access/erasure" but names no channel). No Farmer Portal route is
built in this task. "Authorized representative" (REQ-FUNC-PDPA.3 stimulus 3) is not defined in the SRS and is out of scope.
Listing and fulfilling are Collection Center Admin only, through two new entries in the `AdminOnlyActions` seam
(`VIEW_DATA_SUBJECT_REQUESTS`, `FULFIL_DATA_SUBJECT_REQUEST`; TBD-07 pattern). All three routes are scoped to the caller's own
Collection Center through the Farmer join (Invariant 6). A request for a Farmer of another center, or an unknown request id,
is `404 Resource not found` (ADR-0005 G5). Reasoning: fulfilling an erasure is irreversible and is the highest-risk action in
the system, so it follows the same Admin-only rule as the Reversal; logging is low-risk and Staff do the Farmer-facing work.

**D5. Data model (ASSUMPTION).** New table `data_subject_request` (SRS B.11):

| Column | Type | Notes |
| --- | --- | --- |
| `request_id` | `VARCHAR(36)` | PK |
| `farmer_id` | `VARCHAR(36)` | FK to `farmer`, NOT NULL |
| `request_type` | `ENUM('ACCESS','ERASURE')` | NOT NULL |
| `status` | `ENUM('OPEN','FULFILLED')` | NOT NULL |
| `received_at` | `DATETIME` | NOT NULL; server UTC clock, never client-supplied (REQ-NF-SEC-3.6) |
| `due_at` | `DATETIME` | NOT NULL; `received_at` plus 21 days (Constraint 3) |
| `resolved_at` | `DATETIME` | NULL until fulfilled |
| `logged_by_staff_id` | `VARCHAR(36)` | FK to `collection_center_staff`, NOT NULL |
| `resolved_by_staff_id` | `VARCHAR(36)` | FK to `collection_center_staff`, NULL until fulfilled |
| `created_at` | `DATETIME` | default current timestamp |

There is no `collection_center_id` column: scope comes from the Farmer join, as the Disbursement code does. "Overdue" is
derived (`status = OPEN` and `due_at` in the past), not a stored status, so it can never go stale. At most one `OPEN` request
per Farmer per request type; a second one is `409`. MySQL has no partial unique index, so Prompt 3 enforces this inside the
create transaction (lock the Farmer row, then check). Indexes: `(status, due_at)` for the overdue scan and the list, and
`(farmer_id)`. The export itself is never stored (data minimization, Constraint 8).

**D6. API contract (ASSUMPTION).** All under `/api/v1/pdpa/requests`, standard envelope (§4.3.2), standard 401 and 403 texts.

- `POST /api/v1/pdpa/requests` (Staff or Admin): body `farmerId`, `requestType`. `201` with the request record (`requestId`,
  `farmerId`, `requestType`, `status`, `receivedAt`, `dueAt`, `resolvedAt`). `400 Invalid request` for a missing or unknown
  field or an unknown property; `404` for a missing or other-center Farmer; `409` for a duplicate `OPEN` request of the same
  type.
- `GET /api/v1/pdpa/requests` (Admin): paginated (`page` default 1, `limit` default 20, max 100), filter `status` (default
  `OPEN`), sorted by `due_at` ascending, each item with a derived `overdue` flag. No personal data in the items except
  `farmerId`.
- `POST /api/v1/pdpa/requests/:id/fulfil` (Admin): for `ACCESS` returns the export in `data`; for `ERASURE` runs the
  `ErasureHandler` and returns a confirmation that says financial records are retained. Sets `resolved_at`,
  `resolved_by_staff_id` and `status = FULFILLED` in ONE transaction with the work, so a failure leaves the request `OPEN`.
  `404` for an unknown or other-center request. A repeat `fulfil` of a `FULFILLED` ERASURE request is `409`; a repeat on a
  `FULFILLED` ACCESS request is a read-only re-read of the export, `200`, with `resolved_at` and `resolved_by_staff_id`
  unchanged (D15, replacing "409 when already fulfilled" for ACCESS).
- *ACCESS export content.* That Farmer's own data only (Invariant 9): profile (decrypted mobile number, phone type, contact
  details, consent timestamp, bank name and account holder name, and the bank account number as its last four digits only,
  never the full number), Milk Intake (Intake history), Disbursement history, Inquiry history and Ledger entries, including
  each entry's `resulting_balance` (D13: an access response should be complete, and the Collection Center Admin who fulfils
  it can already see the Ledger). Including Ledger entries is an ASSUMPTION: the SRS names Intake, Disbursement and Inquiry
  data as the Farmer's records but does not list Ledger entries as part of an access response. Proof of Payment files are not
  part of the export (assumption; also listed under TBD-33). It is one document, not a list endpoint, so it is not paginated. The export is built by one read-only service and is
  never logged.

**D7. Daily overdue check (ASSUMPTION).** One scheduled job (`@Scheduled`, cron from `PDPA_OVERDUE_CHECK_CRON`, default
`0 0 6 * * *` in zone `Asia/Colombo`, with a new `@EnableScheduling`). It logs one `WARN` with request ids and counts only,
for `OPEN` requests that are due within `PDPA_DUE_SOON_DAYS` (default 3) or already overdue. No personal data in the logs.
There is no DPO at pilot scale (Constraint 5, TBD-10), so the solo developer acts manually on the warning; nothing is sent or
escalated automatically. One instance is assumed (REQ-NF-SCAL-6.1 says the tier is stateless; with several instances the job
would warn once per instance, which is harmless).

**D8. TLS and CORS (planned here; built in Prompt 4, see D22 to D24).** `CORS_ORIGIN` handling in `SecurityConfig` already exists and rejects wildcards at
startup. Prompt 4 adds an integration test for an unlisted `Origin` (preflight and actual request). HSTS and the other security
headers need either `server.forward-headers-strategy` or an explicit always-on HSTS matcher, because Spring Security sends
HSTS only on requests it sees as secure, and behind Nginx the application sees plain HTTP. There are no cookies, so HTTPS-only
cookie flags do not apply. TLS termination itself belongs to the Nginx and Let's Encrypt infrastructure work, not to this
codebase; REQ-FUNC-PDPA.5 and REQ-NF-SEC-3.2 cannot be marked Done from application code alone.

## Key management and rotation

- The `v1:` prefix on the ciphertext lets a later scheme coexist with the first. Rotating `PII_ENCRYPTION_KEY` or
  `PII_BLIND_INDEX_KEY` needs a re-encrypt or re-hash migration and is out of scope for the pilot (as for the bank key, TBD-16,
  and the proof key, TBD-29 item 9).
- Losing `PII_ENCRYPTION_KEY` makes every stored mobile number unreadable and the system could no longer send an SMS Receipt.
  Losing `PII_BLIND_INDEX_KEY` makes login and duplicate checks fail for existing Farmers, although it can be recomputed from
  decrypted numbers if the encryption key survives. Back the two keys up together, separately from the database backup, and
  never in version control (REQ-NF-SEC-3.4). A database backup is useless without both keys.
- Compare ADR-0010 and `docs/runbooks/proof-storage.md`: the proof key is also separate, has no rotation tool, and losing it
  makes every file unreadable. The runbook for PII keys is a Prompt 4 item.
- Three separate keys (bank, PII encryption, blind index) plus the proof key means a leak of one does not open the others.

## Consequences

- Positive: the registered mobile number meets REQ-FUNC-PDPA.4; a 21-day request is logged, auditable and visible; an
  erasure keeps the Ledger intact; every new decision is reviewable.
- Negative: the Farmer list loses prefix search and mobile sort (a usability change for Staff); a backfill migration with real
  risk is needed; key loss is unrecoverable; erasure leaves proof files and free-text Inquiry content untouched until TBD-33 is
  decided; an issued Farmer Portal JWT survives an erasure until it expires.
- Deviation: consent fields stay in plaintext (D2); accepted by the owner 2026-10-26 and applied to REQ-FUNC-PDPA.4 and REQ-NF-SEC-3.1.
- Prompt 4 (D19 to D24): contact details, bank name and holder name are now ciphertext too, so the PII key protects more and its loss costs more; an erased Farmer can no longer be changed or paid; the application emits HSTS and four other headers; the unlisted-Origin 403 is Spring's plain text, not the envelope. Still not Done: REQ-FUNC-PDPA.5 and REQ-NF-SEC-3.2 (no host), REQ-FUNC-PDPA.3 and REQ-NF-SEC-3.6 (TBD-33).
- Open items for the owner: the PDPA adviser check; the Proof of Payment and Reversal justification files (TBD-33); the
  Inquiry free text (`inquiry_text`, `reply_text`); an issued Farmer Portal JWT surviving an erasure; the paths an erased
  Farmer can still reach (D16 addendum, narrowed by D20: the Farmer write routes and a new Disbursement are closed; an issued
  Portal JWT, an Admin reply to an old Inquiry, the Inquiry free text and re-registering the old number stay open). Decided in
  Prompt 3: Ledger entries and `resulting_balance` are in the export (D13) and a second `ERASURE` request is `409` (D14).
  Prompt 4 adds: key rotation for all four keys (TBD-16); verification of TLS on a real host (D24); the HSTS max-age choice
  (D23); whether the 403 for an unlisted Origin should be the envelope (D22). The bank details body and unknown properties
  are decided (D27, no longer open). Prompt 5 adds: whether the Managed MySQL storage and backups are encrypted at rest (D26,
  unverified); the SMS rate to confirm (D28).

## What Prompts 2 to 4 will build (high level, not binding)

- **Prompt 2 (mobile and SMS protection):** migration V16 (widen columns, `mobile_number_hash`, `erased_at`, backfill, hash
  unique index; a Java-based or one-off backfill); a `PiiProtector` in `common.security` beside the bank protector and its
  properties; changes to `FarmerRepository`, `PortalLoginRepository`, `SmsReceiptRepository`/`SmsReceiptRow`, the Farmer list
  search and `FarmerSortField`; tests for round trip, tamper, duplicate-after-normalisation, login by hash, list search by
  exact number.
- **Prompt 3 (Data Subject Requests, built; migration V19, see the D13 to D18 addendum):** migration V19 (`data_subject_request`); `lk.lactoledger.pdpa` repository, service and
  controller; `ErasureHandler` and its pseudonymising implementation; the read-only export service; the two
  `AdminOnlyActions` entries; the overdue job and `@EnableScheduling`; tests for scoping (404), the 21-day `due_at`, the
  duplicate 409, the single transaction, erasure and the export content.
- **Prompt 4 (hardening):** CORS integration test for an unlisted origin, HSTS and forwarded-header handling, a PII key
  runbook, `.env.example` and `application.yml` entries for the new variables, Appendix F status updates, and a final
  traceability check.

## Addendum (Prompt 2): D9 to D12, mobile number and SMS Receipt protection built

All four are ASSUMPTIONS. They record how D1 was built.

**D9. Migration mechanism (ASSUMPTION).** ADR-0001 stays SQL-first for DDL; one Java migration is a recorded exception for the
data step, because the keys live in the application and SQL cannot encrypt. Three new files; V1 to V15 are not edited.

- **V16 (SQL):** `farmer.mobile_number` to `VARCHAR(255) NOT NULL`; new `farmer.mobile_number_hash CHAR(64) NULL` and
  `farmer.erased_at DATETIME NULL`; `sms_receipt.farmer_mobile_number` to `VARCHAR(255) NOT NULL`. `idx_farmer_mobile_number`
  stays until V18.
- **V17 (Java, `lk.lactoledger.migration.V17__encrypt_farmer_mobile_numbers`):** idempotent backfill. Rows with a NULL hash whose
  number does not start with `v1:` are processed. Pass 1 computes every hash and checks for collisions among those rows and
  against hashes already stored; on any collision it throws before writing anything, and the message lists Farmer ids only.
  Pass 2 writes ciphertext and hash. Then every `sms_receipt.farmer_mobile_number` that does not start with `v1:` is encrypted
  with the Farmer id reached through `milk_intake_record`. It uses `PiiProtector` and `MobileNumberIndex`, so it imports no
  `javax.crypto`, and it logs nothing. Limits: it reads all candidate rows into memory (fine for a pilot, not for millions);
  a row that has a NULL hash but already starts with `v1:` is skipped and then stops V18, which is intended.
- **V18 (SQL):** `mobile_number_hash NOT NULL`, `UNIQUE INDEX idx_farmer_mobile_number_hash`, `DROP INDEX idx_farmer_mobile_number`,
  in one `ALTER` so the table never has no unique index. It fails while a NULL hash remains.
- **How a Java migration gets Spring beans (verified in the jars, not guessed).** Spring Boot 4.1.1's
  `FlywayAutoConfiguration` takes an `ObjectProvider<JavaMigration>` and passes every bean to Flyway 12.4.0 through
  `FluentConfiguration.javaMigrations(...)`. So the migration is a `@Component` extending `BaseJavaMigration`; Flyway reads
  the version and description from the class name. It sits outside `db/migration` so Flyway's classpath scan does not also
  create it without its constructor arguments. A test runs the same class through Flyway against a real MySQL.
- **Rollback.** Each file has a rollback note (V17's is in its Javadoc, because it has no SQL file). Back up first; the reverse of
  V17 is decrypt-and-restore with the same keys, then clear the hash; V16 and V18 are reversed by the commented `ALTER`s, in
  reverse order and only after the reverse of V17. The pilot database is empty (ADR-0001), so the risk is mainly in developer
  databases with real-looking data. Because the app starts Flyway itself, the new keys must be set before the first start after
  this change.

**D10. Keys (ASSUMPTION).** `PII_ENCRYPTION_KEY` and `PII_BLIND_INDEX_KEY`, each base64 of exactly 32 bytes, no defaults. Startup
fails if either is missing, blank, not base64 or the wrong length, or if the two decode to the same bytes. Messages and
`toString` never contain a key. They are also different from the bank and proof keys by convention only; the code does not compare
those.

**D11. One normalisation rule (ASSUMPTION).** `MobileNumberNormalizer` (public, in `common.security`) holds the A2 rule of
ADR-0009; `NotifyLkMobileNumbers` delegates to it and its tests are unchanged. When the number is not recognised, the hash input is
the trimmed value with spaces, hyphens and one leading `+` removed. Registration, Farmer Portal login, the duplicate check and the
list search all hash that same input.

**D12. Structure (ASSUMPTION).** New classes in `common.security`: `PiiProperties`, `PiiConfig`, `PiiProtector` and `AesGcmPiiProtector`,
`MobileNumberIndex` and `HmacMobileNumberIndex`, `MobileNumberNormalizer`. `AesGcmBankAccountProtector` and the bank key are untouched.
`AesGcmPiiProtector` repeats the bank scheme on purpose (AES-256-GCM, 128-bit tag, random 12-byte IV, Farmer id as associated data,
`v1:` + base64); the small duplication keeps the two keys and classes apart without refactoring the bank class. The two crypto
classes are added by name to the allowed set of `BankAccountAccessArchTest`. A structure test says only `FarmerRepository`,
`PortalLoginRepository`, `SmsReceiptRepository` and the V17 class name the mobile number column in main code.

What changed for callers: `FarmerRepository` decrypts on every read and returns the plaintext number in the existing records, so
services, events and responses are unchanged; `GET /api/v1/farmers` search is an exact match and `sort=mobileNumber` is a
`400 Invalid request`; `SmsReceiptRepository` encrypts the receipt number with the Farmer id from `MilkIntakeRecordedEvent`.
Still open: key rotation (TBD-16), phone number format validation (TBD-27).

## Addendum (Prompt 3): D13 to D18, Data Subject request workflow built

The owner accepted D13 to D15 before the build. All six are ASSUMPTIONS. They record how D3 to D7 were built. The migration
is **V19** (V17 and V18 are the mobile number steps of D9); the table is SRS B.11.

**D13. Ledger entries are part of the ACCESS export, `resulting_balance` included.** An access response should be complete,
and the Admin who fulfils the request can already read the Ledger. The ADR D6 sentence that said the export was not the
balance field is removed. Entries are listed exactly as stored (no arithmetic), oldest first, through a new read method of
`LedgerService`, because only `LedgerService` may use `LedgerRepository` and only the ledger package may name the ledger
tables.

**D14. A second ERASURE request for an erased Farmer is `409` "Farmer already erased".** The check is at creation, after the
Farmer is found in the caller's center (a Farmer of another center is still the generic 404). An ACCESS request for an erased
Farmer is allowed; the export shows the profile as erased: the personal fields (number, contact details, bank fields,
last four digits) are `null` and `erasedAt` is set; the Intake, Disbursement, Inquiry and Ledger parts are unchanged.

**D15. The ACCESS export is re-readable.** `fulfil` locks the request row (`FOR UPDATE`). On a `FULFILLED` ACCESS request it
re-reads the export, answers `200`, and changes nothing, because the first response can be lost and the export is never
stored. On a `FULFILLED` ERASURE request it answers `409` "Request already fulfilled". A repeat that races the first one waits
on the lock and then sees `FULFILLED`.

**D16. Erased Farmer guard, and what an erased Farmer can still reach.** Facts found: `IntakeService` calls
`FarmerCCService.requireRegisteredFarmer`, which accepts a Farmer when `consent_signature_captured` is set and
`consent_timestamp` exists, in the caller's center; nothing looked at erasure. The SMS path takes the number from the
Farmer record, passes it to `NotifyLkMobileNumbers.normalize`, which does not recognise the placeholder (it has letters), and
`NotifyLkSmsGatewayClient` answers a failure without calling the gateway. So an SMS would not have been sent, but an Intake
(Ledger increase and receipt row) would have been recorded for an erased Farmer. The smallest guard: `Farmer` carries
`erasedAt`, and `requireRegisteredFarmer` refuses an erased Farmer with the existing `FarmerNotRegisteredException` text
(`404 Farmer not found or registration incomplete`). Nothing else was changed. Paths an erased Farmer can still reach (listed
in TBD-37, not changed): (1) a new **Disbursement** can be created for the Farmer (CASH when the balance is above zero; BANK
is refused because the bank number is gone); (2) an **Inquiry** reply by an Admin to an old Inquiry of the Farmer sends an
SMS to the placeholder number, which the gateway client rejects and logs as a failure; (3) an already issued **Farmer Portal**
JWT keeps working until it expires (request authentication does not read the session rows, ADR-0004 F7), so the Farmer can
still read the Portal and submit an Inquiry; new Portal login is impossible; (4) Staff and Admin can still call the Farmer
update routes (bank details, contact details, phone type, consent) on an erased Farmer, which can store new personal data
on the row; (5) the erased number can be registered again as a new Farmer; (6) a free-text Inquiry the Farmer wrote stays
readable by the center's Admins.

**D17. Fixed error texts, none echoing input, each mapped in `GlobalExceptionHandler`.** `409 Request already open`,
`409 Request already fulfilled`, `409 Farmer already erased`. A missing Farmer, a Farmer of another center, and an unknown or
other-center request id are the existing `404 Resource not found` and write nothing (ADR-0005 G5).

**D18. Overdue rule and clock.** A request is overdue only when `now` is strictly after `due_at`; one fulfilled exactly at
`due_at` is on time. Every timestamp is the injected Clock as UTC `LocalDateTime` at whole seconds, never client-supplied. `due_at`
is `received_at` plus 21 days, computed only in `DsrDeadlines.dueAt`.

**How it was built (structure).**
- `lk.lactoledger.pdpa`: `DataSubjectRequestController` (three routes), `DataSubjectRequestService` (create, list, fulfil, one
  transaction each), `DataSubjectRequestRepository` (every statement reaches the center through the Farmer join),
  `DataSubjectExportService`, `ErasureHandler` and `PseudonymisingErasureHandler`, and the pure classes
  `DataSubjectRequestStatus` (with the one transition map), `DataSubjectRequestType`, `DsrDeadlines`, `OverdueSelector` and
  `ErasurePlaceholder` (`ERASED:<farmerId>`).
- *Export reads* go through the owning module with the caller's CenterScope plus the Farmer id: `FarmerExportReader` (farmer
  package; reveals the account number and returns its last four characters only when the number has at least 8 characters,
  the same rule as the masked number of the bank details response), `FarmerIntakeHistoryRepository`,
  `FarmerDisbursementHistoryRepository` (no file reference, no dispute reason, no staff id), `InquiryRepository.findAllOfFarmer`
  and `LedgerService.listEntries`. The pdpa package contains no SQL on another module's table.
- *Erasure order, all in the fulfil transaction:* `FarmerRepository.pseudonymise` (must match exactly one row, else
  `FarmerAlreadyErasedException` and a rollback), then `PortalLoginRepository.clearPortalCredentials`,
  `PortalSessionRepository.deleteOfFarmer` and `SmsReceiptErasure.replaceNumbers`. The Portal credential is cleared in
  `PortalLoginRepository`, not in `FarmerRepository` as the prompt said, because `CredentialsAccessArchTest` keeps every
  mention of `credentials_hash` in the login repositories. `SmsReceiptRepository` stays package-private; `SmsReceiptErasure` is
  the public door.
- *One-open-request rule:* `create` locks the Farmer row (`FarmerRepository.lockAndReadErased`, `FOR UPDATE`, scoped to the
  caller's center) and then checks; two concurrent creates are serialised and the second gets `409`. A test with two threads
  proves it.
- *Daily job:* `PdpaProperties` (`PDPA_OVERDUE_CHECK_CRON`, `PDPA_DUE_SOON_DAYS`, defaults `0 0 6 * * *` and 3, not secrets),
  `PdpaConfig` (`@EnableScheduling`), `OverdueRequestCheck` (a thin `@Scheduled(zone = "Asia/Colombo")` wrapper around
  `OverdueSelector.select`) and the package-private `OpenRequestScanRepository` for the one read with no caller. It logs one
  WARN with request ids and counts, nothing else, and nothing is sent (TBD-10).
- *Architecture tests:* no exemption was added. `OpenRequestScanRepository` is package-private, as `SmsReceiptRepository` is,
  so the "public repository methods take a CallerScope" rule does not apply. Allow-lists extended by name: the four new
  repositories in `CredentialsAccessArchTest.JDBC_CLIENT_USERS`, and `LedgerEntryRow` in `LedgerPackageRulesTest.PUBLIC_API`.
  `AdminOnlyActions` gained `VIEW_DATA_SUBJECT_REQUESTS` and `FULFIL_DATA_SUBJECT_REQUEST`.
- *Limits:* the export reads every row of the Farmer into one document (no paging), fine at pilot scale; the TBD-33 gaps stay
  open: Proof of Payment files, Reversal justification files, Inquiry free text, an issued Portal JWT.

## Addendum (Prompt 4): D19 to D24, field encryption finished, erased-Farmer gaps, transport hardening

The owner accepted D19, D20 and D21 by asking for the recommended solution. All six are ASSUMPTIONS. Migrations are **V20** (SQL)
and **V21** (Java); V1 to V19 are not edited.

**D19. Contact details, bank name and holder name are encrypted (ASSUMPTION).** `farmer.contact_details`, `farmer.bank_name` and
`farmer.bank_account_holder_name` are stored with `PiiProtector` (`PII_ENCRYPTION_KEY`, the Farmer id as associated data, the `v1:`
form). REQ-FUNC-PDPA.4 and REQ-NF-SEC-3.1 say "bank account details", and REQ-FUNC-FARMCC.3 defines them as bank name, account
number and holder name; the contact details are Farmer PII. `bank_account_number` stays under `BankAccountProtector` and is NOT
migrated. NULL stays NULL. `FarmerRepository` protects on insert and update and reveals on every read (detail, Portal profile,
ACCESS export row; erasure keeps writing NULL); `FarmerCCService` still validates plaintext lengths, so no input limit was shortened.
The `pdpa` package did not change for this: the export reads through `FarmerExportReader`. No class other than `FarmerRepository`
mentioned the three columns in `src/main` (searched before the build); `FarmerTextColumnAccessArchTest` now keeps it so, with V21
as the only other file allowed.
Widths (V20, arithmetic in the file): stored form is `v1:` + base64(12-byte IV, n bytes, 16-byte tag), n at most 4 bytes per
character; 255 characters give 1403 stored characters, 100 give 575. Columns: `contact_details VARCHAR(1536)`, `bank_name`
and `bank_account_holder_name` `VARCHAR(640)` (margin about 9 to 11 percent). Consequence: these three columns can no longer be
searched or sorted in SQL (nothing did). The PII key now protects more data, so losing it has a larger effect
(`docs/runbooks/pii-keys.md`).

**D20. Two paths of an erased Farmer are closed (ASSUMPTION).** With the existing `409` text "Farmer already erased"
(`FarmerAlreadyErasedException`, mapped in `GlobalExceptionHandler`): (a) the Farmer write routes (contact details, bank details,
phone type, consent capture) refuse an erased Farmer; (b) a new Disbursement for an erased Farmer is refused. Both use one method,
`FarmerCCService.requireNotErased` (private `refuseErased`), which locks the Farmer row (`FarmerRepository.lockAndReadErased`,
`FOR UPDATE`) so an erasure cannot slip in between the check and the write of the same transaction. A missing or other-center
Farmer is still the generic `404` (checked first, so the erased state is never disclosed across centers).
`DisbursementService.createDisbursement` calls it once, after the cadence check and before the BANK eligibility check (the other
Farmer checks there are for BANK only or for the balance, so none of them is a common place). Reading, the ACCESS export and the
existing Disbursement steps (proof, flag, reversal) are unchanged. Still open and listed in TBD-37: an already issued Farmer Portal
JWT, an Admin reply to an old Inquiry, the Inquiry free text, and registering the old number again as a new Farmer. Structure
note: `farmer` and `disbursement` now import `FarmerAlreadyErasedException` from `pdpa`, while `pdpa` already depends on `farmer`;
no architecture rule forbids the package cycle, and the exception was not moved because the owner asked to reuse it.

**D21. V21 encrypts every non-NULL value, with no "already encrypted" test (ASSUMPTION).** Free text can legitimately start with
`v1:`, so a text test could skip a real plaintext value. Safety comes from Flyway running the migration once, in one transaction:
a failure part-way rolls every row back and leaves V21 unapplied. This differs from V17 on purpose (V17 is idempotent, because a
mobile number cannot look like ciphertext). Rows are read once, then written in batches of 500 with one `UPDATE` per Farmer for the
three columns. Proven on a real MySQL: a forced failure on the 510th protect call (after a full batch was sent) leaves all 520 rows
unchanged and V21 unrecorded; a run by hand a second time wraps the values again (documented, not prevented). V21 imports no
`javax.crypto`. Rollback (in the class Javadoc): back up first; the reverse is decrypt-and-restore with the same key, then V20's
commented `ALTER`s.

**D22. CORS rejection stays Spring's own 403 (ASSUMPTION).** A request from an Origin that is not listed is answered `403` before
any controller runs, on protected routes, on login and on a preflight, with no `Access-Control-Allow-Origin`. Measured body: the
plain text `Invalid CORS request` (not the standard envelope, and not JSON). SRS §4.3.1 asks for "HTTP 403" and does not ask for the
envelope, so NO custom handler was added. A request with no `Origin` header is not blocked by CORS. An empty or wildcard
`CORS_ORIGIN` already stopped startup; a test now says so.

**D23. Transport headers (ASSUMPTION).** Measured before the change (Spring Security 7.1.1 defaults, plain HTTP request): `Vary`,
`X-Content-Type-Options: nosniff`, `X-XSS-Protection: 0`, `Cache-Control: no-cache, no-store, max-age=0, must-revalidate`,
`Pragma: no-cache`, `Expires: 0`, `X-Frame-Options: DENY`, and NO `Strict-Transport-Security` (Spring sends it only on requests it
sees as secure, and behind Nginx it sees plain HTTP). Added in `SecurityConfig`: `Strict-Transport-Security` on every request
(matcher `AnyRequestMatcher`), max-age from `HSTS_MAX_AGE_SECONDS` (property `lactoledger.security.hsts-max-age-seconds`),
`Referrer-Policy: no-referrer`, and `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'` (a JSON API serves no
page). HSTS default **2592000 seconds (30 days)**: long enough to protect a returning browser, short enough that a broken HTTPS
set-up is undone within a month; the trade-off is that a long max-age is hard to undo if HTTPS breaks, so raise it only after a
stable period (31536000 is the usual next step). `includeSubDomains` is OFF because the host name is not known and the setting
would bind every subdomain; `preload` is OFF because it is very hard to undo. A negative value stops startup; 0 is the rollback
value. `server.forward-headers-strategy` is NOT used, so the application never trusts `X-Forwarded-*` from a caller (a test reads
`application.yml` and sends forged headers). HSTS is emitted by the application and NEVER by Nginx (the runbook says so). Each
header is checked by a test on a protected route, on 401, 403 and 405 responses and on a CORS rejection.

**D24. REQ-FUNC-PDPA.5 and REQ-NF-SEC-3.2 cannot be Done from application code (ASSUMPTION).** TLS ends at Nginx on the Droplet
(Infrastructure epic). Both stay In Progress until a deployed host has been verified with the commands in
`docs/runbooks/transport-security.md`. Managed MySQL over TLS is a connection-string setting (`sslMode`, Connector/J) that no host
exists to test.

**Built or changed in Prompt 4.** Code: `FarmerRepository`, `FarmerCCService`, `DisbursementService`, `SecurityConfig`, V21.
Migration: V20. Config: `HSTS_MAX_AGE_SECONDS` in `application.yml`, `.env.example` and the README (not a secret). Docs:
`docs/runbooks/transport-security.md`, `pii-keys.md`, `data-subject-requests.md`, `docs/viva/pdpa-notes.md`.

## Addendum (Prompt 5): D25 to D28, gap closure

All four are ASSUMPTIONS unless a sentence quotes the SRS. They record what Prompt 5 found and decided; the code changes are small
(the SMS rate setting and its estimator) and everything else is a test or a document.

**D25. Proof of Payment file references (ASSUMPTION).** The files, and the Reversal justification files, are AES-256-GCM encrypted
on disk under `PROOF_ENCRYPTION_KEY` (ADR-0010 D3, D4). The database column `disbursement.proof_of_payment_file_ref` (and the
justification column) holds only the server-made random reference `<uuid>.<ext>`. It contains no personal data, is not derived
from any Farmer value, and is NOT encrypted: encrypting a random name would protect nothing and would stop the database from
finding the file. The reference is bound into the file as the GCM associated data, so a file copied to another reference does not
decrypt (a test shows this). What this means for the task wording "Proof of Payment file references": the references are not
personal data and are stored in plaintext on purpose; the protected thing is the file content, which is ciphertext on disk. A
person who has the database but not the key and the volume learns only that a file exists. The files may themselves contain a
Farmer's name or bank details when decrypted, which is why they stay a TBD-33 item for erasure.

**D26. What "financial data" means in REQ-FUNC-PDPA.4 and REQ-NF-SEC-3.1 (ASSUMPTION; the last point is NOT verified).** The
application-layer AES-256 covers the Farmer PII (registered mobile number, contact details) and the bank account details (bank
name, holder name, account number), and the Proof of Payment files. Ledger entries, Milk Intake Records and Disbursement amounts
stay as DECIMAL columns, because the Ledger rules need them in SQL: arithmetic on `ledger_balance`, the non-negative balance CHECK
and the balance replay audit (Invariants 3 and 4, ADR-0008). Encrypting them would break those rules. Their protection is:

- Collection Center scoping at the data-access layer (Invariant 6; a caller of another center gets `404`);
- TLS in transit (REQ-FUNC-PDPA.5, which stays In Progress until a host is verified, D24);
- encryption of the database storage and its backups BELOW the application, which is **NOT verified**. Before the pilot the
  project owner must check, in the documentation of the chosen DigitalOcean Managed MySQL plan, whether the storage and the
  backups are encrypted at rest, and record the answer (`docs/runbooks/transport-security.md`, section "Encryption below the
  application"). This ADR does not claim it. If the answer is no, "AES-256 at rest for all financial data" is not met for these
  columns and the owner must decide (for example another plan, or a documented exception).

This reading of "financial data" is an interpretation: the SRS does not list the columns. It is recorded in TBD-37.

**D27. Unknown property on the bank details route (DECIDED by the owner).** `PUT /api/v1/farmers/:id/bank-details` ignores a property
it does not know and stores it nowhere (a test proves that only the three bank columns change). The owner decided to keep this
behaviour. It is no longer an open item (it is removed from the Open items above, from `docs/viva/pdpa-notes.md`, and the
REQ-FUNC-PDPA.9 note in the SRS already says "an extra property is stored nowhere").

**D28. Lock-order audit, and the SMS cost decision (ASSUMPTION).**
- *Lock-order audit:* one inversion was found and fixed (the Disbursement flag); every other path already locks the Farmer row
  first. The table and the evidence are in "Lock-order audit result" below. `FarmerCCService.lockFarmer` and one line in
  `DisbursementService.flagDisbursement` are the only code change; no Ledger arithmetic changed.
- *REQ-FUNC-PDPA.7:* the rate is configuration (`SMS_COST_PER_MESSAGE_LKR`, default `0.90`, "approximately", must be above zero),
  held by `SmsCostProperties`. `SmsCostEstimator.estimate(long)` is a pure BigDecimal calculation (scale 2, `HALF_UP`, a negative
  count is refused). It is a seam: nothing in the application calls it at runtime, and nothing is automated. How to count a billing
  period, and why the count is a lower bound (Inquiry-reply SMS are not stored in `sms_receipt`; failed sends are), is in
  `docs/runbooks/sms-budget.md`. The exact current Notify.lk rate is a placeholder to confirm (TBD-37). SMS dispatch is unchanged.

### Lock-order audit result (Prompt 5, part B)

Reason: `DisbursementService.createDisbursement` takes the Farmer row lock (`FarmerCCService.requireNotErased`, `FOR UPDATE`) before it
reads the balance (D20). Method: every `FOR UPDATE` in `src/main` was listed (six statements: `LedgerRepository.LOCK_BALANCE`,
`ENTRY_FOR_INTAKE`, `ENTRY_FOR_DISBURSEMENT`, `FarmerRepository.LOCK_ERASED`, `DataSubjectRequestRepository.FIND_FOR_UPDATE`; the
Farmer row lock of `lockLedger` and of `lockAndReadErased` is the same row), plus every `UPDATE` or `INSERT ... SELECT` that joins
`farmer`, `disbursement` or `ledger_entry`. Row locks were then MEASURED on MySQL 8.4 (`performance_schema.data_locks`) for the two
statements whose lock set was not obvious. Findings: `UPDATE disbursement d JOIN farmer f ...` (flag, proof upload moves) takes an
exclusive record lock on the Disbursement row AND a shared record lock on the Farmer row. F = Farmer row, D = Disbursement row,
L = Ledger entry rows, R = Data Subject request row. "Fs" is the shared Farmer lock taken by a join.

| Transaction | Lock order (explicit locks in bold) | Verdict |
| --- | --- | --- |
| Milk Intake Record (`IntakeService.record`) | **F** (`lockLedger`), insert Intake row, **L** (`ENTRY_FOR_INTAKE`, insert entry), update F balance | F first |
| Disbursement create | **F** (`requireNotErased`), then insert D (new row) | F first |
| Disbursement confirm (proof upload) | **F** (`lockLedger`), D (two compare-and-set moves), **L** (`ENTRY_FOR_DISBURSEMENT`, insert decrease) | F first |
| Disbursement flag, BEFORE this change | D (X, the UPDATE), then Fs | **inversion** |
| Disbursement flag, AFTER this change | **F** (`lockFarmer`), D | F first |
| Reversal | **F** (`lockLedger`), D (insert Reversal row, shared on the original), **L** (insert increase) | F first |
| Farmer write routes (bank, contact, phone type, consent) | **F** (`refuseErased`), update the same F row | F only |
| Data Subject request create | **F** (`lockAndReadErased`), insert R (a NEW row) | F, then a new row |
| Data Subject request fulfil, ACCESS | **R** (`FIND_FOR_UPDATE`), reads (no locks), Fs (the `markFulfilled` join) | R, then Fs |
| Data Subject request fulfil, ERASURE | **R**, F (`pseudonymise` UPDATE), Portal credential and session rows, `sms_receipt` rows | R, then F |
| Ledger balance, audit, export reads | no row lock (plain reads) | none |

Verdict:
- One inversion: the flag updated the Disbursement row first and then took a shared lock on the Farmer row (observed: with the
  Farmer row locked by another transaction, the flag already held a lock on the Disbursement row while it waited). Every other path
  takes the Farmer row first. A deadlock needs a flag whose pre-read is stale and a Reversal on the same original in the same instant,
  so it is rare, and InnoDB would have aborted one transaction with a rollback (no Ledger damage, but one caller would see an
  error). Fix: the flag calls `FarmerCCService.lockFarmer` (the Farmer row lock only, no erased check, so an erased Farmer's
  Disbursement can still be flagged, D20) after its validation and before the compare-and-set update. This amends the ADR-0011 D3
  sentence "no lock": the flag still makes no Ledger call and writes no Ledger or balance value. Test:
  `FlagLockOrderIntegrationTest` (fails on the old order, passes now) and the order check in `DisbursementServiceFlagTest`.
- The request fulfil takes R before F, which is the reverse of "F first". It was left unchanged on purpose: the only path that locks
  F then R (create) inserts a NEW request row that no fulfil can hold, and two fulfils of one request serialise on R, so no cycle can
  form. If a later path locks an EXISTING request row after a Farmer row, revisit this.
- Limits: the order of the locks inside ONE join statement is MySQL's choice and cannot be read from `data_locks`; the table orders
  statements, not the locks inside a statement. Locks on `milk_intake_record`, `sms_receipt` and the Portal tables were not
  measured; they are always taken after the Farmer row in the paths above. The lock wait timeout is MySQL's default; nothing in
  the application changes it.
