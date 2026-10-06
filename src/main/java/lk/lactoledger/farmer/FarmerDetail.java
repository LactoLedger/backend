package lk.lactoledger.farmer;

import java.time.LocalDateTime;

import lk.lactoledger.auth.PhoneType;

/**
 * The detail view of a Farmer. Never carries the account number (masked or not), the ledger balance or a credential
 * (ADR-0006 addendum 4). Never printed, because it carries personal data.
 */
public record FarmerDetail(String farmerId, String collectionCenterId, String mobileNumber, PhoneType phoneType,
		String contactDetails, boolean consentSignatureCaptured, LocalDateTime consentTimestamp,
		boolean registrationComplete, String bankName, String accountHolderName, boolean bankDisbursementEligible,
		boolean farmerPortalEligible) {

	@Override
	public String toString() {
		return "FarmerDetail";
	}
}
