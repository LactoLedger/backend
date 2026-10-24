/**
 * The single Ledger-mutation module (SRS REQ-FUNC-LEDGER.5, REQ-NF-SAFE-2.1; knowledge_base.md section 6d).
 *
 * <p>Single-module rule (Invariant 3): every write to {@code farmer.ledger_balance} and every {@code ledger_entry} row
 * is made here and nowhere else, and all balance arithmetic lives in {@code LedgerArithmetic}. No other package may
 * mention those two names in code; {@code LedgerWriteGuardTest} and {@code LedgerPackageRulesTest} enforce it.
 *
 * <p>Lock-then-apply protocol (ADR-0007 L3): a caller first takes the Farmer's Ledger with
 * {@code LedgerService.lockLedger} ({@code SELECT ... FOR UPDATE} on the Farmer row), and only then inserts its own
 * rows (for example the Milk Intake Record, whose foreign key takes a shared lock on the same Farmer row), and finally
 * calls {@code applyIntakeIncrease} with the {@code LockedLedger} it received. Taking the exclusive lock first is what
 * keeps two concurrent Intakes for the same Farmer from deadlocking. Both steps require the caller's transaction
 * (propagation MANDATORY): the Intake record, the balance and the {@code ledger_entry} commit or roll back together.
 *
 * <p>Current state (ADR-0007, ADR-0008): the Intake increase ({@code applyIntakeIncrease}), the Disbursement decrease
 * ({@code applyDisbursementDecrease}, same protocol; the Disbursement row must already be CONFIRMED in the same
 * transaction), the lock-free creation-time pre-check ({@code wouldGoNegative}, a hint only) and the read-only
 * balance-replay audit ({@code replayBalance}, served by {@code LedgerAuditController}). A {@code LockedLedger} is
 * single-use: applying a change consumes it, because the balance it holds is stale afterwards. The Reversal
 * increase ({@code applyReversalIncrease}, ADR-0011) is the third authorized event: it restores exactly the original
 * Disbursement's amount once a Reversal Disbursement exists for a flagged one.
 */
package lk.lactoledger.ledger;
