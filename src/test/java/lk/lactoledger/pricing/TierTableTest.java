package lk.lactoledger.pricing;

import static lk.lactoledger.pricing.PricingFixtures.bd;
import static lk.lactoledger.pricing.PricingFixtures.tier;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Traceability (SRS Appendix F): TC-BB-PRICE-04, TC-WB-PRICE-04, TC-BB-PRICE-05, TC-WB-PRICE-05.
 */
class TierTableTest {

	private static TierTable table() {
		return new TierTable(List.of(tier("0", "0.90"), tier("3.0", "1.00"), tier("3.5", "1.05")));
	}

	// Given tiers supplied out of order
	// When the table is built
	// Then they are held in ascending threshold order and lookups still work
	@Test
	void reqFuncPrice5_givenUnsortedTiers_whenBuilt_thenSortedAscending() {
		TierTable unsorted = new TierTable(List.of(tier("3.5", "1.05"), tier("0", "0.90"), tier("3.0", "1.00")));
		assertThat(unsorted.tiers()).extracting(t -> t.minThreshold().toPlainString()).containsExactly("0", "3.0",
				"3.5");
		assertThat(unsorted.multiplierFor(bd("3.2"))).isEqualByComparingTo("1.00");
	}

	// Given the caller's list is changed after construction
	// When the table is used
	// Then the table is unaffected (immutable)
	@Test
	void reqFuncPrice5_givenCallerListChangedAfterBuild_whenLookedUp_thenTableUnchanged() {
		java.util.ArrayList<PricingTier> source = new java.util.ArrayList<>(
				List.of(tier("0", "0.90"), tier("3.0", "1.00")));
		TierTable built = new TierTable(source);
		source.clear();
		assertThat(built.multiplierFor(bd("3.0"))).isEqualByComparingTo("1.00");
		assertThatThrownBy(() -> built.tiers().clear()).isInstanceOf(UnsupportedOperationException.class);
	}

	// Given a value exactly on a tier's minimum threshold
	// When looked up
	// Then that tier applies, not the one below
	@Test
	void reqFuncPrice5_givenValueOnBoundary_whenLookedUp_thenThatTierApplies() {
		assertThat(table().multiplierFor(bd("3.5"))).isEqualByComparingTo("1.05");
		assertThat(table().multiplierFor(bd("3.50"))).isEqualByComparingTo("1.05");
		assertThat(table().multiplierFor(bd("3.0"))).isEqualByComparingTo("1.00");
		assertThat(table().multiplierFor(bd("0"))).isEqualByComparingTo("0.90");
	}

	// Given a value just below a boundary
	// When looked up
	// Then the tier below applies
	@Test
	void reqFuncPrice5_givenValueJustBelowBoundary_whenLookedUp_thenLowerTierApplies() {
		assertThat(table().multiplierFor(bd("3.49"))).isEqualByComparingTo("1.00");
		assertThat(table().multiplierFor(bd("2.99"))).isEqualByComparingTo("0.90");
		assertThat(table().multiplierFor(bd("100"))).isEqualByComparingTo("1.05");
	}

	// Given a table whose baseline threshold is below zero
	// When a value below every other tier is looked up
	// Then the baseline still answers
	@Test
	void reqFuncPrice5_givenNegativeBaseline_whenLookedUp_thenBaselineApplies() {
		TierTable negative = new TierTable(List.of(tier("-1", "0.80"), tier("3.0", "1.00")));
		assertThat(negative.multiplierFor(bd("0"))).isEqualByComparingTo("0.80");
	}

	// Given a table, even a hand-built one that bypasses the baseline rule through a value below its lowest tier
	// When that value is looked up
	// Then a tier-configuration error is thrown
	@Test
	void reqFuncPrice5_givenValueBelowLowestTier_whenLookedUp_thenIllegalState() {
		TierTable negativeBaseline = new TierTable(List.of(tier("-1", "0.80")));
		assertThatThrownBy(() -> negativeBaseline.multiplierFor(bd("-2"))).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("below the lowest configured pricing tier");
	}

	// Given a null value
	// When looked up
	// Then a NullPointerException is thrown
	@Test
	void reqFuncPrice5_givenNullValue_whenLookedUp_thenNullPointer() {
		TierTable t = table();
		assertThatThrownBy(() -> t.multiplierFor(null)).isInstanceOf(NullPointerException.class);
	}

	// Given two tiers with the same threshold (also when written with different scales)
	// When the table is built
	// Then it is rejected
	@Test
	void reqFuncPrice5_givenDuplicateThresholds_whenBuilt_thenRejected() {
		List<PricingTier> same = List.of(tier("0", "0.90"), tier("3.0", "1.00"), tier("3.0", "1.10"));
		List<PricingTier> scaled = List.of(tier("0", "0.90"), tier("3.0", "1.00"), tier("3.00", "1.10"));
		assertThatThrownBy(() -> new TierTable(same)).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("Duplicate");
		assertThatThrownBy(() -> new TierTable(scaled)).isInstanceOf(IllegalArgumentException.class);
	}

	// Given an empty or null tier list
	// When the table is built
	// Then it is rejected
	@Test
	void reqFuncPrice5_givenEmptyOrNullList_whenBuilt_thenRejected() {
		List<PricingTier> empty = List.of();
		assertThatThrownBy(() -> new TierTable(empty)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new TierTable(null)).isInstanceOf(NullPointerException.class);
	}

	// Given a table whose lowest threshold is above zero (D2)
	// When the table is built
	// Then it is rejected, and a lowest threshold of exactly zero is accepted
	@Test
	void reqFuncPrice5_givenLowestThresholdAboveZero_whenBuilt_thenRejected() {
		List<PricingTier> noBaseline = List.of(tier("3.0", "1.00"), tier("3.5", "1.05"));
		List<PricingTier> tiny = List.of(tier("0.01", "1.00"));
		assertThatThrownBy(() -> new TierTable(noBaseline)).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("<= 0");
		assertThatThrownBy(() -> new TierTable(tiny)).isInstanceOf(IllegalArgumentException.class);
		assertThat(new TierTable(List.of(tier("0.00", "1.00"))).tiers()).hasSize(1);
	}

	// Given a tier with a zero, negative or missing multiplier or threshold
	// When the tier is built
	// Then it is rejected
	@Test
	void reqFuncPrice4_givenBadTierValues_whenBuilt_thenRejected() {
		assertThatThrownBy(() -> tier("0", "0")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> tier("0", "-1")).isInstanceOf(IllegalArgumentException.class);
		assertThat(tier("0", "0.01").multiplier()).isEqualByComparingTo(new BigDecimal("0.01"));
		assertThatThrownBy(() -> new PricingTier(null, bd("1"))).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new PricingTier(bd("0"), null)).isInstanceOf(NullPointerException.class);
	}
}
