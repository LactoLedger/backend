/**
 * Component 6: the Disbursement lifecycle (SRS REQ-FUNC-DISB.1 to .11). Stage 1 only creates a Disbursement in
 * {@code INITIATED} status: {@code DisbursementController} (thin) calls {@code DisbursementService.createDisbursement},
 * one transaction, in this order: shape, the center's cadence ({@code CollectionCenterService}), bank eligibility for
 * BANK ({@code FarmerCCService}), the Invariant 4 pre-check ({@code LedgerService.wouldGoNegative}), insert
 * ({@code DisbursementRepository}). Nothing here locks or changes the Ledger: only a later stage may, on confirmation.
 * {@code DisbursementStatus} holds the lifecycle's transition table.
 */
package lk.lactoledger.disbursement;
