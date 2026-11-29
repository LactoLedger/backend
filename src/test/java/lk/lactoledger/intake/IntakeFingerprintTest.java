package lk.lactoledger.intake;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.junit.jupiter.api.Test;

/**
 * The request hash behind an idempotency key (REQ-NF-RELY-5.2, ADR-0019 D2): equal VALUES give equal hashes whatever the
 * scale, and a change in any one of the five fields gives a different hash. Fake ids only. Traceability: TC-RELY-02.
 */
class IntakeFingerprintTest {

	private static BigDecimal d(String value) {
		return new BigDecimal(value);
	}

	private static IntakeRequest request(String farmer, String center, String volume, String lr, String fat) {
		return new IntakeRequest(farmer, center, d(volume), d(lr), d(fat));
	}

	private static final IntakeRequest BASE = request("farmer-1", "center-1", "10", "30", "4.0");

	// Given the same values written with different scales and an exponent
	// When hashed
	// Then the hash is the same, 64 lower-case hex characters
	@Test
	void reqNfRely52_givenSameValuesDifferentScale_whenHashed_thenEqual() {
		String hash = IntakeFingerprint.of(BASE);

		assertThat(hash).matches("[0-9a-f]{64}");
		assertThat(IntakeFingerprint.of(request("farmer-1", "center-1", "10.00", "30.00", "4"))).isEqualTo(hash);
		assertThat(IntakeFingerprint.of(request("farmer-1", "center-1", "1E+1", "3E+1", "4.000"))).isEqualTo(hash);
		assertThat(IntakeFingerprint.of(request("farmer-1", "center-1", "0010", "030", "04.0"))).isEqualTo(hash);
	}

	// Given a change in exactly one field
	// When hashed
	// Then the hash differs from the base (each field counts, including a tiny decimal change)
	@Test
	void reqNfRely52_givenOneFieldChanged_whenHashed_thenDifferent() {
		String hash = IntakeFingerprint.of(BASE);

		assertThat(IntakeFingerprint.of(request("farmer-2", "center-1", "10", "30", "4.0"))).isNotEqualTo(hash);
		assertThat(IntakeFingerprint.of(request("farmer-1", "center-2", "10", "30", "4.0"))).isNotEqualTo(hash);
		assertThat(IntakeFingerprint.of(request("farmer-1", "center-1", "10.01", "30", "4.0"))).isNotEqualTo(hash);
		assertThat(IntakeFingerprint.of(request("farmer-1", "center-1", "10", "30.01", "4.0"))).isNotEqualTo(hash);
		assertThat(IntakeFingerprint.of(request("farmer-1", "center-1", "10", "30", "4.01"))).isNotEqualTo(hash);
	}

	// Given two requests whose fields would collide if they were joined without lengths
	// When hashed
	// Then the hashes differ (the ids are length-prefixed), and the values 10/3 and 1/03 stay different
	@Test
	void reqNfRely52_givenBoundaryShiftedBetweenFields_whenHashed_thenDifferent() {
		assertThat(IntakeFingerprint.of(request("a;1:b", "c", "10", "30", "4")))
				.isNotEqualTo(IntakeFingerprint.of(request("a", "b;1:c", "10", "30", "4")));
		assertThat(IntakeFingerprint.of(request("farmer-1", "center-1", "10", "3", "4")))
				.isNotEqualTo(IntakeFingerprint.of(request("farmer-1", "center-1", "1", "03", "4")));
	}

	@Provide
	Arbitrary<BigDecimal> decimals() {
		return Arbitraries.bigDecimals().between(d("0.01"), d("99999.99")).ofScale(2);
	}

	// Given any value and the same value with extra trailing zeros
	// When hashed in a request
	// Then the hashes are equal
	@Property(tries = 300)
	void reqNfRely52_givenAnyValueWithPaddedZeros_whenHashed_thenEqual(@ForAll("decimals") BigDecimal volume,
			@ForAll("decimals") BigDecimal lr, @ForAll("decimals") BigDecimal fat) {
		IntakeRequest plain = new IntakeRequest("farmer-1", "center-1", volume, lr, fat);
		IntakeRequest padded = new IntakeRequest("farmer-1", "center-1", volume.setScale(5), lr.setScale(4),
				fat.setScale(3));

		assertThat(IntakeFingerprint.of(padded)).isEqualTo(IntakeFingerprint.of(plain));
	}

	// Given two requests with different volumes
	// When hashed
	// Then the hashes differ
	@Property(tries = 300)
	void reqNfRely52_givenDifferentVolumes_whenHashed_thenDifferent(@ForAll("decimals") BigDecimal a,
			@ForAll("decimals") BigDecimal b) {
		net.jqwik.api.Assume.that(a.compareTo(b) != 0);

		assertThat(IntakeFingerprint.of(new IntakeRequest("f", "c", a, d("30"), d("4"))))
				.isNotEqualTo(IntakeFingerprint.of(new IntakeRequest("f", "c", b, d("30"), d("4"))));
	}
}
