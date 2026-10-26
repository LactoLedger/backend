# ADR-0011: Flag, Reversal and the Reversal's Ledger effect (SRS §3.6, Appendix B.5, B.6, C.3)

- **Status:** **Accepted — D1 to D10 below. Resolves ADR-0008 D6. TBD-03 stays open in SRS Appendix G (D9); TBD-30 is new and open. CreateCorrectingDisbursement and the history endpoint are NOT built (Stage 4).**
- **Date:** 2026-10-25
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- Rule 7 corrects a mistaken `CONFIRMED` Disbursement without editing it: it is flagged, then a **Reversal Disbursement**
  restores the balance by exactly the original amount (REQ-FUNC-DISB.6, .7; INV-07, INV-08).
- ADR-0008 D6 left the Reversal's Ledger effect open: SRS C.3 modelled it as a `DISBURSEMENT_DECREASE` with the original
  (positive) amount, which contradicts the sign rule of B.5 and Invariant 2 ("only an Intake raises the balance").
- Stage 2 (ADR-0010) built the confirmation. The Reversal row is created already `CONFIRMED`, on its own justification
  file, so no second upload step exists for it.

## Decisions

**D1. A third Ledger event, `REVERSAL_INCREASE` (owner decision, option B).** `ledger_entry.event_type` gains the value
(V15). The entry's `amount` is positive and equal to the original's amount, `source_intake_id` is `NULL` and
`source_disbursement_id` is the **Reversal's** id. `DISBURSEMENT_DECREASE` entries stay negative. Invariant 2 and
REQ-FUNC-LEDGER.2, .3 and .6 are extended in the documents to name the Reversal as the third authorized event (an
increase by exactly the original amount, Rule 7 item 2). **Option A** (keep `DISBURSEMENT_DECREASE` and store a positive
amount) was rejected: one event type would then carry both signs, B.5's sign rule would depend on the row's contents,
and every reader of the history (the replay audit, the shape checks) would need to look at the source row to tell a
decrease from an increase. No SMS is sent for a Reversal (Invariant 3 concerns Intakes only).

**D2. The increase lives in the Ledger module.** `LedgerService.applyReversalIncrease(LockedLedger, reversalId, amount)`
has the same shape as `applyDisbursementDecrease` (lock-then-apply, MANDATORY transaction, one consumed lock) and uses
`LedgerArithmetic.increase`, so there is still one place for balance arithmetic. Its insert is a guard: it inserts only
when the Reversal row is the Farmer's, `CONFIRMED`, a Reversal of exactly that amount; its original is the same
Farmer's, of the same amount and `DISPUTED`/`FLAGGED`; and a `DISBURSEMENT_DECREASE` entry for that original exists (a
Reversal can only invert a real decrease). Anything else inserts 0 rows and fails with a fixed `IllegalStateException`.
The increase never needs a balance, so a Farmer at 0.00 can be reversed.

**D3. Flag is a compare-and-set and touches no Ledger.** `markDisputed` is `UPDATE ... SET status = 'DISPUTED',
dispute_reason = :reason WHERE status = 'CONFIRMED' AND reversal_of_disbursement_id IS NULL AND <Farmer in scope>`. The
service checks the transition map first (`canTransitionTo(DISPUTED)`), refuses a Reversal row, and answers 409 when the
update matches no row. No core field changes (INV-08) and the row is never deleted. Only `DISPUTED` is written;
`FLAGGED` stays in the enum and the map and is accepted wherever a flagged status is read.
*Amended by ADR-0015 D28 (2026-10-27): the flag now takes the Farmer row lock (`FarmerCCService.lockFarmer`) before the update, so the Farmer row is always locked before a Disbursement row. It still makes no Ledger call and changes no balance.*

**D4. A Reversal cannot be flagged.** A Reversal row is itself the correction; flagging it would allow a chain of
Reversals of Reversals and an increase that is later "decreased" again without a Disbursement behind it. The flag update
therefore requires `reversal_of_disbursement_id IS NULL`.

**D5. At most one Reversal per original: three layers.** (1) The creation transaction takes the Ledger lock first, then
re-reads the original and checks that no Reversal exists (`findReversalOf`), answering 409. (2) The decrease-existence
guard of D2 and the single lock serialize concurrent attempts for one Farmer. (3) The unique `idx_disbursement_reversal`
(V14) is the backstop: a `DuplicateKeyException` is mapped to the same 409 text.

**D6. One INSERT copies the original.** The Reversal row is created by one `INSERT ... SELECT` from the original, joined to
the Farmer for the scope and requiring `DISPUTED`/`FLAGGED`. `farmer_id`, `method`, `amount` and `frequency_context` come
from the original row in SQL, never from client input. The date is today (`Clock`), `initiating_staff_id` is the approving
caller, `status` is `CONFIRMED`, `proof_of_payment_file_ref` is `NULL` and `reversal_justification_file_ref` is the stored
reference. The Reversal's `reason` is required and validated (not blank, at most 500 characters) but **not stored**: B.6
has no column for it and the original's `dispute_reason` is the record.

**D7. Order and file compensation (as ADR-0010 D5).** `createReversal` is not `@Transactional` itself. Order: find the
original (404); status `DISPUTED`/`FLAGGED` or 400; reason or 400; validate the justification with `ProofFileValidator`
(failure becomes the justification text, 400); save the encrypted file; then one transaction: `lockLedger` first,
re-read the original (still flagged, else 400), existence check (409), `insertReversal == 1`,
`applyReversalIncrease`. Any failure after the file was saved deletes it and rethrows. The commit-outcome-unknown risk
recorded in ADR-0010 applies to this file too.

**D8. INV-08 guard extension.** `DisbursementImmutabilityGuardTest` now allows an `UPDATE` to set only `status`,
`proof_of_payment_file_ref` and `dispute_reason`. No `UPDATE` may set `farmer_id`, `amount`, `method`,
`disbursement_date`, `frequency_context`, `initiating_staff_id` or any `reversal_*` column; reversal columns appear only in
`INSERT` statements; there is still no `DELETE`.

**D9. TBD-03 stays open; self-approval is the adopted interpretation.** The caller who approves a Reversal may be the
same Admin who flagged the original or created it, and is not checked against `initiating_staff_id`. The code carries a
fixed comment at that point, and a text-scan test keeps it from being removed without a documentation decision. If a
distinct approver is required later, Invariant 8's state machine gains a state and this step gains a check.

**D10. Authorization and errors.** Both endpoints are Collection Center Admin only, an assumption under TBD-07
(`FLAG_DISBURSEMENT`, `REVERSE_DISBURSEMENT`). A Disbursement of another center, or an unknown id, is `404 "Resource not
found"` (ADR-0005 G5). The error texts are in SRS §4.3.4; the Reversal's check order is 404, state (400), reason (400),
justification (400), then the transaction (409 for a second Reversal). The container ceiling is set above the configured
maximum (ADR-0010 D2), so our validator normally rejects an oversize file first with the justification text. If the
container rejects it first, the global handler answers with the Proof of Payment text instead (owner decision; TBD-30),
because the handler cannot tell which endpoint the request was for.

## Consequences

- The Ledger now has three authorized events. The replay audit (ADR-0008 D7) needs no change: it sums signed amounts.
- A flagged Disbursement that is never reversed stays `DISPUTED`; its decrease remains in the history. A Reversal can be
  created only after a flag, only once, and its effect is exactly the original amount (INV-07).
- Every existing reader that assumed two event types (shape checks in tests, the enum in V5) was updated; V15 is
  forward-only and its rollback is safe only while no row uses the new value.
- The mutation gate (MSI > 80%) covers the new `LedgerService` method through unit tests.

## Open and deferred

- **TBD-03** (self-approved Reversal) and **TBD-30** (the Stage 3 assumptions).
- **CreateCorrectingDisbursement** and the **history endpoint** (Stage 4), and PIT for the disbursement package.
- **Reversal reason** is not persisted; if an audit needs it, B.6 needs a column and a migration.
- **Cancelling** an INITIATED Disbursement that can never be confirmed (TBD-29).
