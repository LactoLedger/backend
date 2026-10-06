package lk.lactoledger.farmer;

import lk.lactoledger.auth.PhoneType;

/** A validated, trimmed registration. {@code contactDetails} may be null. The Collection Center comes from the scope. */
public record NewFarmer(String mobileNumber, PhoneType phoneType, String contactDetails) {

	@Override
	public String toString() {
		return "NewFarmer";
	}
}
