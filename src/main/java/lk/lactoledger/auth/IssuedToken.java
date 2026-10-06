package lk.lactoledger.auth;

import java.time.Instant;

/** A signed token and the exact expiry that is inside it (whole seconds). */
public record IssuedToken(String value, Instant expiresAt) {

	/** Never prints the token. */
	@Override
	public String toString() {
		return "IssuedToken[expiresAt=" + expiresAt + "]";
	}
}
