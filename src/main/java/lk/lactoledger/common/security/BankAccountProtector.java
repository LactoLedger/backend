package lk.lactoledger.common.security;

/**
 * The only place bank account numbers are encrypted or decrypted (ADR-0006 D3, TBD-16 still open). The stored text
 * is bound to the Farmer it belongs to, so a value copied onto another Farmer's row cannot be read.
 */
public interface BankAccountProtector {

	/** @return the text to store as the Farmer's bank account number; different on every call, even for the same input */
	String protect(String farmerId, String plaintext);

	/**
	 * Decrypts a stored value. No production caller exists yet: the Disbursement module (Epic 8) will use it to pay out.
	 *
	 * @throws IllegalStateException when the value is not a protected value of this Farmer or has been altered; the
	 *         message never contains the plaintext, the key or the stored value
	 */
	String reveal(String farmerId, String stored);
}
