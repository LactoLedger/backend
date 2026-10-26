package lk.lactoledger.common.security;

/**
 * The blind index of a mobile number (ADR-0015 D1): a deterministic, keyed value that lets the database find or
 * reject a number without holding it in plaintext.
 */
public interface MobileNumberIndex {

	/** @return 64 lowercase hex characters, equal for every spelling that {@link MobileNumberNormalizer} treats as the same */
	String hash(String mobileNumber);
}
