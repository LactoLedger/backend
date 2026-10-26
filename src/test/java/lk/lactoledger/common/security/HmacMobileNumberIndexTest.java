package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

/** Plain JUnit. Fake keys and numbers (ADR-0015 D1, D11, D12). */
class HmacMobileNumberIndexTest {

	private static final String KEY_ENC = AesGcmPiiProtectorTest.KEY_A;
	private static final String KEY_A = AesGcmPiiProtectorTest.KEY_B;
	private static final String KEY_B = AesGcmPiiProtectorTest.KEY_C;

	private static HmacMobileNumberIndex index(String blindIndexKey) {
		return new HmacMobileNumberIndex(new PiiProperties(KEY_ENC, blindIndexKey));
	}

	// Given a number
	// When hashed twice
	// Then the same 64 lowercase hex characters come back
	@Test
	void reqFuncPdpa4_givenNumber_whenHashedTwice_thenDeterministicLowercaseHex() {
		HmacMobileNumberIndex index = index(KEY_A);
		String hash = index.hash("0712345678");
		assertThat(hash).matches("[0-9a-f]{64}").isEqualTo(index.hash("0712345678"));
	}

	// Given the four spellings of one number (D11 / rule A2)
	// When hashed
	// Then all four hashes are equal, also with spaces, hyphens and surrounding blanks
	@Test
	void reqFuncPdpa4_givenSpellingsOfOneNumber_whenHashed_thenEqual() {
		HmacMobileNumberIndex index = index(KEY_A);
		String expected = index.hash("0712345678");
		for (String spelling : new String[] { "+94712345678", "94712345678", "712345678", " 071 234-5678 ",
				"+94 71-234 5678" }) {
			assertThat(index.hash(spelling)).as(spelling).isEqualTo(expected);
		}
	}

	// Given different numbers, including two that are not recognised mobile numbers
	// When hashed
	// Then the hashes differ; an unrecognised number hashes its cleaned text
	@Test
	void reqFuncPdpa4_givenDifferentNumbers_whenHashed_thenDifferentHashes() {
		HmacMobileNumberIndex index = index(KEY_A);
		assertThat(index.hash("0712345678")).isNotEqualTo(index.hash("0712345679"));
		assertThat(index.hash("M-abc")).isNotEqualTo(index.hash("M-abd"));
		assertThat(index.hash("%99")).isNotEqualTo(index.hash("_88"));
		assertThat(index.hash(" M-abc ")).isEqualTo(index.hash("Mabc")).isEqualTo(index.hash("+M-abc"));
	}

	// Given the same number and a different blind-index key
	// When hashed
	// Then the hash differs: the index is keyed
	@Test
	void reqFuncPdpa4_givenOtherKey_whenHashed_thenDifferentHash() {
		assertThat(index(KEY_A).hash("0712345678")).isNotEqualTo(index(KEY_B).hash("0712345678"));
	}

	// Given the known HMAC-SHA256 of "94712345678" under an all-zero-free fixed key
	// When hashed
	// Then the value matches an independently computed HMAC (guards against a changed algorithm or input form)
	@Test
	void reqFuncPdpa4_givenFixedKey_whenHashed_thenMatchesIndependentHmac() throws Exception {
		javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
		mac.init(new javax.crypto.spec.SecretKeySpec(Base64.getDecoder().decode(KEY_A), "HmacSHA256"));
		String expected = java.util.HexFormat.of().formatHex(mac.doFinal("94712345678".getBytes()));
		assertThat(index(KEY_A).hash("0712345678")).isEqualTo(expected);
	}

	// Given a null number
	// When hashed
	// Then NullPointerException
	@Test
	void reqFuncPdpa4_givenNull_whenHashed_thenNullPointerException() {
		assertThatThrownBy(() -> index(KEY_A).hash(null)).isInstanceOf(NullPointerException.class);
	}
}
