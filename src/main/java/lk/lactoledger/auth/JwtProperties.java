package lk.lactoledger.auth;

import java.nio.charset.StandardCharsets;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * JWT settings. Fails fast at startup; the messages never contain the secret.
 * TBD-06 (SRS Appendix G): the expiry value is a placeholder until the project owner decides it.
 */
@ConfigurationProperties("lactoledger.jwt")
public record JwtProperties(String secret, int expiryMinutes) {

	/** HS256 needs a key at least as long as the 256-bit hash output (RFC 7518 §3.2). */
	public static final int MIN_SECRET_BYTES = 32;

	public JwtProperties {
		if (secret == null || secret.isBlank()) {
			throw new IllegalStateException("lactoledger.jwt.secret (JWT_SECRET) must be set");
		}
		if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
			throw new IllegalStateException(
					"lactoledger.jwt.secret (JWT_SECRET) must be at least " + MIN_SECRET_BYTES + " bytes long");
		}
		if (expiryMinutes <= 0) {
			throw new IllegalStateException("lactoledger.jwt.expiry-minutes (JWT_EXPIRY_MINUTES) must be positive");
		}
	}

	/** Never prints the secret. */
	@Override
	public String toString() {
		return "JwtProperties[secret=<redacted>, expiryMinutes=" + expiryMinutes + "]";
	}
}
