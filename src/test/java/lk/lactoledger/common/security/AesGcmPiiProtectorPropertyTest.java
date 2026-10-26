package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** Property tests (jqwik) for the PII protector (ADR-0015 D12). All values are fake. */
class AesGcmPiiProtectorPropertyTest {

	private final AesGcmPiiProtector protector = AesGcmPiiProtectorTest.protector(AesGcmPiiProtectorTest.KEY_A);

	/**
	 * Arbitrary Unicode text, empty included. Strings with an unpaired surrogate are left out: UTF-8 cannot represent
	 * them, so no text-to-bytes scheme could round trip them (a mobile number never has one).
	 */
	@Provide
	Arbitrary<String> anyText() {
		return Arbitraries.strings().all().ofMinLength(0).ofMaxLength(60).filter(
				s -> new String(s.getBytes(java.nio.charset.StandardCharsets.UTF_8),
						java.nio.charset.StandardCharsets.UTF_8).equals(s));
	}

	@Provide
	Arbitrary<String> farmerId() {
		return Arbitraries.create(() -> UUID.randomUUID().toString());
	}

	// Given any string, Unicode and empty included, and any UUID Farmer id
	// When protected and revealed
	// Then the original comes back
	@Property(tries = 400)
	void reqFuncPdpa4_givenAnyString_whenProtectedAndRevealed_thenRoundTrip(@ForAll("anyText") String plain,
			@ForAll("farmerId") String farmerId) {
		assertThat(protector.reveal(farmerId, protector.protect(farmerId, plain))).isEqualTo(plain);
	}

	// Given any string
	// When protected twice for the same Farmer
	// Then the two stored values differ
	@Property(tries = 200)
	void reqFuncPdpa4_givenAnyString_whenProtectedTwice_thenStoredValuesDiffer(@ForAll("anyText") String plain,
			@ForAll("farmerId") String farmerId) {
		assertThat(protector.protect(farmerId, plain)).isNotEqualTo(protector.protect(farmerId, plain));
	}

	// Given any value and a different Farmer id
	// When revealed for the other Farmer
	// Then it always fails (the Farmer id is associated data)
	@Property(tries = 200)
	void reqFuncPdpa4_givenAnyValueAndOtherFarmer_whenRevealed_thenAlwaysFails(@ForAll("anyText") String plain,
			@ForAll("farmerId") String farmerId, @ForAll("farmerId") String otherId) {
		String stored = protector.protect(farmerId, plain);
		assertThatThrownBy(() -> protector.reveal(otherId, stored)).isInstanceOf(IllegalStateException.class);
	}

	// Given any stored value and any single flipped bit
	// When revealed
	// Then it always fails
	@Property(tries = 300)
	void reqFuncPdpa4_givenAnyFlippedBit_whenRevealed_thenAlwaysFails(@ForAll("anyText") String plain,
			@ForAll("farmerId") String farmerId, @ForAll @net.jqwik.api.constraints.IntRange(min = 0, max = 7) int bit,
			@ForAll @net.jqwik.api.constraints.IntRange(min = 0, max = 1000) int position) {
		String stored = protector.protect(farmerId, plain);
		byte[] raw = java.util.Base64.getDecoder().decode(stored.substring(3));
		raw[position % raw.length] ^= (byte) (1 << bit);
		String altered = "v1:" + java.util.Base64.getEncoder().encodeToString(raw);
		assertThatThrownBy(() -> protector.reveal(farmerId, altered)).isInstanceOf(IllegalStateException.class);
	}
}
