package lk.lactoledger.pdpa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import lk.lactoledger.common.security.MobileNumberNormalizer;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.junit.jupiter.api.Test;

/** The erasure placeholder of ADR-0015 D3. Plain JUnit and jqwik; fake ids. */
class ErasurePlaceholderTest {

	@Provide
	Arbitrary<String> farmerIds() {
		return Arbitraries.create(() -> UUID.randomUUID().toString());
	}

	// Given a Farmer id
	// When the placeholder is built
	// Then it is ERASED: plus the id
	@Test
	void reqFuncPdpa3_givenFarmerId_whenBuildingPlaceholder_thenPrefixPlusId() {
		assertThat(ErasurePlaceholder.text("f-1")).isEqualTo("ERASED:f-1");
		assertThatThrownBy(() -> ErasurePlaceholder.text(null)).isInstanceOf(NullPointerException.class);
	}

	// Given any two different Farmer ids
	// When their placeholders are built
	// Then they differ (so the unique index on the number hash still holds), and neither is a recognised mobile
	//      number (so the SMS gateway client rejects it instead of sending)
	@Property(tries = 300)
	void reqFuncPdpa3_givenDifferentFarmerIds_whenBuildingPlaceholders_thenUniqueAndNeverARealNumber(
			@ForAll("farmerIds") String first, @ForAll("farmerIds") String second) {
		String a = ErasurePlaceholder.text(first);
		String b = ErasurePlaceholder.text(second);
		assertThat(a).isNotEqualTo(b);
		assertThat(MobileNumberNormalizer.recognise(a)).isEmpty();
		assertThat(MobileNumberNormalizer.forIndex(a)).isNotEqualTo(MobileNumberNormalizer.forIndex(b));
	}
}
