# ADR-0013: Cadence setter, real-container test and stateful properties (SRS §3.6, Appendix B.2, D)

- **Status:** **Accepted — D1 to D7 below. TBD-32 is new and open in SRS Appendix G; TBD-03, TBD-07, TBD-28, TBD-29, TBD-30 and TBD-31 stay open. Closes the Stage 5 gaps of Component 6.**
- **Date:** 2026-10-25
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- REQ-FUNC-DISB.11 asks for a cadence per Collection Center. The column and the read were built in Stage 2 (ADR-0010), but no
  endpoint changed it, so the requirement could not be shown through the API (TBD-28, point 2).
- Every Proof of Payment and Reversal test so far runs on MockMvc. MockMvc has no servlet container, so the multipart ceiling in
  `ProofStorageConfig` and the `MaxUploadSizeExceededException` mapping in `GlobalExceptionHandler` had never been exercised.
- Invariants 4, 5, 7 and 8 were checked by example and by single-action properties, not over arbitrary orderings of actions.

## Decisions

**D1. The setter.** `PUT /api/v1/collection-centers/{collectionCenterId}/disbursement-frequency`, body
`{"disbursementFrequency":"WEEKLY"|"MONTHLY"}`, answers 200 with the `CollectionCenter` record. It is Admin-only through a new
`AdminOnlyActions.SET_DISBURSEMENT_FREQUENCY`, an ASSUMPTION under TBD-07 like the other Disbursement entries. The path id must
be the caller's own center; another or unknown id is 404 "Resource not found" (indistinguishable, as in `createStaffAccount`).
A missing, null or unknown value, or a malformed body, is 400 "Invalid request". The check order is: role, own center (404),
value present (400), update. The `DisbursementFrequency` enum stays in the `collectioncenter` package.

**D2. One scoped UPDATE.** The repository runs one statement that sets only `disbursement_frequency` where `collection_center_id`
is the scope's center; zero rows is `ResourceNotFoundException`. No name, region or other column is read into or written by it.
The `CollectionCenter` record gains `disbursementFrequency`, so create, list and get all carry it. A center created through the
API shows the default `MONTHLY`.

**D3. History is not rewritten.** Changing the cadence never alters an existing Disbursement: each keeps its own
`frequency_context`. Only a NEW Disbursement must match the new cadence (400 otherwise). This is the behavior that already
followed from `requireConfiguredCadence`; a test now shows it.

**D4. No audit trail of the change.** Nobody can later tell when a center's cadence changed or who changed it. `updated_at` on
`collection_center` moves, and that is all. The SRS asks for no such trail; if the cooperative needs one, it needs a table and a
migration, and that is a later decision. Recorded here so it is not mistaken for an oversight.

**D5. A separate real-container test class.** The new tests start the application with `webEnvironment = RANDOM_PORT`, log in
over HTTP and send hand-built `multipart/form-data` bodies with the JDK `HttpClient`. They sit beside the MockMvc tests and
leave them untouched, because MockMvc is faster and still the right tool for most cases. The shared container and properties are
extracted from `AbstractMySqlIntegrationTest`; the MockMvc base keeps its behavior. What only the real container can show:
the container's size ceiling (configured maximum plus 64 KiB), the mapping of `MaxUploadSizeExceededException` to the Proof of
Payment text (TBD-30 point 5), the real multipart parser's handling of file names and missing parts, and the 415 for a
non-multipart content type. Committed data is cleaned after each test and stored files are deleted.

**D6. A stateful property over action orderings.** `DisbursementLifecycleStatefulPropertyTest` is a jqwik `@Property` using
`ActionSequence`. It drives the REAL `DisbursementService`, `DisbursementStatus` and `ProofFileValidator` with in-memory doubles
for the repository, the Ledger, the storage, the collaborators and `TransactionOperations` (a pass-through). After every action it
checks INV-04 (balance never negative), INV-05 (the balance moves only for an Intake, a successful upload by exactly the amount,
or a successful reversal by exactly the original amount), INV-07 (one decrease entry per Disbursement, one increase entry per
Reversal, one Reversal per original, a Reversal row never flagged or reversed, and the balance after a reversal equals the
balance before the original's decrease plus the net of unrelated events) and INV-08 (core fields never change, no row
disappears). It runs without Spring and without Docker, and is part of the PIT target tests.
What the doubles DO model: the contract of `lockLedger`, `applyDisbursementDecrease`, `applyReversalIncrease` and
`wouldGoNegative`, including that a decrease is refused when the balance is too low and that an entry exists once per
Disbursement; plain `BigDecimal` arithmetic (test code only). What they DO NOT model: SQL, row locks, real transactions and their
rollback, concurrent callers, file encryption and the filesystem, and the cadence check beyond the one answer the double gives. The
property proves the service's use of the Ledger contract, not the SQL; the integration and concurrency tests cover the SQL. If
the double and the real Ledger ever disagree on the contract, this property gives false comfort, which is why the contract
sentences above are copied from the Ledger's own documentation.

**D7. TBD-32: no double-submission protection (finding, documentation only).** `POST /api/v1/disbursements` has no idempotency
key and no duplicate check: two identical requests create two INITIATED Disbursements, and both can be confirmed if the balance
allows (the Invariant 4 check still stops an overdraft). Intakes have a client idempotency key (REQ-NF-RELY-5.2); Disbursements
do not. Options for a later decision: an `Idempotency-Key` header, or refusing a duplicate (same Farmer, method, amount and date
while INITIATED). Neither is built here. Recorded as TBD-32 in SRS Appendix G.

## Consequences

- REQ-FUNC-DISB.11 can be shown end to end through the API, and the Appendix D diagrams now match Appendix B and the code.
- The real-container test needs Docker like the other MySQL tests; the stateful property does not.
- A cadence change is silent (D4) and a double POST creates two Disbursements (D7). Both are open decisions, not defects of the
  code as specified.
