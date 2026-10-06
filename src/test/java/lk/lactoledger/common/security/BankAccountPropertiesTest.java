package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

/** Fail-fast rules for BANK_ACCOUNT_ENCRYPTION_KEY (ADR-0006 D3). The keys below are fake. */
class BankAccountPropertiesTest {

	private static String base64OfLength(int bytes) {
		return Base64.getEncoder().encodeToString(new byte[bytes]);
	}

	// Given a null, empty, blank, non-base64, too short and too long key
	// When the properties are created
	// Then each fails fast and the message never contains the key
	@Test
	void reqFuncFarmcc3_givenUnusableKeys_whenCreatingProperties_thenFailFastWithoutEchoingKey() {
		String[] bad = { null, "", "   ", "change-me", "not base64 !!", "SECRET-KEY-VALUE-@@", base64OfLength(16),
				base64OfLength(31), base64OfLength(33), base64OfLength(64) };
		for (String key : bad) {
			assertThatThrownBy(() -> new BankAccountProperties(key)).isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("BANK_ACCOUNT_ENCRYPTION_KEY").satisfies(e -> {
						if (key != null && !key.isBlank()) {
							assertThat(e.getMessage()).doesNotContain(key);
						}
					});
		}
	}

	// Given a base64 key of exactly 32 bytes
	// When the properties are created and printed
	// Then they are accepted, expose the decoded bytes, and toString shows no key
	@Test
	void reqFuncFarmcc3_givenThirtyTwoByteKey_whenCreatingProperties_thenAcceptedAndToStringRedacted() {
		String key = base64OfLength(32);
		BankAccountProperties properties = new BankAccountProperties(key);
		assertThat(properties.keyBytes()).hasSize(32);
		assertThat(properties.toString()).doesNotContain(key).contains("redacted");
	}
}
