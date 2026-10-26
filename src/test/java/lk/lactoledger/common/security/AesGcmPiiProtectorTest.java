package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

/** Plain JUnit: no Spring context, no database. All keys and numbers are fake (ADR-0015 D1, D12). */
class AesGcmPiiProtectorTest {

	static final String KEY_A = Base64.getEncoder().encodeToString("0123456789ABCDEFGHIJKLMNOPQRSTUV".getBytes());
	static final String KEY_B = Base64.getEncoder().encodeToString("VUTSRQPONMLKJIHGFEDCBA9876543210".getBytes());
	static final String KEY_C = Base64.getEncoder().encodeToString("abcdefghijklmnopqrstuvwxyz012345".getBytes());
	private static final String FARMER = "6f1c0c9e-8c3e-4f0e-9d62-0f4f5d6f1a11";
	private static final String NUMBER = "0771234567";

	static AesGcmPiiProtector protector(String encryptionKey) {
		return new AesGcmPiiProtector(new PiiProperties(encryptionKey, KEY_C));
	}

	// Given a protector and a mobile number
	// When it is protected and revealed for the same Farmer
	// Then the original comes back, and the stored text starts with the version prefix and hides the number
	@Test
	void reqFuncPdpa4_givenMobileNumber_whenProtectedAndRevealed_thenRoundTripWithVersionPrefix() {
		AesGcmPiiProtector protector = protector(KEY_A);
		String stored = protector.protect(FARMER, NUMBER);
		assertThat(stored).startsWith("v1:").doesNotContain(NUMBER);
		assertThat(protector.reveal(FARMER, stored)).isEqualTo(NUMBER);
	}

	// Given the same input twice
	// When protected
	// Then the outputs differ (random IV) and both reveal to the same number
	@Test
	void reqFuncPdpa4_givenSameInputTwice_whenProtected_thenDifferentOutputs() {
		AesGcmPiiProtector protector = protector(KEY_A);
		String first = protector.protect(FARMER, NUMBER);
		String second = protector.protect(FARMER, NUMBER);
		assertThat(first).isNotEqualTo(second);
		assertThat(protector.reveal(FARMER, first)).isEqualTo(protector.reveal(FARMER, second)).isEqualTo(NUMBER);
	}

	// Given a stored value with one flipped bit, a value for another Farmer, a value under another key, and values
	//       with a missing, unknown or empty body
	// When revealed
	// Then each fails with the same generic IllegalStateException that holds no plaintext, key or stored value
	@Test
	void reqFuncPdpa4_givenTamperedOrForeignValues_whenRevealed_thenGenericFailureWithoutSecrets() {
		AesGcmPiiProtector protector = protector(KEY_A);
		String stored = protector.protect(FARMER, NUMBER);
		byte[] raw = Base64.getDecoder().decode(stored.substring(3));
		raw[raw.length - 1] ^= 1;
		String flippedTag = "v1:" + Base64.getEncoder().encodeToString(raw);
		raw = Base64.getDecoder().decode(stored.substring(3));
		raw[13] ^= 1;
		String flippedBody = "v1:" + Base64.getEncoder().encodeToString(raw);
		String[] bad = { flippedTag, flippedBody, stored.substring(0, stored.length() - 6), "v2:" + stored.substring(3),
				stored.substring(3), "", "v1:", "v1:@@@", "v1:AAAA" };

		assertThatThrownBy(() -> protector.reveal("another-farmer-id", stored)).isInstanceOf(IllegalStateException.class)
				.hasMessage("Stored PII value cannot be read");
		assertThatThrownBy(() -> protector(KEY_B).reveal(FARMER, stored)).isInstanceOf(IllegalStateException.class)
				.hasMessage("Stored PII value cannot be read");
		for (String value : bad) {
			assertThatThrownBy(() -> protector.reveal(FARMER, value)).isInstanceOf(IllegalStateException.class)
					.hasMessage("Stored PII value cannot be read").hasNoCause().satisfies(e -> {
						assertThat(e.getMessage()).doesNotContain(NUMBER, KEY_A, stored);
					});
		}
		assertThatThrownBy(() -> protector.reveal(FARMER, null)).isInstanceOf(IllegalStateException.class)
				.hasMessage("Stored PII value cannot be read");
	}

	// Given a plaintext in the legacy, unprotected form
	// When it is revealed
	// Then it fails: a value without the prefix is never silently accepted as plaintext
	@Test
	void reqFuncPdpa4_givenValueWithoutPrefix_whenRevealed_thenFails() {
		assertThatThrownBy(() -> protector(KEY_A).reveal(FARMER, NUMBER)).isInstanceOf(IllegalStateException.class);
	}

	// Given null inputs
	// When protecting
	// Then a NullPointerException, not a stored "null"
	@Test
	void reqFuncPdpa4_givenNullInputs_whenProtecting_thenNullPointerException() {
		AesGcmPiiProtector protector = protector(KEY_A);
		assertThatThrownBy(() -> protector.protect(null, NUMBER)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> protector.protect(FARMER, null)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> protector.reveal(null, "v1:AAAA")).isInstanceOf(NullPointerException.class);
	}

	// Given a protected value
	// When it is shaped like the documented form
	// Then it is "v1:" + base64(12-byte IV + ciphertext + 16-byte tag), so VARCHAR(255) holds a 20-character number
	@Test
	void reqFuncPdpa4_givenProtectedNumber_whenInspected_thenIvCiphertextTagLayoutAndFitsColumn() {
		String stored = protector(KEY_A).protect(FARMER, "0".repeat(20));
		byte[] raw = Base64.getDecoder().decode(stored.substring(3));
		assertThat(raw).hasSize(12 + 20 + 16);
		assertThat(stored.length()).isLessThanOrEqualTo(255);
	}
}
