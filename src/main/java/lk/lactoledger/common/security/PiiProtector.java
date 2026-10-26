package lk.lactoledger.common.security;

/**
 * Encrypts and decrypts Farmer PII text at rest, today the registered mobile number (ADR-0015 D1). The stored text is
 * bound to the Farmer it belongs to, so a value copied onto another Farmer's row cannot be read. Same scheme as
 * {@link BankAccountProtector}, with a key of its own.
 */
public interface PiiProtector {

	/** @return the text to store; different on every call, even for the same input */
	String protect(String farmerId, String plaintext);

	/**
	 * Decrypts a stored value.
	 *
	 * @throws IllegalStateException when the value is not a protected value of this Farmer or has been altered; the
	 *         message never contains the plaintext, the key or the stored value
	 */
	String reveal(String farmerId, String stored);
}
