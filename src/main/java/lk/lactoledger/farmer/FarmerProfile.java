package lk.lactoledger.farmer;

import java.time.LocalDateTime;

import lk.lactoledger.auth.PhoneType;

/**
 * A Farmer's own profile in the Farmer Portal (REQ-FUNC-PORTAL.3, ADR-0014 D4). No bank fields, Ledger balance,
 * credential, farmer id or Collection Center id. Never printed, because it carries personal data.
 */
public record FarmerProfile(String mobileNumber, PhoneType phoneType, String contactDetails,
		boolean consentSignatureCaptured, LocalDateTime consentTimestamp) {

	@Override
	public String toString() {
		return "FarmerProfile";
	}
}
