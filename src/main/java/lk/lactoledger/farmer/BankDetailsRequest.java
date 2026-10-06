package lk.lactoledger.farmer;

/** Body of PUT /api/v1/farmers/{farmerId}/bank-details. No bean validation: the service rejects blanks. */
public record BankDetailsRequest(String bankName, String accountNumber, String accountHolderName) {

	/** Prints only the class name, so the account number can never reach a log. */
	@Override
	public String toString() {
		return "BankDetailsRequest";
	}
}
