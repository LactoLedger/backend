package lk.lactoledger.disbursement;

/**
 * The original is not DISPUTED/FLAGGED, so no Reversal can be created for it (REQ-FUNC-DISB.7, Rule 7 item 2). Maps to 400 with this fixed message.
 */
public class DisbursementNotFlaggedException extends RuntimeException {

	public static final String MESSAGE = "Disbursement must be flagged before a Reversal can be created";

	public DisbursementNotFlaggedException() {
		super(MESSAGE);
	}
}
