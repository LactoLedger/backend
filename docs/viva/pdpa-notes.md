# Component 8 viva notes: PDPA compliance and Data Subject rights

Plain notes, one page. Sources: SRS §3.8 and §5.3, ADR-0015 (D1 to D28), the runbooks in `docs/runbooks/` and the test classes
named below. No legal advice and no claim that the system is "PDPA compliant": several points depend on a PDPA adviser who has not
been named yet.

## 1. The main decisions and their trade-offs

1. **Encrypt in the application, not in the database (D1, D19).** `PiiProtector` (AES-256-GCM, random IV, the Farmer id as
   associated data) protects the mobile number, contact details, bank name and holder name; `BankAccountProtector` does the same for
   the account number with a key of its own. Trade-off: a value cannot be searched or sorted in SQL, and a copied ciphertext does
   not decrypt on another Farmer's row. Database-column encryption was not chosen because the key would sit with the database.
2. **A blind index for the mobile number (D1).** Login and the duplicate check need an exact lookup, which random-IV ciphertext
   cannot give. A keyed hash (HMAC-SHA256, separate key) carries the unique index. A plain hash would be reversible by trying every
   Sri Lankan number. Trade-off: the list loses prefix search and the mobile sort.
3. **Consent fields stay in plaintext (D2).** The database CHECK and the consent gate compare them in SQL; they hold no identity
   content. This is a deviation from the SRS wording that the owner accepted and recorded.
4. **Erasure is pseudonymisation, not deletion (D3, TBD-33 option b).** Personal fields are replaced or cleared; Ledger entries,
   Milk Intake Records and Disbursements are kept (Invariant 5, Rule 7). Trade-off: the system does not "forget" the financial
   history, and proof files, justification files and Inquiry text are untouched. This is the biggest open point.
5. **The 21-day clock is set by the server (D5, D18).** `due_at` is the server's `received_at` plus 21 days, computed in one place;
   overdue is derived, never stored, so it cannot go stale. A daily WARN with ids only; nobody is notified automatically (no DPO at
   pilot scale, Constraint 5).
6. **V21 encrypts everything, with no "already encrypted" test (D21).** Free text can start with `v1:`, so a text test could skip a
   real plaintext value. Safety comes from Flyway running it once in one transaction. Trade-off: running it by hand twice would
   wrap the data twice; a test shows this and the class Javadoc says so.
7. **One check for an erased Farmer (D20).** `requireNotErased` locks the Farmer row and refuses with the existing 409. The Farmer
   write routes and a new Disbursement use it; existing Disbursements can still be confirmed, flagged and reversed, so the Ledger
   can still be made whole.
8. **HSTS is emitted by the application, not the reverse proxy (Caddy), and X-Forwarded headers are not trusted (D23).** Behind Caddy the application
   sees plain HTTP, so HSTS is matched on every request. Trade-off: the max-age (30 days by default) is a balance between
   protection and being locked out if HTTPS breaks; `includeSubDomains` and `preload` are off because the host is unknown and both
   are hard to undo.
9. **The CORS 403 is Spring's own text (D22).** The SRS asks for the 403 only, so no custom handler was added; the body is the
   plain text `Invalid CORS request`, not the JSON envelope.

## 2. How it is checked (tests)

- Encryption at rest: `AesGcmPiiProtectorTest` / `AesGcmPiiProtectorPropertyTest` (round trip, tamper, other Farmer),
  `FarmerTextProtectionPropertyTest` (255 four-byte characters fit the column), `FarmerRegistrationIntegrationTest`,
  `FarmerBankDetailsIntegrationTest` (raw columns hold no plaintext), `FarmerTextColumnAccessArchTest` and
  `MobileNumberAccessArchTest` (only the repository and the migration name the columns), `SchemaMatchesAppendixBTest` (widths).
- Migrations on a real MySQL: `MobileNumberBackfillMigrationTest` (V17) and `FarmerTextBackfillMigrationTest` (V21: legacy rows
  including a text starting with `v1:`, a NULL and a 255-character Unicode value; a failure on the 510th protect call leaves all
  520 rows unchanged).
- Requests and erasure: `DataSubjectRequestApiIntegrationTest`, `DataSubjectRequestAtomicityIntegrationTest`,
  `PseudonymisingErasureIntegrationTest`, `OverdueSelectorTest`, `DsrDeadlinesTest`, `OverdueRequestCheckTest`.
- Erased Farmer: `ErasedFarmerPathsIntegrationTest` (each write route and a new Disbursement give 409 and change nothing; proof,
  flag and reversal still work; a Farmer who is not erased is unaffected; another center's Farmer is the generic 404).
- Transport: `CorsAndSecurityHeadersTest` (unlisted Origin on a protected route, on login and on a preflight: 403, nothing reached,
  no `Access-Control-Allow-Origin`; listed origins pass; the headers on 200, 401, 403, 405 and on a CORS rejection) and
  `SecurityConfigStartupTest` (empty or wildcard `CORS_ORIGIN` stops startup; no forward-headers setting).

- Prompt 5: `FarmerDataSameProtectionAsLedgerIntegrationTest` (REQ-FUNC-PDPA.1: the PII columns are `v1:` ciphertext, the proof
  file on disk holds no marker, and another center gets the same 404 for the detail, bank details and export as for the Ledger
  balance), `SmsCostEstimatorTest` and `SmsCostPropertiesTest` (REQ-FUNC-PDPA.7, jqwik properties), `NoDpoOrSuperAdminTest`
  (REQ-FUNC-PDPA.6, REQ-FUNC-AUTH.7). For REQ-FUNC-PDPA.8 the existing `SmsReceiptDispatchIntegrationTest` and
  `NotifyLkSmsGatewayClientTest` bound one attempt by the timeouts only.

## 3. Likely examiner questions

1. *Is the system PDPA compliant?* I cannot say that. The code implements the requirements as written in the SRS and records what
   is assumed. Several points need a PDPA adviser: whether keeping financial records after an erasure request is acceptable,
   proof files, Inquiry text, backups, identity checks. The adviser has not been named.
2. *Why not delete the Farmer's rows?* The Ledger is append-only and Disbursements are retained permanently by other
   requirements. Deleting would break the audit trail and Invariant 5. The conflict is open (TBD-33).
3. *What does erasure not do?* It leaves proof and justification files, Inquiry text, backups and logs taken earlier, and an issued
   Portal token until it expires. The runbook lists them and tells the Admin to say so to the Farmer.
4. *What if the encryption key is lost?* Every stored number, contact detail, bank name and holder name is unreadable and there is
   no recovery. The runbook says exactly what stops. There is no key rotation tool; the runbook says what one would need.
5. *Is data encrypted in transit?* The application does not terminate TLS; Caddy, the reverse proxy, will. The application sets HSTS and other
   headers and a test proves it. Nothing about TLS is verified until a host exists, so those two requirements stay In Progress.
6. *Why is the unlisted-Origin 403 not JSON?* The SRS asks for the 403 only. Spring answers before any controller runs. A custom
   body would be extra code with its own risk; it is a recorded choice the owner can reverse.
7. *Can an erased Farmer still be paid or edited?* No new Disbursement and no edit (409). Existing Disbursements can still be
   confirmed, flagged and reversed. Four other paths remain open and are listed in TBD-37.
8. *Does the bank details route reject extra fields?* No, by the owner's decision (D27): an extra property is ignored and stored
   nowhere, and a test proves only the three bank columns change.
9. *How do you know the 21 days are respected?* The server sets and stores both timestamps, the list shows `overdue`, and a daily
   WARN lists ids. A person must act on it; nothing is sent automatically.
10. *Why a Java migration?* SQL cannot encrypt, the key lives in the application. It is a recorded exception to the SQL-first
    rule (ADR-0001), registered as a Spring bean and tested against a real MySQL.

11. *Why are the Ledger amounts not encrypted?* (D26) Because the Ledger rules need them in the database: the balance is
    updated and checked in SQL, a CHECK keeps it non-negative, and the audit replays the entries and compares the sum (Invariants
    3 and 4). Ciphertext cannot be added up or compared. What protects them instead: every query is scoped to the caller's
    Collection Center (another center gets 404, and a test shows the Ledger balance and the Farmer data answer the same way), TLS
    in transit once a host exists, and the encryption of the database storage below the application. I did NOT verify that last
    one. The SRS says "financial data" is encrypted with AES-256; I read that as the Farmer PII, bank details and proof files, and
    I recorded that reading as an assumption.
12. *What protects the database backups?* (D26) Nothing in this code. The PII and bank columns inside a backup are ciphertext, so a
    stolen backup without the keys does not reveal them, and the proof files are encrypted on the volume. But the Ledger amounts
    and ids in a backup are plain DECIMAL values. Whether the Azure VM disk encrypts the database storage and backups (the infrastructure layer provides no encryption at rest) is a fact I have
    not checked; the owner must read the provider's documentation before the pilot and record the answer
    (`docs/runbooks/transport-security.md`, section 8). Until then I do not claim it.
13. *Why is the Proof of Payment file reference not encrypted?* (D25) It is a random server-made name with no personal data; the
    file content is AES-256-GCM encrypted and the name is part of the authenticated data, so a file moved to another name does not
    decrypt. Encrypting the name would protect nothing and break the lookup. The file content, when decrypted, may still contain a
    Farmer's name or bank details, which is why erasure does not touch the files (TBD-33).
14. *How is the SMS cost tracked?* (PDPA.7) Only as an estimate: a rate setting (default 0.90, approximately) and a pure
    calculation. A person counts the rows of `sms_receipt` for a period with the runbook query, which is a lower bound because
    Inquiry-reply SMS are not stored there. Nothing is automated, and the real balance is checked in the textit.biz account.
15. *Do you need a DPO?* (PDPA.6) Not at solo-developer pilot scale (Constraint 5). A test shows there is no DPO or super
    administrator role or action. The size at which a DPO becomes required is not in the sources (TBD-10), so the requirement
    stays open.
16. *Is the SMS under 5 seconds?* (PDPA.8) I can only show that one attempt cannot take longer than the configured timeouts
    (connect plus read, 4.5 seconds, a test). I have not measured the real gateway, and no test does.

## 4. Known limits

- **TBD-33:** erasure versus retention is not decided; proof files, justification files and Inquiry text are not erased.
- **TBD-16:** no key rotation for any of the four keys; plaintext length rules for the account number are still open.
- **D24:** TLS, certificate renewal, redirects and database TLS are not verified (no host).
- **D26:** whether the VM disk, the database storage and the backups are encrypted at rest is not verified; the owner must check before the pilot.
- An issued Farmer Portal token stays valid until it expires (TBD-06); an Admin can still reply to an old Inquiry of an erased
  Farmer; the old number can be registered again as a new Farmer.
- No Farmer-facing route for requests, no identity-check procedure, no way to send the export automatically, no rate limit
  (TBD-19).
- The V21 migration reads all rows into memory (fine at pilot scale), and the ACCESS export is one unpaged document.
