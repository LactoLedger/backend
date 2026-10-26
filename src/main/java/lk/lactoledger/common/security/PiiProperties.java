package lk.lactoledger.common.security;

import java.util.Arrays;
import java.util.Base64;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Keys for Farmer PII at rest (ADR-0015 D1, D10): the AES-256 key that encrypts the mobile number and the key of the
 * HMAC blind index. Each is base64 of exactly 32 bytes, there are no defaults, and the two must differ. Fails fast at
 * startup; the messages never contain a key. Key rotation is open (TBD-16).
 */
@ConfigurationProperties("lactoledger.pii")
public record PiiProperties(String encryptionKey, String blindIndexKey) {

	/** AES-256, and the same size for the HMAC key. */
	public static final int KEY_BYTES = 32;

	private static final String ENCRYPTION_NAME = "lactoledger.pii.encryption-key (PII_ENCRYPTION_KEY)";
	private static final String BLIND_INDEX_NAME = "lactoledger.pii.blind-index-key (PII_BLIND_INDEX_KEY)";

	public PiiProperties {
		byte[] encryption = decode(encryptionKey, ENCRYPTION_NAME);
		byte[] blindIndex = decode(blindIndexKey, BLIND_INDEX_NAME);
		if (Arrays.equals(encryption, blindIndex)) {
			throw new IllegalStateException(ENCRYPTION_NAME + " and " + BLIND_INDEX_NAME + " must differ");
		}
	}

	private static byte[] decode(String value, String name) {
		if (value == null || value.isBlank()) {
			throw new IllegalStateException(name + " must be set");
		}
		byte[] decoded;
		try {
			decoded = Base64.getDecoder().decode(value.strip());
		}
		catch (IllegalArgumentException e) {
			throw new IllegalStateException(name + " must be valid base64");
		}
		if (decoded.length != KEY_BYTES) {
			throw new IllegalStateException(name + " must decode to exactly " + KEY_BYTES + " bytes");
		}
		return decoded;
	}

	/** A fresh copy of the decoded encryption key. */
	byte[] encryptionKeyBytes() {
		return Base64.getDecoder().decode(encryptionKey.strip());
	}

	/** A fresh copy of the decoded blind-index key. */
	byte[] blindIndexKeyBytes() {
		return Base64.getDecoder().decode(blindIndexKey.strip());
	}

	/** Never prints a key. */
	@Override
	public String toString() {
		return "PiiProperties[encryptionKey=<redacted>, blindIndexKey=<redacted>]";
	}
}
