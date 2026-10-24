package lk.lactoledger.disbursement;

/**
 * The Disbursement is not in INITIATED status, so it cannot take a Proof of Payment (REQ-FUNC-DISB.4): already
 * confirmed, disputed, or moved by a concurrent upload. Maps to 409 with this fixed message.
 */
public class DisbursementNotAwaitingProofException extends RuntimeException {

	public static final String MESSAGE = "Disbursement is not in a state that accepts Proof of Payment";

	public DisbursementNotAwaitingProofException() {
		super(MESSAGE);
	}
}
