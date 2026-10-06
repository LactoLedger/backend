package lk.lactoledger.farmer;

import lk.lactoledger.auth.PhoneType;

/**
 * Body of POST /api/v1/farmers. No bean validation: the mobile number rule has its own message (REQ-FUNC-FARMCC.7),
 * so the service checks it. The Collection Center is never part of the request (ADR-0006 D1).
 */
public record RegisterFarmerRequest(String mobileNumber, PhoneType phoneType, String contactDetails) {

	@Override
	public String toString() {
		return "RegisterFarmerRequest";
	}
}
