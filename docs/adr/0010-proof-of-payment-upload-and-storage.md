# ADR-0010: Proof of Payment upload, encrypted storage and the confirmation transition (SRS §3.6, Appendix B.6, C.3)

- **Status:** **Accepted — D1 to D11 below. TBD-29 is new and open in SRS Appendix G; TBD-07 stays open (D9 records the assumption). Flag, Reversal, correction and history are NOT built (Stages 3 and 4).**
- **Date:** 2026-10-24
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- Stage 1 created Disbursements in `INITIATED` status (REQ-FUNC-DISB.1, .2, .11). Stage 2 adds the Proof of Payment upload
  (REQ-FUNC-DISB.3), the lifecycle `INITIATED → PROOF_UPLOADED → CONFIRMED` (DISB.4) and the one Ledger decrease on
  that confirmation (DISB.5, INV-05, REQ-FUNC-LEDGER.3 from the caller side).
- Proof files are financial data and must be encrypted at rest (REQ-NF-SEC-3.1). Confirmation touches the Disbursement row
  and the Ledger together, so it must be one transaction (REQ-NF-RELY-5.5).
- No migration is needed: `proof_of_payment_file_ref VARCHAR(255)` exists since V4.
- ADR-0008 D2 is the contract between this module and the Ledger; it is followed, not changed.

## Decisions

**D1. The file type is decided from the content.** Accepted: PDF (`%PDF-`), JPEG (`FF D8 FF`) and PNG (`89 50 4E 47 0D 0A
1A 0A`). The client `Content-Type` and the file name are never trusted, and the client file name is never stored or used.
Detection is a table of signatures, not an if/else chain. No library (no Tika). A signature proves only the first bytes,
not that the file is well formed or harmless (see D11).

**D2. Size limit and one error text.** The maximum comes from `PROOF_MAX_BYTES` (default 5 242 880, a placeholder, TBD-29).
A missing part, an empty file, an unknown type and an oversize file all give `400 "A valid Proof of Payment file (PDF or
image) is required"`: the client learns nothing about which rule failed. Spring's multipart ceiling is set above the
configured maximum so our validator is the authoritative limit; if Spring rejects first, `MaxUploadSizeExceededException`
maps to the same 400 and text. The validator reads at most `max + 1` bytes.

**D3. A key of its own and a file format.** `PROOF_ENCRYPTION_KEY` (base64 of exactly 32 bytes) is separate from the bank
account key, so one leak does not open both and each can be rotated alone. Startup fails when it is missing or invalid, and
no message contains the key. File format: `0x01` (version byte) `|| iv(12) || ciphertext || tag(16)`, AES-256-GCM, a random
IV per file, the reference as associated data (a file renamed to another reference does not decrypt). The version byte
leaves room to change the scheme. Key rotation is not built.

**D4. A storage interface, a local encrypted volume.** `ProofStorage` has `save(type, bytes)` returning an opaque
`<uuid>.<ext>`, `read(reference)` and `deleteQuietly(reference)`. `EncryptedFileProofStorage` writes
`<PROOF_STORAGE_DIR>/<reference>.enc` to a temporary name and then moves it atomically, rejects any resolved path outside
the base directory (normalize and `startsWith`) even though names are server made, and sets owner-only permissions where the
OS supports them. The reference is what `proof_of_payment_file_ref` holds: never a path, never a client name. Object storage
(Spaces) is deferred to the infrastructure epic and replaces only this class. `deleteQuietly` never throws and never logs
the reference.

**D5. Operation order and file compensation.** `DisbursementService.uploadProofOfPayment` is not `@Transactional`: file IO
stays outside the database transaction. Order: (1) find the Disbursement in scope or 404; (2) state check with
`DisbursementStatus.canTransitionTo(PROOF_UPLOADED)` or 409; (3) validate the upload or 400, so nothing is written before it
passes; (4) save the encrypted file; (5) one transaction: `lockLedger` first (ADR-0008 D2, ADR-0007 L3), re-read the row
(the authoritative amount, Farmer and status), `moveToProofUploaded`, `moveToConfirmed`, then `applyDisbursementDecrease`
exactly once; (6) if step 5 throws anything, `deleteQuietly` the file and rethrow. 404 and 409 therefore come before any
file work, and an invalid upload never touches the Ledger.

**D6. Compare-and-set status updates.** `moveToProofUploaded` and `moveToConfirmed` are `UPDATE ... WHERE status = <expected>`
with the Farmer's center in the statement; 0 rows means someone else moved the row or it is out of scope, and the service
answers 409. They change only `status` and `proof_of_payment_file_ref`, never `farmer_id`, `amount`, `method` or
`disbursement_date` (INV-08); a text-scan test enforces this. `PROOF_UPLOADED` is never visible outside the transaction:
both moves happen under the Ledger lock, so the transition map is used in the code path but the intermediate state is not
observable. Stage 3 extends the allowed columns for the dispute fields.

**D7. The authoritative balance check is at confirmation.** The creation-time check (ADR-0008 D4) is a hint. Two open
Disbursements can each pass it; the second to confirm gets `409 "Disbursement amount exceeds available Ledger balance"`,
the transaction rolls back, the row stays `INITIATED` and the file is deleted.

**D8. `javax.crypto` allow-list.** `EncryptedFileProofStorage` is added by hand to `BankAccountAccessArchTest.CRYPTO_USERS`.
This is the one deliberate change to that test. Inside the Disbursement package, a rule allows `javax.crypto` only there,
and only `DisbursementService` may use `ProofStorage`.

**D9. Admin-only, 404 across centers.** `AdminOnlyActions.CONFIRM_DISBURSEMENT`, an assumption under TBD-07 like
`CREATE_DISBURSEMENT`. A Disbursement of another center, or a missing one, is `404 "Resource not found"` (ADR-0005 G5).

**D10. The response.** `200` with the same `DisbursementResponse`, status `CONFIRMED`. The SRS wording "reflecting the
decreased balance" is read as the status change; the balance is not added to the body (assumption). The file reference is
never returned.

**D11. Orphans, and Disbursements that cannot be confirmed.** Accepted and recorded in TBD-29:
- If the process dies between saving the file and the commit or the compensating delete, an orphan file stays on disk.
  No sweeper exists. There is no malware scan.
- An `INITIATED` Disbursement that can never be confirmed (for example the balance is too low) has no cancel path: Stage 1
  has no cancel endpoint and this stage adds none. It stays `INITIATED` forever and is not harmful to the Ledger (INV-05).

## Consequences

- The Ledger changes in exactly one place per Disbursement: `applyDisbursementDecrease` after both status moves, in one
  transaction with the lock held. Concurrent uploads for one Disbursement: one wins, the others get 409.
- A rejected or failed upload leaves no file, no ledger entry and the row `INITIATED`.
- `LedgerPackageRulesTest`'s rule that the Disbursement package does not depend on `LedgerRepository` is no longer vacuous.
- No download endpoint exists, so a stored file can be read only through `ProofStorage.read` (tests, later stages).
- New environment variables: `PROOF_STORAGE_DIR`, `PROOF_ENCRYPTION_KEY`, `PROOF_MAX_BYTES` (optional).

## Open and deferred

- **TBD-29** (limits, no scan, local volume, no download, orphans, no cancel).
- **Operations:** see the runbook [docs/runbooks/proof-storage.md](../runbooks/proof-storage.md). Erasure versus retention is TBD-33.
- **Key rotation** for `PROOF_ENCRYPTION_KEY` (as TBD-16 for the bank key).
- **Object storage (Spaces)** and a download endpoint.
- **TBD-07:** which Disbursement actions are Admin-only.
- **Commit outcome unknown:** if the commit succeeds but the database connection fails before the client sees the result, the service sees an exception and deletes the stored file although the row now points at it. The reference would then dangle. The window is small and no reconciliation exists; the same risk applies to the Reversal justification file (ADR-0011).
- **Stage 3:** flag/dispute and Reversal (ADR-0011); **Stage 4:** history.
