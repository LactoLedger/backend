package lk.lactoledger.ledger;

/**
 * A Disbursement amount is greater than the Farmer's Ledger balance (Invariant 4, REQ-FUNC-LEDGER.4). Maps to 409 with
 * this fixed message, which echoes no amount or balance.
 */
public class InsufficientLedgerBalanceException extends RuntimeException {

	public static final String MESSAGE = "Disbursement amount exceeds available Ledger balance";

	public InsufficientLedgerBalanceException() {
		super(MESSAGE);
	}
}
