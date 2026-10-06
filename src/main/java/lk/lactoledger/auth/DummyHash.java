package lk.lactoledger.auth;

import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * A BCrypt hash of a random value, made once at startup with the configured encoder. Login compares against it when
 * the identity is unknown or not eligible, purely so response time does not reveal which case occurred (ADR-0004, F6).
 * It never authenticates anyone.
 */
@Component
public class DummyHash {

	private final String value;

	public DummyHash(PasswordEncoder encoder) {
		this.value = encoder.encode("dummy-" + UUID.randomUUID());
	}

	String value() {
		return value;
	}
}
