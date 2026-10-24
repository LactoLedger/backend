package lk.lactoledger.disbursement;

/**
 * The Proof of Payment part is missing, empty, too large or not a PDF, JPEG or PNG (REQ-FUNC-DISB.3, ADR-0010 D2).
 * One fixed text for all four, so the client learns nothing about which rule failed. Maps to 400.
 */
public class InvalidProofOfPaymentException extends RuntimeException {

	public static final String MESSAGE = "A valid Proof of Payment file (PDF or image) is required";

	public InvalidProofOfPaymentException() {
		super(MESSAGE);
	}
}
