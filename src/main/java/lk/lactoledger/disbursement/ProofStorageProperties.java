package lk.lactoledger.disbursement;

import java.util.Base64;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Proof of Payment storage settings (ADR-0010 D2 to D4). Fails fast at startup; the messages never contain the key.
 * The key is separate from the bank account key. {@code maxBytes} is a placeholder (TBD-29).
 */
@ConfigurationProperties("lactoledger.proof")
public record ProofStorageProperties(String storageDir, String encryptionKey,
		@DefaultValue("5242880") long maxBytes) {

	/** AES-256. */
	public static final int KEY_BYTES = 32;
	/** Keeps the read bound (maxBytes + 1) inside an int. */
	public static final long MAX_ALLOWED_BYTES = Integer.MAX_VALUE - 8L;

	private static final String DIR_NAME = "lactoledger.proof.storage-dir (PROOF_STORAGE_DIR)";
	private static final String KEY_NAME = "lactoledger.proof.encryption-key (PROOF_ENCRYPTION_KEY)";
	private static final String MAX_NAME = "lactoledger.proof.max-bytes (PROOF_MAX_BYTES)";

	public ProofStorageProperties {
		if (storageDir == null || storageDir.isBlank()) {
			throw new IllegalStateException(DIR_NAME + " must be set");
		}
		requireKey(encryptionKey);
		if (maxBytes <= 0 || maxBytes > MAX_ALLOWED_BYTES) {
			throw new IllegalStateException(MAX_NAME + " must be greater than 0 and at most " + MAX_ALLOWED_BYTES);
		}
	}

	private static void requireKey(String encryptionKey) {
		if (encryptionKey == null || encryptionKey.isBlank()) {
			throw new IllegalStateException(KEY_NAME + " must be set");
		}
		byte[] decoded;
		try {
			decoded = Base64.getDecoder().decode(encryptionKey.strip());
		}
		catch (IllegalArgumentException e) {
			throw new IllegalStateException(KEY_NAME + " must be valid base64");
		}
		if (decoded.length != KEY_BYTES) {
			throw new IllegalStateException(KEY_NAME + " must decode to exactly " + KEY_BYTES + " bytes");
		}
	}

	/** A fresh copy of the decoded key. */
	byte[] keyBytes() {
		return Base64.getDecoder().decode(encryptionKey.strip());
	}

	/** Never prints the key. */
	@Override
	public String toString() {
		return "ProofStorageProperties[storageDir=<redacted>, encryptionKey=<redacted>, maxBytes=" + maxBytes + "]";
	}
}
