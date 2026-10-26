package lk.lactoledger.farmer;

import java.time.LocalDateTime;

import lk.lactoledger.auth.PhoneType;

/**
 * A Farmer row without the ledger balance, bank details and Portal credentials: Component 2 does not read them here
 * (Invariant 3, REQ-FUNC-AUTH.1). Never printed, because it carries a mobile number.
 */
public record Farmer(String farmerId, String collectionCenterId, String mobileNumber, PhoneType phoneType,
		boolean consentSignatureCaptured, LocalDateTime consentTimestamp, LocalDateTime erasedAt) {

	/** A Farmer who has not been erased. */
	public Farmer(String farmerId, String collectionCenterId, String mobileNumber, PhoneType phoneType,
			boolean consentSignatureCaptured, LocalDateTime consentTimestamp) {
		this(farmerId, collectionCenterId, mobileNumber, phoneType, consentSignatureCaptured, consentTimestamp, null);
	}

	/** True after a Data Subject erasure request was fulfilled (ADR-0015 D3, D16). */
	public boolean erased() {
		return erasedAt != null;
	}

	/** Registration is complete only when the flag is set and the timestamp exists (ADR-0006 D6). */
	public boolean registrationComplete() {
		return consentSignatureCaptured && consentTimestamp != null;
	}

	@Override
	public String toString() {
		return "Farmer";
	}
}
