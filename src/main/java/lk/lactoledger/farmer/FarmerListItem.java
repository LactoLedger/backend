package lk.lactoledger.farmer;

import java.time.LocalDateTime;

import lk.lactoledger.auth.PhoneType;

/**
 * One row of the Farmer list (Appendix E.3). {@code createdAt} is nullable in the schema. Never printed, because it
 * carries a mobile number.
 */
public record FarmerListItem(String farmerId, String mobileNumber, PhoneType phoneType, boolean registrationComplete,
		boolean bankDisbursementEligible, LocalDateTime createdAt) {

	@Override
	public String toString() {
		return "FarmerListItem";
	}
}
