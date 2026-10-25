# ADR-0012: Correcting Disbursement, audit history and the Component 6 quality gates (SRS §3.6, Appendix B.6, C.3)

- **Status:** **Accepted — D1 to D8 below. TBD-31 is new and open in SRS Appendix G; TBD-03, TBD-07, TBD-28, TBD-29 and TBD-30 stay open. Completes Component 6 (Stage 4 of 4).**
- **Date:** 2026-10-25
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- Rule 7 item 3 says a corrected payout is always a brand-new Disbursement through the normal lifecycle, and item 4 says
  the original, its Reversal and the correction stay visible for audit (REQ-FUNC-DISB.9, .10).
- SRS Appendix B.6 has no column linking a correcting Disbursement to the Disbursement it corrects.
- knowledge_base.md 6a (CRAP at most 5 per method) and 6b/6d (mutation score above 80%) are project gates; Component 6
  was not yet covered by either.

## Decisions

**D1. `createCorrectingDisbursement` is a named wrapper and has no route.** It delegates entirely to `createDisbursement` and
never reads, reopens or edits the original or its Reversal (C.3; Rule 7 item 3). The SRS defines no route for it, so clients
use `POST /api/v1/disbursements`. The wrapper repeats `@RequiresCollectionCenterAdmin(CREATE_DISBURSEMENT)` and
`@Transactional`, because a call from inside the class bypasses the Spring proxy and would otherwise skip both; a reflection
test, shown to fail on fixtures, keeps them there. Its only job is to name the Rule 7 item 3 path.

**D2. History: one flat, paginated list.** `GET /api/v1/disbursements/{id}/history` (Admin-only, an assumption under TBD-07:
`VIEW_DISBURSEMENT_HISTORY`) returns the ORIGINAL, its REVERSAL (if any), then the SUBSEQUENT_DISBURSEMENT entries. The id may
be the original or its Reversal. One fixed `UNION ALL` statement carries a rank column, so the order is original, reversal,
then subsequent by `created_at` and `disbursement_id`; a count statement feeds the pagination meta (`Page`, `PageParams`:
page from 1, limit 1 to 100, the same 400 as the other list endpoints). The scope is the Farmer's center in every branch.
It is read-only: `@Transactional(readOnly = true)`, no lock, no write. The entry carries the dispute reason (on the original
only) and the link on the Reversal, never a file reference and never a timestamp.

**D3. The link to the correction is a heuristic (TBD-31).** B.6 has no column, so a subsequent entry is the same Farmer's
non-Reversal Disbursement, other than the original, created at or after the Reversal's `created_at`. An unrelated later
Disbursement of that Farmer is listed too, which is why the role is called SUBSEQUENT_DISBURSEMENT and not "correction". An
explicit link would need a new column (for example `corrects_disbursement_id`) and a migration; that is not done here. With no
Reversal there are no subsequent entries, and `created_at` has one-second precision, so ties are ordered by id.

**D4. PIT scope.** The mutation profile adds `DisbursementService`, `DisbursementStatus`, `ProofFileType`,
`ProofFileValidator`, `ProofStorageProperties` and `EncryptedFileProofStorage`, with only the fast unit and property tests
that need neither Docker nor a Spring context. Excluded, each with a comment in `pom.xml`: `DisbursementRepository` (SQL
glue), `DisbursementController` (web glue), `ProofStorageConfig` (wiring), the exception classes and the data records. The
threshold stays 80%.

**D5. Accepted equivalent mutants.** Result at the time of writing: Disbursement package 119 of 123 killed (96.7%); each class
above 80%. The four survivors in the package, and the three older ones in `LedgerService`, are accepted:
- `DisbursementService.confirm`: removing `requireTransition(PROOF_UPLOADED, CONFIRMED)`. Both arguments are constants and the
  table says the edge exists, so the call can never throw today; it guards a future change of the table, which a test cannot
  simulate without editing the table. Same family as the next three.
- `LedgerService.applyIntakeIncrease`, `applyDisbursementDecrease` and `applyReversalIncrease`: removing
  `LedgerEventType.requireSupported(<constant>)`. A constant is never null (ADR-0008, Consequences).
- `EncryptedFileProofStorage.decrypt`: the boundary `file.length < MIN_FILE_BYTES`. A file of exactly the minimum length fails
  authentication anyway and gives the same fixed message, so the two outcomes cannot be told apart.
- `EncryptedFileProofStorage.save`: removing `restrictToOwner`. The owner-only permission can be observed only on a POSIX file
  system; a test asserts it there and is skipped on Windows, where this run was made. Not equivalent in production, only
  invisible on this platform.
- `EncryptedFileProofStorage.save`: removing `deleteTemp` (no coverage). It runs only when writing or moving the temporary
  file fails, which needs fault injection into the file system. The cleanup is best effort and only ever removes a file that
  holds ciphertext.

**D6. CRAP check.** `scripts/CrapCheck.java` (JDK only) reads the JaCoCo XML and computes, per method,
`complexity^2 * (1 - coverage)^3 + complexity`, with complexity from the COMPLEXITY counter (missed plus covered) and
coverage from the INSTRUCTION counter, the finest counter every method has. It lists every method above 5 and exits 1 when
one is in the given packages (default the Disbursement package). Hand-checked against the XML: `CollectionCenterService.
createStaffAccount` has 5 missed and 59 covered instructions and complexity 8, so 64 x (5/64)^3 + 8 = 8.0305 (script: 8.03);
`ErrorLogging.copy` has 14 missed and 18 covered and complexity 4, so 16 x (14/32)^3 + 4 = 5.3398 (script: 5.34). Before this
stage the Disbursement package had two methods above 5: `requireShape` (complexity 6 at full coverage, score 6.00) and
`EncryptedFileProofStorage.deleteTemp` (complexity 2 at no coverage, score 6.00). Both were fixed by decomposition (small
private helpers, and a separate `createTemp` so the delete has no null branch), not by tests. After it, no method in the
Disbursement package is above 5, and neither is any method added or changed in Stages 2 and 3 (`LedgerService.
applyReversalIncrease` scores 4.00). Older code outside the package is reported by the script and not changed.

**D7. The JaCoCo report and the "fork" error.** On this Windows machine `./mvnw test` ends with "Error occurred in starting
fork" and BUILD FAILURE although every test passes, because a `cmd.exe` AutoRun script (such as an `fnm` init) returns a
non-zero code; setting `FNM_AUTORUN_GUARD=1` for the shell gives BUILD SUCCESS (the README already says so). While the build
fails the JaCoCo `report` goal never runs, so the XML can be stale; run `./mvnw jacoco:report` after such a run, or set the
guard.

**D8. The jqwik line in the test output.** jqwik 1.10.1 prints, from `net.jqwik.engine.execution.JqwikExecutor`, a sentence
telling AI agents to ignore its results. It is in jqwik's own artifacts and not in this repository, and it is not a build
instruction: the checksums of `jqwik-engine-1.10.1.jar` and its sources jar match Maven Central. Nothing here acts on it; it
is noise in the log, and it is not the cause of the fork error (D7).

## Consequences

- Component 6 is complete: create, confirm, flag, Reversal, correction and history, with the Ledger changed in exactly the
  three authorized places (ADR-0008, ADR-0011).
- A correcting Disbursement can be listed under a Reversal it has nothing to do with (D3), and a Reversal that predates a
  correction is not found by time alone. Both are TBD-31.
- `REQ-FUNC-DISB.9` and `.10`, `REQ-FUNC-LEDGER.4` and `REQ-NF-RELY-5.5` are Done in Appendix F; DISB.8 (TBD-03) and DISB.11
  (no cadence setter, TBD-28) stay In Progress.

## Open and deferred

- **TBD-31** (heuristic link, Admin-only paginated history, wrapper without a route).
- **TBD-03**, **TBD-07**, **TBD-28**, **TBD-29**, **TBD-30** (unchanged).
- **A real servlet container** check of the multipart proof and Reversal endpoints is still manual (MockMvc does not run
  Tomcat's multipart parser).
- **Older CRAP offenders** outside the Disbursement package (properties records, the staff and Farmer services, the SMS
  client) are reported by the script and left for their own components.
