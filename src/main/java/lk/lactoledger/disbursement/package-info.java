/**
 * Component 6: the Disbursement lifecycle (SRS REQ-FUNC-DISB.1 to .11; ADR-0010, ADR-0011, ADR-0012).
 *
 * <p>All rules and their order live in {@code DisbursementService}; the controller is thin and {@code DisbursementRepository}
 * is the only writer of the table.
 * <ul>
 * <li><b>Create</b> ({@code createDisbursement}): one transaction, in this order: shape, the center's cadence
 * ({@code CollectionCenterService}), bank eligibility for BANK ({@code FarmerCCService}), the Invariant 4 pre-check
 * ({@code LedgerService.wouldGoNegative}), insert as INITIATED. It never locks or changes the Ledger.</li>
 * <li><b>Idempotent create</b> ({@code DisbursementCreation}): the route claims a required Idempotency-Key in the same
 * transaction as the insert; a retry returns the record's current state (ADR-0022, TBD-32).</li>
 * <li><b>Confirm</b> ({@code uploadProofOfPayment}): validate and store the Proof of Payment encrypted
 * ({@code ProofFileValidator}, {@code ProofStorage}), then one transaction: lock the Ledger first, move INITIATED to
 * PROOF_UPLOADED to CONFIRMED, apply the one decrease. The only place a Disbursement lowers the balance.</li>
 * <li><b>Flag</b> ({@code flagDisbursement}): CONFIRMED to DISPUTED with a reason; no Ledger call, no core field changes.</li>
 * <li><b>Reversal</b> ({@code createReversal}): for a DISPUTED/FLAGGED original, store the justification file, then one
 * transaction: lock the Ledger first, insert the Reversal row (copied from the original in SQL), apply the one
 * REVERSAL_INCREASE. At most one per original. Self-approved (TBD-03 open).</li>
 * <li><b>Correction</b> ({@code createCorrectingDisbursement}): Rule 7 item 3; delegates to create and has no route.</li>
 * <li><b>History</b> ({@code history}): read-only audit chain: original, Reversal, subsequent Disbursements.</li>
 * <li><b>Read</b> ({@code list}, {@code get}): read-only list and detail of the center's Disbursements as
 * {@code DisbursementView}, newest first, for Staff and Admin (TBD-39, TBD-07); no file reference is exposed.</li>
 * </ul>
 * {@code DisbursementStatus} holds the lifecycle's transition table. The Ledger is reached only through
 * {@code LedgerService}; nothing here calls {@code LedgerRepository} or {@code notification}.
 */
package lk.lactoledger.disbursement;
