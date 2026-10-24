package lk.lactoledger.disbursement;

/**
 * The Disbursement is not CONFIRMED (or is a Reversal row), so it cannot be flagged (REQ-FUNC-DISB.6, Rule 7 item 1). Maps to 409 with this fixed message.
 */
public class DisbursementNotFlaggableException extends RuntimeException {

	public static final String MESSAGE = "Only a CONFIRMED Disbursement may be flagged for reversal";

	public DisbursementNotFlaggableException() {
		super(MESSAGE);
	}
}
