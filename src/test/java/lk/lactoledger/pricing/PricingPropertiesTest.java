package lk.lactoledger.pricing;

import static lk.lactoledger.pricing.PricingFixtures.bd;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import lk.lactoledger.pricing.PricingProperties.TierEntry;

import org.junit.jupiter.api.Test;

/**
 * Traceability (SRS Appendix F): TC-BB-PRICE-04, TC-WB-PRICE-04, TC-BB-PRICE-05, TC-WB-PRICE-05.
 */
class PricingPropertiesTest {

	private static TierEntry entry(String min, String multiplier) {
		return new TierEntry(bd(min), bd(multiplier));
	}

	private static List<TierEntry> valid() {
		return List.of(entry("0", "0.90"), entry("3.0", "0.95"), entry("3.5", "1.00"));
	}

	private static void assertFailsWith(Runnable build, String... fragments) {
		assertThatThrownBy(build::run).isInstanceOf(IllegalStateException.class).hasMessageContainingAll(fragments);
	}

	// Given a missing, zero or negative base rate
	// When the properties are built
	// Then startup fails naming the property and the variable, and no value is echoed
	@Test
	void reqFuncPrice4_givenBadBaseRate_whenBuilt_thenFailsFastWithoutValue() {
		for (BigDecimal rate : Arrays.asList(null, bd("0"), bd("-12.34"))) {
			assertThatThrownBy(() -> new PricingProperties(rate, valid(), valid()))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContainingAll("lactoledger.pricing.base-rate-per-liter", "PRICING_BASE_RATE_PER_LITER")
					.satisfies(e -> assertThat(e.getMessage()).doesNotContain("12.34"));
		}
	}

	// Given a null or empty tier list, or a tier with a missing field, on either axis
	// When the properties are built
	// Then startup fails naming that axis
	@Test
	void reqFuncPrice4_givenBadTierList_whenBuilt_thenFailsFastNamingAxis() {
		List<TierEntry> noMin = List.of(new TierEntry(null, bd("1")));
		List<TierEntry> noMultiplier = List.of(new TierEntry(bd("0"), null));
		List<TierEntry> nullEntry = Arrays.asList(entry("0", "1"), null);
		for (List<TierEntry> bad : Arrays.asList(null, List.<TierEntry>of(), noMin, noMultiplier, nullEntry)) {
			assertFailsWith(() -> new PricingProperties(bd("90"), bad, valid()), "PRICING_FAT_TIER_*");
			assertFailsWith(() -> new PricingProperties(bd("90"), valid(), bad), "PRICING_SNF_TIER_*");
		}
	}

	// Given tiers whose lowest minimum is 3.0, duplicate minimums, or a non-positive multiplier
	// When the properties are built
	// Then they are refused (D2) without echoing the numbers
	@Test
	void reqFuncPrice5_givenNoBaselineDuplicateOrBadMultiplier_whenBuilt_thenRefused() {
		List<TierEntry> noBaseline = List.of(entry("3.0", "0.95"), entry("3.5", "1.00"));
		List<TierEntry> duplicate = List.of(entry("0", "0.90"), entry("3.5", "1.00"), entry("3.5", "1.10"));
		List<TierEntry> zeroMultiplier = List.of(entry("0", "0"));
		assertFailsWith(() -> new PricingProperties(bd("90"), noBaseline, valid()), "PRICING_FAT_TIER_*", "<= 0");
		assertFailsWith(() -> new PricingProperties(bd("90"), valid(), duplicate), "PRICING_SNF_TIER_*", "Duplicate");
		assertFailsWith(() -> new PricingProperties(bd("90"), zeroMultiplier, valid()), "positive");
		assertThatThrownBy(() -> new PricingProperties(bd("90"), noBaseline, valid()))
				.satisfies(e -> assertThat(e.getMessage()).doesNotContain("3.0", "0.95"));
	}

	// Given valid properties with tiers listed out of order
	// When the Fat% and SNF% tables are requested
	// Then each is sorted and resolves a boundary value to its own tier and a low value to the baseline
	@Test
	void reqFuncPrice5_givenValidProperties_whenTablesRequested_thenMappedAndSorted() {
		List<TierEntry> shuffled = List.of(entry("3.5", "1.00"), entry("0", "0.90"), entry("3.0", "0.95"));
		PricingProperties properties = new PricingProperties(bd("90"), shuffled, valid());
		assertThat(properties.baseRatePerLiter()).isEqualByComparingTo("90");
		assertThat(properties.fatTable().tiers()).extracting(t -> t.minThreshold().toPlainString())
				.containsExactly("0", "3.0", "3.5");
		assertThat(properties.fatTable().multiplierFor(bd("3.5"))).isEqualByComparingTo("1.00");
		assertThat(properties.fatTable().multiplierFor(bd("2.9"))).isEqualByComparingTo("0.90");
		assertThat(properties.snfTable().multiplierFor(bd("3.0"))).isEqualByComparingTo("0.95");
	}
}
