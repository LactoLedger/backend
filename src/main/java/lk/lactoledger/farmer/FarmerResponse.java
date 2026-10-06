package lk.lactoledger.farmer;

import java.time.LocalDateTime;

import lk.lactoledger.auth.PhoneType;

/** The API view of a Farmer. No ledger balance, bank details or credentials (ADR-0006 D3, Invariant 3). */
public record FarmerResponse(String farmerId, String collectionCenterId, String mobileNumber, PhoneType phoneType,
		boolean consentSignatureCaptured, LocalDateTime consentTimestamp, boolean registrationComplete) {

	static FarmerResponse from(Farmer farmer) {
		return new FarmerResponse(farmer.farmerId(), farmer.collectionCenterId(), farmer.mobileNumber(),
				farmer.phoneType(), farmer.consentSignatureCaptured(), farmer.consentTimestamp(),
				farmer.registrationComplete());
	}

	@Override
	public String toString() {
		return "FarmerResponse";
	}
}
