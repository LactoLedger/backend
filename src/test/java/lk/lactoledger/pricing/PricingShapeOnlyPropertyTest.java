package lk.lactoledger.pricing;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * SHAPE-ONLY properties of the pricing rules: Rule 2b (SNF) and Rule 3 (payout) are Blocked on the DAPH formula and
 * tiers (knowledge_base.md section 4: TBD-01, TBD-02, TBD-04). These tests assert only what must hold for ANY values: SNF
 * does not fall as CLR or Fat% rises, payout does not fall as a multiplier, Fat% or SNF% rises, and a tier table
 * partitions its domain with no gap and no overlap. They assert NO DAPH correctness. When TBD-01, TBD-02 and TBD-04 are
 * resolved, extend this class with the real values; do not replace it.
 *
 * <p>
 * Values are built from hundredths with BigDecimal.valueOf(long, scale): no floating point.
 * Traceability (SRS Appendix F): TC-BB-PRICE-01, TC-WB-PRICE-01, TC-BB-PRICE-03, TC-WB-PRICE-03, TC-BB-PRICE-05,
 * TC-WB-PRICE-05.
 */
class PricingShapeOnlyPropertyTest {

	private static final BigDecimal MAX_VOLUME = new BigDecimal("99999999.99");

	private final PricingEngine engine = PricingFixtures.engine();

	private static BigDecimal hundredths(long n) {
		return BigDecimal.valueOf(n, 2);
	}

	private static Arbitrary<BigDecimal> hundredths(long min, long max) {
		return Arbitraries.longs().between(min, max).map(PricingShapeOnlyPropertyTest::hundredths);
	}

	@Provide
	Arbitrary<BigDecimal> volumes() {
		return Arbitraries.oneOf(hundredths(1, 9_999_999_999L), hundredths(1, 5_000),
				Arbitraries.of(hundredths(1), MAX_VOLUME));
	}

	@Provide
	Arbitrary<BigDecimal> lrs() {
		return Arbitraries.oneOf(hundredths(0, 300_000), hundredths(2_500, 4_000),
				Arbitraries.of(hundredths(0), hundredths(300_000)));
	}

	/** Includes 0, 100 and the Fat% tier thresholds with their neighbours. */
	@Provide
	Arbitrary<BigDecimal> fats() {
		return Arbitraries.oneOf(hundredths(0, 10_000),
				Arbitraries.of(hundredths(0), hundredths(10_000), hundredths(299), hundredths(300), hundredths(301),
						hundredths(349), hundredths(350), hundredths(351), hundredths(399), hundredths(400),
						hundredths(401)));
	}

	/** The whole snf_percent domain 0..999.99, including the SNF tier thresholds 8.0, 8.5 and 9.0 with +/- 0.01. */
	@Provide
	Arbitrary<BigDecimal> snfs() {
		return Arbitraries.oneOf(hundredths(0, 99_999), hundredths(0, 1_200),
				Arbitraries.of(hundredths(0), hundredths(99_999), hundredths(799), hundredths(800), hundredths(801),
						hundredths(849), hundredths(850), hundredths(851), hundredths(899), hundredths(900),
						hundredths(901)));
	}

	@Provide
	Arbitrary<BigDecimal> multipliers() {
		return hundredths(1, 500);
	}

	@Provide
	Arbitrary<Set<Long>> tableThresholds() {
		return Arbitraries.longs().between(1, 99_999).set().ofMaxSize(8);
	}

	// Given a higher CLR with the same Fat%, or a higher Fat% with the same CLR
	// When SNF is computed
	// Then it does not decrease (REQ-FUNC-PRICE.2, Rule 2b shape; TBD-01 open)
	@Property
	void reqFuncPrice2_snfIsMonotonicInClrAndFat(@ForAll("lrs") BigDecimal lrA, @ForAll("lrs") BigDecimal lrB,
			@ForAll("fats") BigDecimal fatA, @ForAll("fats") BigDecimal fatB) {
		assertThat(engine.computeSNF(lrA.min(lrB), fatA)).isLessThanOrEqualTo(engine.computeSNF(lrA.max(lrB), fatA));
		assertThat(engine.computeSNF(lrA, fatA.min(fatB))).isLessThanOrEqualTo(engine.computeSNF(lrA, fatA.max(fatB)));
	}

	// Given a larger Fat multiplier, or a larger SNF multiplier, with everything else fixed
	// When payout is computed
	// Then it does not decrease (REQ-FUNC-PRICE.3; TBD-02 open)
	@Property
	void reqFuncPrice3_payoutNeverFallsAsMultiplierRises(@ForAll("multipliers") BigDecimal mA,
			@ForAll("multipliers") BigDecimal mB, @ForAll("multipliers") BigDecimal fixed,
			@ForAll("volumes") BigDecimal volume) {
		BigDecimal low = mA.min(mB);
		BigDecimal high = mA.max(mB);
		assertThat(flatPayout(low, fixed, volume)).isLessThanOrEqualTo(flatPayout(high, fixed, volume));
		assertThat(flatPayout(fixed, low, volume)).isLessThanOrEqualTo(flatPayout(fixed, high, volume));
	}

	private static BigDecimal flatPayout(BigDecimal fatMultiplier, BigDecimal snfMultiplier, BigDecimal volume) {
		TierTable fat = new TierTable(List.of(new PricingTier(BigDecimal.ZERO, fatMultiplier)));
		TierTable snf = new TierTable(List.of(new PricingTier(BigDecimal.ZERO, snfMultiplier)));
		PricingEngine flat = new PricingEngine(PricingFixtures.BASE_RATE, fat, snf, new LrTreatedAsClr());
		return flat.computePayout(volume, BigDecimal.ONE, BigDecimal.ONE);
	}

	// Given the increasing placeholder tiers
	// When Fat% rises with everything else fixed
	// Then the payout does not fall (REQ-FUNC-PRICE.3; TBD-02, TBD-04 open)
	@Property
	void reqFuncPrice3_payoutNeverFallsAsFatRises(@ForAll("fats") BigDecimal fatA, @ForAll("fats") BigDecimal fatB,
			@ForAll("volumes") BigDecimal volume, @ForAll("lrs") BigDecimal lr) {
		BigDecimal snf = engine.computeSNF(lr, fatA);
		assertThat(engine.computePayout(volume, fatA.min(fatB), snf))
				.isLessThanOrEqualTo(engine.computePayout(volume, fatA.max(fatB), snf));
	}

	// Given the increasing placeholder tiers
	// When SNF% rises over the whole snf_percent domain with everything else fixed
	// Then the payout does not fall (REQ-FUNC-PRICE.3; TBD-02, TBD-04 open)
	@Property
	void reqFuncPrice3_payoutNeverFallsAsSnfRises(@ForAll("snfs") BigDecimal snfA, @ForAll("snfs") BigDecimal snfB,
			@ForAll("volumes") BigDecimal volume, @ForAll("fats") BigDecimal fat) {
		assertThat(engine.computePayout(volume, fat, snfA.min(snfB)))
				.isLessThanOrEqualTo(engine.computePayout(volume, fat, snfA.max(snfB)));
	}

	// Given the placeholder tables and any value in [0, 100], including exact thresholds
	// When the value is placed in the tiers
	// Then exactly one tier interval [min, nextMin) contains it, and that tier's multiplier is returned
	@Property
	void reqFuncPrice5_tierPartitionHasNoGapsOrOverlaps(@ForAll("fats") BigDecimal value) {
		assertExactlyOneTier(PricingFixtures.fatTiers(), value);
		assertExactlyOneTier(PricingFixtures.snfTiers(), value);
	}

	// Given the placeholder SNF table and any SNF in 0..999.99, including 8.0, 8.5 and 9.0 with +/- 0.01
	// When looked up
	// Then there is no gap and no overlap
	@Property
	void reqFuncPrice5_snfTierPartitionCoversWholeSnfDomain(@ForAll("snfs") BigDecimal snf) {
		assertExactlyOneTier(PricingFixtures.snfTiers(), snf);
	}

	// Given a random valid table (baseline at 0 plus random distinct thresholds) and any value in [0, 100]
	// When looked up
	// Then there is no gap and no overlap
	@Property
	void reqFuncPrice5_randomTablePartitionHasNoGapsOrOverlaps(@ForAll("tableThresholds") Set<Long> thresholds,
			@ForAll("multipliers") BigDecimal multiplier, @ForAll("fats") BigDecimal value) {
		TierTable table = randomTable(thresholds, multiplier);
		assertExactlyOneTier(table, value);
		thresholds.forEach(t -> assertExactlyOneTier(table, hundredths(t)));
	}

	// Given a random valid table and any SNF in 0..999.99, including the SNF threshold neighbours
	// When looked up
	// Then there is no gap and no overlap
	@Property
	void reqFuncPrice5_randomTablePartitionCoversWholeSnfDomain(@ForAll("tableThresholds") Set<Long> thresholds,
			@ForAll("multipliers") BigDecimal multiplier, @ForAll("snfs") BigDecimal snf) {
		TierTable table = randomTable(thresholds, multiplier);
		assertExactlyOneTier(table, snf);
		thresholds.forEach(t -> {
			assertExactlyOneTier(table, hundredths(t));
			assertExactlyOneTier(table, hundredths(t + 1));
		});
	}

	private static TierTable randomTable(Set<Long> thresholds, BigDecimal multiplier) {
		List<PricingTier> tiers = new ArrayList<>(List.of(new PricingTier(BigDecimal.ZERO, multiplier)));
		thresholds.forEach(t -> tiers.add(new PricingTier(hundredths(t), multiplier.add(hundredths(t)))));
		return new TierTable(tiers);
	}

	private static void assertExactlyOneTier(TierTable table, BigDecimal value) {
		List<PricingTier> tiers = table.tiers();
		List<BigDecimal> containing = new ArrayList<>();
		for (int i = 0; i < tiers.size(); i++) {
			boolean atOrAbove = value.compareTo(tiers.get(i).minThreshold()) >= 0;
			boolean belowNext = i + 1 == tiers.size() || value.compareTo(tiers.get(i + 1).minThreshold()) < 0;
			if (atOrAbove && belowNext) {
				containing.add(tiers.get(i).multiplier());
			}
		}
		assertThat(containing).hasSize(1);
		assertThat(table.multiplierFor(value)).isEqualByComparingTo(containing.get(0));
	}
}
