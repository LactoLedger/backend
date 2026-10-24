package lk.lactoledger.disbursement;

/**
 * The original already has a Reversal; at most one is allowed (INV-07, ADR-0011 D5). Maps to 409 with this fixed message.
 */
public class DisbursementAlreadyReversedException extends RuntimeException {

	public static final String MESSAGE = "Disbursement has already been reversed";

	public DisbursementAlreadyReversedException() {
		super(MESSAGE);
	}
}
