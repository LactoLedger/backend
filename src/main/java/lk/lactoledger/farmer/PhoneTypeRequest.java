package lk.lactoledger.farmer;

import lk.lactoledger.auth.PhoneType;

/** Body of PATCH /api/v1/farmers/{farmerId}/phone-type. */
public record PhoneTypeRequest(PhoneType phoneType) {

	@Override
	public String toString() {
		return "PhoneTypeRequest";
	}
}
