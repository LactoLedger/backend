package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** Property tests (jqwik) for the bank account protector. All values are fake. */
class AesGcmBankAccountProtectorPropertyTest {

	private final AesGcmBankAccountProtector protector = AesGcmBankAccountProtectorTest
			.protector(AesGcmBankAccountProtectorTest.KEY_A);

	@Provide
	Arbitrary<String> plaintext() {
		return Arbitraries.strings().alpha().numeric().withChars(' ', '-', '/').ofMinLength(1).ofMaxLength(50);
	}

	@Provide
	Arbitrary<String> farmerId() {
		return Arbitraries.create(() -> UUID.randomUUID().toString());
	}

	// Given any plaintext of 1 to 50 characters and any UUID Farmer id
	// When protected and revealed
	// Then the original comes back
	@Property(tries = 300)
	void reqFuncFarmcc3_givenAnyPlaintextAndFarmerId_whenProtectedAndRevealed_thenRoundTrip(
			@ForAll("plaintext") String plain, @ForAll("farmerId") String farmerId) {
		assertThat(protector.reveal(farmerId, protector.protect(farmerId, plain))).isEqualTo(plain);
	}

	// Given any plaintext of 8 or more characters
	// When protected
	// Then the stored value never contains it
	@Property(tries = 300)
	void reqFuncFarmcc3_givenAnyLongPlaintext_whenProtected_thenStoredValueNeverContainsIt(
			@ForAll("plaintext") String plain, @ForAll("farmerId") String farmerId) {
		String padded = plain + "12345678";
		assertThat(protector.protect(farmerId, padded)).doesNotContain(padded);
	}

	// Given any plaintext and two different Farmer ids
	// When the value is revealed for the other Farmer
	// Then it always fails (the Farmer id is associated data)
	@Property(tries = 200)
	void reqFuncFarmcc3_givenAnyValueAndOtherFarmer_whenRevealed_thenAlwaysFails(@ForAll("plaintext") String plain,
			@ForAll("farmerId") String farmerId, @ForAll("farmerId") String otherId) {
		String stored = protector.protect(farmerId, plain);
		assertThatThrownBy(() -> protector.reveal(otherId, stored)).isInstanceOf(IllegalStateException.class);
	}
}
