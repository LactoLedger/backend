package lk.lactoledger.disbursement;

/**
 * The Reversal justification file is missing, empty, oversize or not PDF/JPEG/PNG by content (REQ-FUNC-DISB.7). Maps to 400 with this fixed message.
 */
public class InvalidJustificationException extends RuntimeException {

	public static final String MESSAGE = "A Proof of Payment / justification file is required for a Reversal";

	public InvalidJustificationException() {
		super(MESSAGE);
	}
}
