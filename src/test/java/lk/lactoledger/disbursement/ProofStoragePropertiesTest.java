package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

/**
 * Fail-fast rules of the Proof of Payment settings (ADR-0010 D2, D3). Keys here are fake. Traceability (SRS Appendix F):
 * TC-WB-DISB-03, TC-SEC-01.
 */
class ProofStoragePropertiesTest {

	private static final String KEY = Base64.getEncoder().encodeToString("fedcba9876543210fedcba9876543210".getBytes());
	private static final String SHORT_KEY = Base64.getEncoder().encodeToString("short-secret-key-value".getBytes());

	// Given a directory, a 32-byte key and a size
	// When the properties are built
	// Then they are accepted and expose a copy of the key bytes
	@Test
	void reqNfSec31_givenValidSettings_whenBuilt_thenAccepted() {
		ProofStorageProperties properties = new ProofStorageProperties("proofs", KEY, 5_242_880);

		assertThat(properties.keyBytes()).hasSize(32);
		assertThat(properties.maxBytes()).isEqualTo(5_242_880);
	}

	// Given a missing or blank directory
	// When built
	// Then startup fails with a message naming the variable
	@Test
	void reqNfSec31_givenMissingDirectory_whenBuilt_thenFailsFast() {
		assertThatThrownBy(() -> new ProofStorageProperties(null, KEY, 1)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("PROOF_STORAGE_DIR");
		assertThatThrownBy(() -> new ProofStorageProperties("  ", KEY, 1)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("PROOF_STORAGE_DIR");
	}

	// Given a missing, blank, non-base64 or wrong-length key
	// When built
	// Then startup fails, and the message never contains the key
	@Test
	void reqNfSec31_givenBadKey_whenBuilt_thenFailsFastWithoutEchoingTheKey() {
		for (String bad : new String[] { null, "", "   ", "not base64 !!", SHORT_KEY }) {
			assertThatThrownBy(() -> new ProofStorageProperties("proofs", bad, 1))
					.isInstanceOf(IllegalStateException.class).hasMessageContaining("PROOF_ENCRYPTION_KEY")
					.satisfies(e -> {
						if (bad != null && !bad.isBlank()) {
							assertThat(e.getMessage()).doesNotContain(bad);
						}
					});
		}
	}

	// Given a size of zero, negative, or too large to read into an int
	// When built
	// Then startup fails; 1 and the largest allowed size are accepted
	@Test
	void reqFuncDisb3_givenBadMaxBytes_whenBuilt_thenFailsFast() {
		for (long bad : new long[] { 0, -1, ProofStorageProperties.MAX_ALLOWED_BYTES + 1 }) {
			assertThatThrownBy(() -> new ProofStorageProperties("proofs", KEY, bad))
					.isInstanceOf(IllegalStateException.class).hasMessageContaining("PROOF_MAX_BYTES");
		}
		assertThat(new ProofStorageProperties("proofs", KEY, 1).maxBytes()).isEqualTo(1);
		assertThat(new ProofStorageProperties("proofs", KEY, ProofStorageProperties.MAX_ALLOWED_BYTES).maxBytes())
				.isEqualTo(ProofStorageProperties.MAX_ALLOWED_BYTES);
	}

	// Given valid properties
	// When printed
	// Then neither the key nor the directory appears
	@Test
	void reqNfSec31_givenProperties_whenPrinted_thenKeyAndDirectoryRedacted() {
		String text = new ProofStorageProperties("secret-dir", KEY, 10).toString();

		assertThat(text).doesNotContain(KEY).doesNotContain("secret-dir").contains("<redacted>");
	}
}
