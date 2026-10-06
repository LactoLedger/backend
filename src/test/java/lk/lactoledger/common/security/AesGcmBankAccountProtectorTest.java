package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

/** Plain JUnit: no Spring context, no database. All keys and numbers are fake. */
class AesGcmBankAccountProtectorTest {

	static final String KEY_A = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
	static final String KEY_B = Base64.getEncoder().encodeToString("fedcba9876543210fedcba9876543210".getBytes());
	private static final String FARMER = "6f1c0c9e-8c3e-4f0e-9d62-0f4f5d6f1a11";
	private static final String ACCOUNT = "1234567890123456";

	static AesGcmBankAccountProtector protector(String key) {
		return new AesGcmBankAccountProtector(new BankAccountProperties(key));
	}

	// Given a protector and an account number
	// When it is protected and revealed for the same Farmer
	// Then the original comes back, and the stored text starts with the version prefix and hides the number
	@Test
	void reqFuncFarmcc3_givenAccountNumber_whenProtectedAndRevealed_thenRoundTripWithVersionPrefix() {
		AesGcmBankAccountProtector protector = protector(KEY_A);
		String stored = protector.protect(FARMER, ACCOUNT);
		assertThat(stored).startsWith("v1:").doesNotContain(ACCOUNT);
		assertThat(protector.reveal(FARMER, stored)).isEqualTo(ACCOUNT);
	}

	// Given the same input twice
	// When protected
	// Then the outputs differ (random IV) and both reveal to the same number
	@Test
	void reqFuncFarmcc3_givenSameInputTwice_whenProtected_thenDifferentOutputs() {
		AesGcmBankAccountProtector protector = protector(KEY_A);
		String first = protector.protect(FARMER, ACCOUNT);
		String second = protector.protect(FARMER, ACCOUNT);
		assertThat(first).isNotEqualTo(second);
		assertThat(protector.reveal(FARMER, first)).isEqualTo(protector.reveal(FARMER, second));
	}

	// Given a stored value with one flipped byte, a value for another Farmer, a value under another key,
	//       and values with a missing, unknown or empty body
	// When revealed
	// Then each fails with the same generic IllegalStateException that holds no plaintext, key or stored value
	@Test
	void reqFuncFarmcc3_givenTamperedOrForeignValues_whenRevealed_thenGenericFailureWithoutSecrets() {
		AesGcmBankAccountProtector protector = protector(KEY_A);
		String stored = protector.protect(FARMER, ACCOUNT);
		byte[] raw = Base64.getDecoder().decode(stored.substring(3));
		raw[raw.length - 1] ^= 1;
		String tampered = "v1:" + Base64.getEncoder().encodeToString(raw);
		String[] bad = { tampered, stored.substring(0, stored.length() - 6), "v2:" + stored.substring(3),
				stored.substring(3), "", "v1:", "v1:@@@", "v1:AAAA" };

		assertThatThrownBy(() -> protector.reveal("another-farmer-id", stored)).isInstanceOf(IllegalStateException.class)
				.hasMessage("Stored bank account value cannot be read");
		assertThatThrownBy(() -> protector(KEY_B).reveal(FARMER, stored)).isInstanceOf(IllegalStateException.class)
				.hasMessage("Stored bank account value cannot be read");
		assertThatThrownBy(() -> protector.reveal(FARMER, null)).isInstanceOf(IllegalStateException.class);
		for (String value : bad) {
			assertThatThrownBy(() -> protector.reveal(FARMER, value)).isInstanceOf(IllegalStateException.class)
					.hasMessage("Stored bank account value cannot be read").hasNoCause()
					.satisfies(e -> assertThat(e.getMessage()).doesNotContain(ACCOUNT, KEY_A, stored));
		}
	}
}
