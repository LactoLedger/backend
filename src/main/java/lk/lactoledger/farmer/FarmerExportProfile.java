package lk.lactoledger.farmer;

import java.time.LocalDateTime;

import lk.lactoledger.auth.PhoneType;

/**
 * The profile part of the ACCESS export (ADR-0015 D6, D14). The bank account number is only its last four characters
 * (null when there is no number or it is too short to show any); after an erasure the personal fields are null and
 * {@code erasedAt} is set. Never printed, because it carries personal data.
 */
public record FarmerExportProfile(String farmerId, String mobileNumber, PhoneType phoneType, String contactDetails,
		LocalDateTime consentTimestamp, String bankName, String accountHolderName, String bankAccountLastFour,
		LocalDateTime erasedAt) {

	@Override
	public String toString() {
		return "FarmerExportProfile";
	}
}
