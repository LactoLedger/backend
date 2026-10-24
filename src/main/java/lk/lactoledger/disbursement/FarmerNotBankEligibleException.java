package lk.lactoledger.disbursement;

/**
 * A BANK Disbursement was requested for a Farmer with no bank account details on file (REQ-FUNC-DISB.2, Rule 5). Maps to
 * 400 with this fixed message.
 */
public class FarmerNotBankEligibleException extends RuntimeException {

	public static final String MESSAGE = "Farmer is not eligible for Bank Disbursement";

	public FarmerNotBankEligibleException() {
		super(MESSAGE);
	}
}
