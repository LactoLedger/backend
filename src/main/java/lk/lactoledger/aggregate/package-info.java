/**
 * Aggregate, read-only reports for Aggregator Management (REQ-FUNC-AUTH.4, Invariant 9, ADR-0016): volume, quality and
 * payout figures grouped by Collection Center. Nothing here returns or joins out a Farmer, Intake, Ledger or
 * Disbursement record. GET routes only.
 */
package lk.lactoledger.aggregate;
