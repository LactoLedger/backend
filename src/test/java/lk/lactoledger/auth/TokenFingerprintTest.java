package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TokenFingerprintTest {

	// Given the standard SHA-256 test vector "abc"
	// When fingerprinted
	// Then the lowercase hex digest matches (REQ-FUNC-AUTH.2: session_token holds a fingerprint)
	@Test
	void reqFuncAuth2_givenKnownVector_whenFingerprinted_thenExpectedLowercaseHex() {
		assertThat(TokenFingerprint.sha256Hex("abc"))
				.isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
		assertThat(TokenFingerprint.sha256Hex(""))
				.isEqualTo("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
	}

	// Given two different tokens
	// When fingerprinted
	// Then each is 64 lowercase hex characters, they differ, and the same token always gives the same value
	@Test
	void reqFuncAuth2_givenDifferentTokens_whenFingerprinted_thenSixtyFourHexAndDifferent() {
		String a = TokenFingerprint.sha256Hex("token-a");
		String b = TokenFingerprint.sha256Hex("token-b");
		assertThat(a).hasSize(64).matches("[0-9a-f]{64}");
		assertThat(b).hasSize(64).isNotEqualTo(a);
		assertThat(TokenFingerprint.sha256Hex("token-a")).isEqualTo(a);
	}
}
