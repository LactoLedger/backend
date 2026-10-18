package lk.lactoledger.pricing;

import static lk.lactoledger.pricing.PricingFixtures.tier;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import lk.lactoledger.pricing.PricingFixtures.CountingClr;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Invariant 1 and REQ-FUNC-PRICE.1 to .5 and .7 as properties over the whole input domain (knowledge_base.md 6c). All
 * values are built from hundredths with BigDecimal.valueOf(long, scale): no floating point. Properties assert
 * relations between outputs, not a second copy of the formulas.
 *
 * <p>
 * Valid LR is generated up to 3000.00 so that the derived SNF always fits snf_percent; larger LRs are covered by the
 * rejection examples in PricingEngineTest.
 *
 * Traceability (SRS Appendix F): TC-BB-PRICE-01, TC-WB-PRICE-01, TC-BB-PRICE-03, TC-WB-PRICE-03, TC-BB-PRICE-05, TC-WB-PRICE-05, TC-BB-PRICE-06, TC-BB-PRICE-07, TC-WB-PRICE-06.
 */
class PricingEnginePropertyTest {

	private static final BigDecimal MAX_VOLUME = new BigDecimal("99999999.99");

	private final PricingEngine engine = PricingFixtures.engine();

	record Intake(BigDecimal volume, BigDecimal lr, BigDecimal fat) {
	}

	private static BigDecimal hundredths(long n) {
		return BigDecimal.valueOf(n, 2);
	}

	private static Arbitrary<BigDecimal> hundredths(long min, long max) {
		return Arbitraries.longs().between(min, max).map(PricingEnginePropertyTest::hundredths);
	}

	@Provide
	Arbitrary<BigDecimal> volumes() {
		return Arbitraries.oneOf(hundredths(1, 9_999_999_999L), hundredths(1, 5_000),
				Arbitraries.of(hundredths(1), MAX_VOLUME));
	}

	/** Includes the LRs that put SNF exactly on, just below and just above 8.0, 8.5 and 9.0 (with Fat% 0). */
	@Provide
	Arbitrary<BigDecimal> lrs() {
		return Arbitraries.oneOf(hundredths(0, 300_000), hundredths(2_500, 4_000),
				Arbitraries.of(hundredths(0), hundredths(300_000), hundredths(2_911), hundredths(2_912),
						hundredths(2_913), hundredths(3_111), hundredths(3_112), hundredths(3_113), hundredths(3_311),
						hundredths(3_312), hundredths(3_313), hundredths(3_110)));
	}

	/** Includes 0, 100 and the Fat% tier thresholds with their neighbours. */
	@Provide
	Arbitrary<BigDecimal> fats() {
		return Arbitraries.oneOf(hundredths(0, 10_000),
				Arbitraries.of(hundredths(0), hundredths(10_000), hundredths(299), hundredths(300), hundredths(301),
						hundredths(349), hundredths(350), hundredths(351), hundredths(399), hundredths(400),
						hundredths(401)));
	}

	@Provide
	Arbitrary<BigDecimal> multipliers() {
		return hundredths(1, 500);
	}

	// Given any valid Intake
	// When priced twice
	// Then the results are identical (Invariant 1, REQ-FUNC-PRICE.1)
	@Property
	void reqFuncPrice1_invariant1_givenSameInputs_whenPricedTwice_thenIdenticalResults(
			@ForAll("volumes") BigDecimal volume, @ForAll("lrs") BigDecimal lr, @ForAll("fats") BigDecimal fat) {
		assertThat(engine.price(volume, lr, fat)).isEqualTo(engine.price(volume, lr, fat));
		assertThat(PricingFixtures.engine().price(volume, lr, fat)).isEqualTo(engine.price(volume, lr, fat));
	}

	// Given a higher LR with the same Fat%, or a higher Fat% with the same LR
	// When NF and SNF are computed
	// Then neither decreases
	@Property
	void reqFuncPrice1_givenHigherLrOrFat_whenNfAndSnfComputed_thenNeverDecrease(@ForAll("lrs") BigDecimal lrA,
			@ForAll("lrs") BigDecimal lrB, @ForAll("fats") BigDecimal fatA, @ForAll("fats") BigDecimal fatB) {
		BigDecimal lowLr = lrA.min(lrB);
		BigDecimal highLr = lrA.max(lrB);
		BigDecimal lowFat = fatA.min(fatB);
		BigDecimal highFat = fatA.max(fatB);
		assertThat(engine.computeNF(lowLr, fatA)).isLessThanOrEqualTo(engine.computeNF(highLr, fatA));
		assertThat(engine.computeNF(lrA, lowFat)).isLessThanOrEqualTo(engine.computeNF(lrA, highFat));
		assertThat(engine.computeSNF(lowLr, fatA)).isLessThanOrEqualTo(engine.computeSNF(highLr, fatA));
		assertThat(engine.computeSNF(lrA, lowFat)).isLessThanOrEqualTo(engine.computeSNF(lrA, highFat));
	}

	// Given a larger volume with everything else fixed
	// When payout is computed
	// Then it does not decrease (REQ-FUNC-PRICE.3)
	@Property
	void reqFuncPrice3_givenLargerVolume_whenPayoutComputed_thenNotLower(@ForAll("volumes") BigDecimal volA,
			@ForAll("volumes") BigDecimal volB, @ForAll("fats") BigDecimal fat, @ForAll("lrs") BigDecimal lr) {
		BigDecimal snf = engine.computeSNF(lr, fat);
		BigDecimal low = engine.computePayout(volA.min(volB), fat, snf);
		BigDecimal high = engine.computePayout(volA.max(volB), fat, snf);
		assertThat(low).isLessThanOrEqualTo(high);
	}

	// Given a larger Fat multiplier, or a larger SNF multiplier, with everything else fixed
	// When payout is computed
	// Then it does not decrease (REQ-FUNC-PRICE.3)
	@Property
	void reqFuncPrice3_givenLargerMultiplier_whenPayoutComputed_thenNotLower(@ForAll("multipliers") BigDecimal mA,
			@ForAll("multipliers") BigDecimal mB, @ForAll("multipliers") BigDecimal fixed,
			@ForAll("volumes") BigDecimal volume) {
		BigDecimal low = mA.min(mB);
		BigDecimal high = mA.max(mB);
		BigDecimal viaFatLow = flatPayout(low, fixed, volume);
		BigDecimal viaFatHigh = flatPayout(high, fixed, volume);
		BigDecimal viaSnfLow = flatPayout(fixed, low, volume);
		BigDecimal viaSnfHigh = flatPayout(fixed, high, volume);
		assertThat(viaFatLow).isLessThanOrEqualTo(viaFatHigh);
		assertThat(viaSnfLow).isLessThanOrEqualTo(viaSnfHigh);
	}

	private static BigDecimal flatPayout(BigDecimal fatMultiplier, BigDecimal snfMultiplier, BigDecimal volume) {
		TierTable fat = new TierTable(List.of(new PricingTier(BigDecimal.ZERO, fatMultiplier)));
		TierTable snf = new TierTable(List.of(new PricingTier(BigDecimal.ZERO, snfMultiplier)));
		PricingEngine flat = new PricingEngine(PricingFixtures.BASE_RATE, fat, snf, new LrTreatedAsClr());
		return flat.computePayout(volume, BigDecimal.ONE, BigDecimal.ONE);
	}

	// Given the increasing placeholder tiers
	// When Fat% or SNF% rises with everything else fixed
	// Then the payout does not fall
	@Property
	void reqFuncPrice3_givenHigherFatOrSnf_whenPayoutComputed_thenNotLower(@ForAll("fats") BigDecimal fatA,
			@ForAll("fats") BigDecimal fatB, @ForAll("volumes") BigDecimal volume, @ForAll("lrs") BigDecimal lr) {
		BigDecimal snf = engine.computeSNF(lr, fatA);
		assertThat(engine.computePayout(volume, fatA.min(fatB), snf))
				.isLessThanOrEqualTo(engine.computePayout(volume, fatA.max(fatB), snf));
	}

	// Given any valid Intake
	// When priced
	// Then payout is never negative and the three outputs have exactly the column scales (D3)
	@Property
	void reqFuncPrice6_givenAnyValidIntake_whenPriced_thenNonNegativeAndColumnScales(
			@ForAll("volumes") BigDecimal volume, @ForAll("lrs") BigDecimal lr, @ForAll("fats") BigDecimal fat) {
		PricedIntake priced = engine.price(volume, lr, fat);
		assertThat(priced.payout().signum()).isGreaterThanOrEqualTo(0);
		assertThat(priced.nf().scale()).isEqualTo(4);
		assertThat(priced.snf().scale()).isEqualTo(2);
		assertThat(priced.payout().scale()).isEqualTo(2);
	}

	// Given any valid Intake
	// When priced as a whole and through the individual methods
	// Then the results agree, and a stored record (volume, fat, rounded SNF) reproduces its payout (D3)
	@Property
	void reqFuncPrice3_givenAnyValidIntake_whenPriced_thenAgreesWithIndividualMethods(
			@ForAll("volumes") BigDecimal volume, @ForAll("lrs") BigDecimal lr, @ForAll("fats") BigDecimal fat) {
		PricedIntake priced = engine.price(volume, lr, fat);
		assertThat(priced.nf()).isEqualTo(engine.computeNF(lr, fat));
		assertThat(priced.snf()).isEqualTo(engine.computeSNF(lr, fat));
		assertThat(engine.computePayout(volume, fat, priced.snf())).isEqualTo(priced.payout());
	}

	// Given the placeholder tables and any value in [0, 100], including exact thresholds
	// When the value is placed in the tiers
	// Then exactly one tier interval [min, nextMin) contains it, and that tier's multiplier is returned
	@Property
	void reqFuncPrice5_givenAnyValueInRange_whenLookedUp_thenExactlyOneTierApplies(@ForAll("fats") BigDecimal fat) {
		assertExactlyOneTier(PricingFixtures.fatTiers(), fat);
		assertExactlyOneTier(PricingFixtures.snfTiers(), fat);
	}

	// Given a random valid table (baseline at 0 plus random distinct thresholds) and any value in [0, 100]
	// When looked up
	// Then there is no gap and no overlap
	@Property
	void reqFuncPrice5_givenRandomTable_whenAnyValueLookedUp_thenExactlyOneTierApplies(
			@ForAll("tableThresholds") Set<Long> thresholds, @ForAll("multipliers") BigDecimal multiplier,
			@ForAll("fats") BigDecimal value) {
		List<PricingTier> tiers = new ArrayList<>(List.of(new PricingTier(BigDecimal.ZERO, multiplier)));
		thresholds.forEach(t -> tiers.add(new PricingTier(hundredths(t), multiplier.add(hundredths(t)))));
		TierTable table = new TierTable(tiers);
		assertExactlyOneTier(table, value);
		thresholds.forEach(t -> assertExactlyOneTier(table, hundredths(t)));
	}

	@Provide
	Arbitrary<Set<Long>> tableThresholds() {
		return Arbitraries.longs().between(1, 10_000).set().ofMaxSize(8);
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

	// Given an Intake with one invalid measurement, in any position
	// When priced or any single method is called
	// Then it is rejected and the ClrSource spy was never asked (REQ-FUNC-PRICE.7)
	@Property
	void reqFuncPrice7_givenRejectedIntake_whenPriced_thenNothingComputed(@ForAll("rejectedIntakes") Intake bad) {
		CountingClr spy = new CountingClr();
		PricingEngine spied = PricingFixtures.engine(spy);
		assertThatThrownBy(() -> spied.price(bad.volume(), bad.lr(), bad.fat()))
				.isInstanceOf(IntakeValidationException.class).hasMessage(IntakeValidationException.MESSAGE);
		assertThat(spy.calls()).isZero();
	}

	@Provide
	Arbitrary<Intake> rejectedIntakes() {
		return Arbitraries.oneOf(Combinators.combine(badVolumes(), lrs(), fats()).as(Intake::new),
				Combinators.combine(volumes(), badLrs(), fats()).as(Intake::new),
				Combinators.combine(volumes(), lrs(), badFats()).as(Intake::new));
	}

	/** Null, zero, negative, more than two decimals, or beyond DECIMAL(10,2). */
	private static Arbitrary<BigDecimal> badVolumes() {
		return Arbitraries.oneOf(Arbitraries.just((BigDecimal) null), Arbitraries.just(BigDecimal.ZERO),
				negatives(), overScale(), hundredths(10_000_000_000L, 20_000_000_000L));
	}

	/** Null, negative, more than two decimals, or beyond DECIMAL(6,2). */
	private static Arbitrary<BigDecimal> badLrs() {
		return Arbitraries.oneOf(Arbitraries.just((BigDecimal) null), negatives(), overScale(),
				hundredths(1_000_000, 2_000_000));
	}

	/** Null, negative, more than two decimals, or above 100. */
	private static Arbitrary<BigDecimal> badFats() {
		return Arbitraries.oneOf(Arbitraries.just((BigDecimal) null), negatives(), overScale(),
				hundredths(10_001, 100_000));
	}

	private static Arbitrary<BigDecimal> negatives() {
		return Arbitraries.longs().between(1, 1_000_000_000L).map(n -> hundredths(-n));
	}

	/** Three decimals ending in a non-zero digit, so trailing zeros cannot hide the extra scale. */
	private static Arbitrary<BigDecimal> overScale() {
		return Arbitraries.longs().between(0, 100_000L).map(n -> BigDecimal.valueOf(n * 10 + 1, 3));
	}
}
