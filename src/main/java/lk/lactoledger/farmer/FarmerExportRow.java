package lk.lactoledger.farmer;

import java.time.LocalDateTime;

import lk.lactoledger.auth.PhoneType;

/**
 * The stored profile fields of one Farmer for the ACCESS export, with the account number still protected. Package-private:
 * only {@link FarmerExportReader} turns it into something that leaves the package. Never printed.
 */
record FarmerExportRow(String farmerId, String mobileNumber, PhoneType phoneType, String contactDetails,
		LocalDateTime consentTimestamp, String bankName, String protectedAccountNumber, String accountHolderName,
		LocalDateTime erasedAt) {

	@Override
	public String toString() {
		return "FarmerExportRow";
	}
}
