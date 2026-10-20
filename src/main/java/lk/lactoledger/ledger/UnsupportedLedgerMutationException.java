package lk.lactoledger.ledger;

/**
 * A Ledger mutation whose event is neither an Intake creation nor a Disbursement CONFIRMED (Invariant 2,
 * REQ-FUNC-LEDGER.6). Maps to 403 with this fixed message.
 */
public class UnsupportedLedgerMutationException extends RuntimeException {

	public static final String MESSAGE = "Unauthorized ledger mutation event";

	public UnsupportedLedgerMutationException() {
		super(MESSAGE);
	}
}
