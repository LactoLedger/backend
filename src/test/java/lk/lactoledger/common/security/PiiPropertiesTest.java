package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

/** Fail-fast rules for PII_ENCRYPTION_KEY and PII_BLIND_INDEX_KEY (ADR-0015 D10). The keys below are fake. */
class PiiPropertiesTest {

	private static final String GOOD_A = base64OfLength(32, 1);
	private static final String GOOD_B = base64OfLength(32, 2);

	private static String base64OfLength(int bytes, int fill) {
		byte[] raw = new byte[bytes];
		java.util.Arrays.fill(raw, (byte) fill);
		return Base64.getEncoder().encodeToString(raw);
	}

	private static String[] unusable() {
		return new String[] { null, "", "   ", "change-me", "not base64 !!", "SECRET-KEY-VALUE-@@",
				base64OfLength(16, 3), base64OfLength(31, 3), base64OfLength(33, 3), base64OfLength(64, 3) };
	}

	// Given a null, empty, blank, non-base64, too short and too long encryption key
	// When the properties are created
	// Then each fails fast, names PII_ENCRYPTION_KEY, and never echoes the key
	@Test
	void reqFuncPdpa4_givenUnusableEncryptionKeys_whenCreatingProperties_thenFailFastWithoutEchoingKey() {
		for (String key : unusable()) {
			assertThatThrownBy(() -> new PiiProperties(key, GOOD_B)).isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("PII_ENCRYPTION_KEY").satisfies(e -> {
						if (key != null && !key.isBlank()) {
							assertThat(e.getMessage()).doesNotContain(key);
						}
					});
		}
	}

	// Given the same bad values as the blind-index key
	// When the properties are created
	// Then each fails fast, names PII_BLIND_INDEX_KEY, and never echoes the key
	@Test
	void reqFuncPdpa4_givenUnusableBlindIndexKeys_whenCreatingProperties_thenFailFastWithoutEchoingKey() {
		for (String key : unusable()) {
			assertThatThrownBy(() -> new PiiProperties(GOOD_A, key)).isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("PII_BLIND_INDEX_KEY").satisfies(e -> {
						if (key != null && !key.isBlank()) {
							assertThat(e.getMessage()).doesNotContain(key);
						}
					});
		}
	}

	// Given two valid keys that are equal
	// When the properties are created
	// Then it fails fast: the two keys must differ, and the message does not echo the key
	@Test
	void reqFuncPdpa4_givenEqualKeys_whenCreatingProperties_thenFailFast() {
		assertThatThrownBy(() -> new PiiProperties(GOOD_A, GOOD_A)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("must differ").satisfies(e -> assertThat(e.getMessage()).doesNotContain(GOOD_A));
		// Spelled differently but decoding to the same bytes is the same key.
		assertThatThrownBy(() -> new PiiProperties(GOOD_A, "  " + GOOD_A + "  ")).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("must differ");
	}

	// Given two different base64 keys of exactly 32 bytes
	// When the properties are created and printed
	// Then they are accepted, expose the decoded bytes, and toString shows no key
	@Test
	void reqFuncPdpa4_givenTwoDifferentThirtyTwoByteKeys_whenCreatingProperties_thenAcceptedAndToStringRedacted() {
		PiiProperties properties = new PiiProperties(GOOD_A, GOOD_B);
		assertThat(properties.encryptionKeyBytes()).hasSize(32).containsOnly((byte) 1);
		assertThat(properties.blindIndexKeyBytes()).hasSize(32).containsOnly((byte) 2);
		assertThat(properties.toString()).doesNotContain(GOOD_A, GOOD_B).contains("redacted");
	}
}
