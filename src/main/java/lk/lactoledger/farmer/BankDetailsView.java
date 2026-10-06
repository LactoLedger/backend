package lk.lactoledger.farmer;

/**
 * Bank details as the API shows them: the account number is masked, never the full number or the ciphertext
 * (ADR-0006 D3 addendum). Never printed, so nothing here can reach a log.
 */
public record BankDetailsView(String farmerId, String bankName, String maskedAccountNumber,
		String accountHolderName, boolean bankDisbursementEligible) {

	@Override
	public String toString() {
		return "BankDetailsView";
	}
}
