package lk.lactoledger.common.security;

import java.util.Base64;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Bank account encryption settings (ADR-0006 D3). Fails fast at startup; the messages never contain the key.
 * TBD-16 (SRS Appendix G): key rotation is open.
 */
@ConfigurationProperties("lactoledger.bank-account")
public record BankAccountProperties(String encryptionKey) {

	/** AES-256. */
	public static final int KEY_BYTES = 32;

	private static final String NAME = "lactoledger.bank-account.encryption-key (BANK_ACCOUNT_ENCRYPTION_KEY)";

	public BankAccountProperties {
		if (encryptionKey == null || encryptionKey.isBlank()) {
			throw new IllegalStateException(NAME + " must be set");
		}
		byte[] decoded;
		try {
			decoded = Base64.getDecoder().decode(encryptionKey.strip());
		}
		catch (IllegalArgumentException e) {
			throw new IllegalStateException(NAME + " must be valid base64");
		}
		if (decoded.length != KEY_BYTES) {
			throw new IllegalStateException(NAME + " must decode to exactly " + KEY_BYTES + " bytes");
		}
	}

	/** A fresh copy of the decoded key. */
	byte[] keyBytes() {
		return Base64.getDecoder().decode(encryptionKey.strip());
	}

	/** Never prints the key. */
	@Override
	public String toString() {
		return "BankAccountProperties[encryptionKey=<redacted>]";
	}
}
