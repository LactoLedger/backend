package lk.lactoledger.pricing;

import static lk.lactoledger.pricing.PricingFixtures.bd;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import lk.lactoledger.pricing.PricingFixtures.CountingClr;

import org.junit.jupiter.api.Test;

/**
 * Worked examples use the placeholder tiers of PricingFixtures: Fat% 0/3.0/3.5/4.0 -> 0.90/1.00/1.05/1.10, SNF%
 * 0/8.0/8.5/9.0 -> 0.90/1.00/1.05/1.10, base rate 90.00 (D2 baseline tiers added).
 *
 * Traceability (SRS Appendix F): TC-BB-PRICE-01, TC-WB-PRICE-01, TC-BB-PRICE-02, TC-WB-PRICE-02, TC-BB-PRICE-03, TC-WB-PRICE-03, TC-BB-PRICE-04, TC-WB-PRICE-04, TC-BB-PRICE-05, TC-WB-PRICE-05, TC-BB-PRICE-07, TC-WB-PRICE-06.
 */
class PricingEngineTest {

	private final PricingEngine engine = PricingFixtures.engine();

	private static void assertRejected(Runnable call) {
		assertThatThrownBy(call::run).isInstanceOf(IntakeValidationException.class)
				.hasMessage("Invalid or missing intake measurement");
	}

	// Given LR = 30 and Fat% = 4.0 (D1: the SRS's 8.98 was an arithmetic slip)
	// When NF is computed twice
	// Then NF = 7.5 + 0.88 + 0.72 = 9.10 at scale 4, both times
	@Test
	void reqFuncPrice1_givenLr30Fat4_whenNfComputed_thenNineTenAtScaleFour() {
		BigDecimal first = engine.computeNF(bd("30"), bd("4.0"));
		BigDecimal second = engine.computeNF(bd("30"), bd("4.0"));
		assertThat(first.toPlainString()).isEqualTo("9.1000");
		assertThat(second).isEqualTo(first);
	}

	// Given LR = 28.75 and Fat% = 3.25
	// When NF is computed
	// Then NF = 7.1875 + 0.715 + 0.72 = 8.6225
	@Test
	void reqFuncPrice1_givenLr2875Fat325_whenNfComputed_thenWorkedValue() {
		assertThat(engine.computeNF(bd("28.75"), bd("3.25")).toPlainString()).isEqualTo("8.6225");
	}

	// Given the smallest inputs
	// When NF is computed
	// Then it is the intercept at scale 4, and the NF scale holds at the .5 boundary of the fifth decimal (nothing
	// to round: two-decimal inputs give at most four decimals)
	@Test
	void reqFuncPrice1_givenZeroInputs_whenNfComputed_thenInterceptAtScaleFour() {
		assertThat(engine.computeNF(bd("0"), bd("0")).toPlainString()).isEqualTo("0.7200");
		assertThat(engine.computeNF(bd("0.01"), bd("0.01")).toPlainString()).isEqualTo("0.7247");
	}

	// Given LR = 30 and Fat% = 4.0
	// When SNF is computed
	// Then SNF = 30/4 + 0.88 + 0.72 = 7.5 + 0.88 + 0.72 = 9.10 at scale 2
	@Test
	void reqFuncPrice2_givenLr30Fat4_whenSnfComputed_thenNineTen() {
		assertThat(engine.computeSNF(bd("30"), bd("4.0")).toPlainString()).isEqualTo("9.10");
	}

	// Given LR = 0.02 and Fat% = 0
	// When SNF is computed
	// Then the unrounded 0.005 + 0.72 = 0.725 rounds HALF_UP to 0.73 (not HALF_EVEN's 0.72)
	@Test
	void reqFuncPrice2_givenHalfBoundary_whenSnfComputed_thenRoundsUp() {
		assertThat(engine.computeSNF(bd("0.02"), bd("0")).toPlainString()).isEqualTo("0.73");
	}

	// Given LR = 0.01 and Fat% = 0
	// When SNF is computed
	// Then 0.0025 + 0.72 = 0.7225 rounds down to 0.72
	@Test
	void reqFuncPrice2_givenBelowHalf_whenSnfComputed_thenRoundsDown() {
		assertThat(engine.computeSNF(bd("0.01"), bd("0")).toPlainString()).isEqualTo("0.72");
	}

	// Given a ClrSource spy
	// When SNF is computed and when a whole Intake is priced
	// Then the spy is asked exactly once each time, with the entered LR, and its answer is what SNF uses
	@Test
	void reqFuncPrice2_givenClrSource_whenSnfComputedAndPriced_thenAskedOncePerComputation() {
		CountingClr spy = new CountingClr();
		PricingEngine spied = PricingFixtures.engine(spy);
		spied.computeSNF(bd("30"), bd("4.0"));
		assertThat(spy.calls()).isEqualTo(1);
		spied.price(bd("10"), bd("30"), bd("4.0"));
		assertThat(spy.calls()).isEqualTo(2);
		spied.computeNF(bd("30"), bd("4.0"));
		assertThat(spy.calls()).isEqualTo(2);

		ClrSource corrected = entered -> entered.subtract(bd("2"));
		assertThat(PricingFixtures.engine(corrected).computeSNF(bd("30"), bd("4.0")).toPlainString())
				.isEqualTo("8.60");
	}

	// Given the default ClrSource
	// When a value is converted
	// Then it comes back unchanged (LR treated as CLR pending TBD-01)
	@Test
	void reqFuncPrice2_givenDefaultClrSource_whenConverted_thenUnchanged() {
		BigDecimal lr = bd("27.50");
		assertThat(new LrTreatedAsClr().toClr(lr)).isSameAs(lr);
	}

	// Given Fat% = 3.5, 2.9 and 100
	// When the Fat multiplier is resolved
	// Then 3.5 takes the tier at 3.5 (1.05), 2.9 the baseline (0.90), 100 the top tier (1.10)
	@Test
	void reqFuncPrice5_givenFatOnAndBelowBoundary_whenMultiplierResolved_thenCorrectTier() {
		assertThat(engine.fatMultiplier(bd("3.5"))).isEqualByComparingTo("1.05");
		assertThat(engine.fatMultiplier(bd("3.49"))).isEqualByComparingTo("1.00");
		assertThat(engine.fatMultiplier(bd("2.9"))).isEqualByComparingTo("0.90");
		assertThat(engine.fatMultiplier(bd("100"))).isEqualByComparingTo("1.10");
	}

	// Given SNF% = 8.5, 7.99 and 9.0
	// When the SNF multiplier is resolved
	// Then each lands on the tier whose minimum it meets
	@Test
	void reqFuncPrice5_givenSnfOnAndBelowBoundary_whenMultiplierResolved_thenCorrectTier() {
		assertThat(engine.snfMultiplier(bd("8.5"))).isEqualByComparingTo("1.05");
		assertThat(engine.snfMultiplier(bd("7.99"))).isEqualByComparingTo("0.90");
		assertThat(engine.snfMultiplier(bd("9.00"))).isEqualByComparingTo("1.10");
	}

	// Given 10 L, Fat% 4.0, SNF% 9.10
	// When payout is computed
	// Then 10 x 90.00 x 1.10 x 1.10 = 900 x 1.21 = 1089.00
	@Test
	void reqFuncPrice3_givenTopTiers_whenPayoutComputed_thenWorkedValue() {
		assertThat(engine.computePayout(bd("10"), bd("4.0"), bd("9.10")).toPlainString()).isEqualTo("1089.00");
	}

	// Given 12.5 L, Fat% 3.5, SNF% 7.99
	// When payout is computed
	// Then 12.5 x 90 x 1.05 x 0.90 = 1063.125, rounded once to 1063.13
	@Test
	void reqFuncPrice3_givenMixedTiers_whenPayoutComputed_thenRoundedOnceAtEnd() {
		assertThat(engine.computePayout(bd("12.5"), bd("3.5"), bd("7.99")).toPlainString()).isEqualTo("1063.13");
	}

	// Given a rate of 0.50 and volumes of 0.01 and 0.03
	// When payout is computed
	// Then 0.005 rounds HALF_UP to 0.01 and 0.015 to 0.02, 0.0025 stays 0.00 (rate 0.25 x 0.01)
	@Test
	void reqFuncPrice3_givenPayoutHalfBoundary_whenComputed_thenHalfUp() {
		PricingEngine half = PricingFixtures.flatEngine("0.50");
		assertThat(half.computePayout(bd("0.01"), bd("0"), bd("0")).toPlainString()).isEqualTo("0.01");
		assertThat(half.computePayout(bd("0.03"), bd("0"), bd("0")).toPlainString()).isEqualTo("0.02");
		assertThat(PricingFixtures.flatEngine("0.25").computePayout(bd("0.01"), bd("0"), bd("0")).toPlainString())
				.isEqualTo("0.00");
	}

	// Given an SNF whose unrounded value 8.495 sits below the 8.5 tier but rounds up to it
	// When an Intake is priced
	// Then the stored 2 dp SNF is 8.50 and the 1.05 tier applies (the lookup uses the rounded SNF, D3)
	@Test
	void reqFuncPrice3_givenSnfRoundingAcrossTierBoundary_whenPriced_thenRoundedSnfDrivesTier() {
		// LR 31.10, Fat 0: 31.10 / 4 = 7.775, + 0 + 0.72 = 8.495 -> 8.50 HALF_UP (unrounded it is below 8.5).
		// LR 31.08, Fat 0: 7.77 + 0.72 = 8.49 -> stays in the 8.0 tier.
		PricedIntake above = engine.price(bd("10"), bd("31.10"), bd("0"));
		PricedIntake below = engine.price(bd("10"), bd("31.08"), bd("0"));
		assertThat(above.snf().toPlainString()).isEqualTo("8.50");
		assertThat(below.snf().toPlainString()).isEqualTo("8.49");
		// Fat 0 is in the baseline tier (0.90): 10 x 90 x 0.90 x 1.05 = 850.50, and x 1.00 = 810.00
		assertThat(above.payout().toPlainString()).isEqualTo("850.50");
		assertThat(below.payout().toPlainString()).isEqualTo("810.00");
	}

	// Given 10 L, LR 30, Fat% 4.0
	// When the Intake is priced
	// Then NF 9.1000, SNF 9.10 and payout 1089.00 come back together, at the column scales
	@Test
	void reqFuncPrice3_givenWorkedIntake_whenPriced_thenAllThreeValues() {
		PricedIntake priced = engine.price(bd("10"), bd("30"), bd("4.0"));
		assertThat(priced.nf().toPlainString()).isEqualTo("9.1000");
		assertThat(priced.snf().toPlainString()).isEqualTo("9.10");
		assertThat(priced.payout().toPlainString()).isEqualTo("1089.00");
	}

	// Given inputs at exactly their column limits
	// When priced
	// Then they are accepted: Fat% 100, volume 99999999.99, LR 0, Fat% 0
	@Test
	void reqFuncPrice7_givenColumnLimits_whenPriced_thenAccepted() {
		assertThat(engine.price(bd("99999999.99"), bd("0"), bd("100")).payout().scale()).isEqualTo(2);
		assertThat(engine.price(bd("0.01"), bd("0.00"), bd("0")).nf().toPlainString()).isEqualTo("0.7200");
		assertThat(engine.computeNF(bd("9999.99"), bd("100")).toPlainString()).isEqualTo("2522.7175");
	}

	// Given trailing zeros beyond two decimals
	// When validated
	// Then they are ignored, so 1.500 and 10E+1 are accepted
	@Test
	void reqFuncPrice7_givenTrailingZeros_whenValidated_thenAccepted() {
		assertThat(engine.price(bd("1.500"), bd("30.000"), bd("4.00")).payout()).isNotNull();
		assertThat(engine.computePayout(bd("1E+1"), bd("4"), bd("9.1")).toPlainString()).isEqualTo("1089.00");
	}

	// Given missing, negative or over-range values, or more decimals than the column holds
	// When priced
	// Then each is rejected with the fixed message and the ClrSource is never reached
	@Test
	void reqFuncPrice7_givenInvalidInputs_whenPriced_thenRejectedBeforeAnyComputation() {
		CountingClr spy = new CountingClr();
		PricingEngine spied = PricingFixtures.engine(spy);
		List<Runnable> rejected = List.of(//
				() -> spied.price(null, bd("30"), bd("4")), //
				() -> spied.price(bd("10"), null, bd("4")), //
				() -> spied.price(bd("10"), bd("30"), null), //
				() -> spied.price(bd("0"), bd("30"), bd("4")), //
				() -> spied.price(bd("-1"), bd("30"), bd("4")), //
				() -> spied.price(bd("10"), bd("-0.01"), bd("4")), //
				() -> spied.price(bd("10"), bd("30"), bd("-0.01")), //
				() -> spied.price(bd("10"), bd("30"), bd("100.01")), //
				() -> spied.price(bd("10.001"), bd("30"), bd("4")), //
				() -> spied.price(bd("10"), bd("30.001"), bd("4")), //
				() -> spied.price(bd("10"), bd("30"), bd("4.001")), //
				() -> spied.price(bd("100000000"), bd("30"), bd("4")), //
				() -> spied.price(bd("10"), bd("10000"), bd("4")));
		rejected.forEach(PricingEngineTest::assertRejected);
		assertThat(spy.calls()).isZero();
	}

	// Given a derived SNF that would overflow snf_percent (DECIMAL(5,2))
	// When an Intake with LR 9999.99 is priced
	// Then it is rejected rather than stored truncated; LR 3000 still prices
	@Test
	void reqFuncPrice7_givenSnfOverflow_whenPriced_thenRejected() {
		assertRejected(() -> engine.price(bd("10"), bd("9999.99"), bd("4")));
		assertThat(engine.price(bd("10"), bd("3000"), bd("4")).snf().toPlainString()).isEqualTo("751.60");
		assertRejected(() -> engine.computePayout(bd("10"), bd("4"), bd("1000")));
		assertThat(engine.computePayout(bd("10"), bd("4"), bd("999.99"))).isNotNull();
	}

	// Given invalid inputs to the individual methods
	// When called
	// Then each rejects with the same fixed message
	@Test
	void reqFuncPrice7_givenInvalidInputs_whenIndividualMethodsCalled_thenRejected() {
		assertRejected(() -> engine.computeNF(null, bd("4")));
		assertRejected(() -> engine.computeNF(bd("30"), null));
		assertRejected(() -> engine.computeNF(bd("-1"), bd("4")));
		assertRejected(() -> engine.computeNF(bd("30"), bd("100.01")));
		assertRejected(() -> engine.computeSNF(null, bd("4")));
		assertRejected(() -> engine.computeSNF(bd("30.001"), bd("4")));
		assertRejected(() -> engine.computeSNF(bd("30"), bd("-1")));
		assertRejected(() -> engine.computePayout(null, bd("4"), bd("9")));
		assertRejected(() -> engine.computePayout(bd("0"), bd("4"), bd("9")));
		assertRejected(() -> engine.computePayout(bd("10.001"), bd("4"), bd("9")));
		assertRejected(() -> engine.computePayout(bd("10"), null, bd("9")));
		assertRejected(() -> engine.computePayout(bd("10"), bd("101"), bd("9")));
		assertRejected(() -> engine.computePayout(bd("10"), bd("4"), null));
		assertRejected(() -> engine.computePayout(bd("10"), bd("4"), bd("-0.01")));
		assertRejected(() -> engine.computePayout(bd("10"), bd("4"), bd("9.001")));
	}

	// Given a rejected payout input
	// When computePayout runs with a tier table that would fail the lookup
	// Then validation wins: IntakeValidationException, not the tier error (rejection precedes any lookup)
	@Test
	void reqFuncPrice7_givenInvalidVolumeAndUnmatchedTier_whenPayout_thenValidationFirst() {
		TierTable lowBaseline = new TierTable(List.of(PricingFixtures.tier("-5", "1")));
		PricingEngine strange = new PricingEngine(bd("1"), lowBaseline, lowBaseline, new LrTreatedAsClr());
		assertRejected(() -> strange.computePayout(bd("0"), bd("0"), bd("0")));
	}

	// Given an invalid engine configuration
	// When constructed
	// Then null parts and a non-positive base rate are refused
	@Test
	void reqFuncPrice4_givenBadConfiguration_whenConstructed_thenRejected() {
		TierTable fat = PricingFixtures.fatTiers();
		TierTable snf = PricingFixtures.snfTiers();
		ClrSource clr = new LrTreatedAsClr();
		assertThatThrownBy(() -> new PricingEngine(null, fat, snf, clr)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new PricingEngine(bd("90"), null, snf, clr)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new PricingEngine(bd("90"), fat, null, clr)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new PricingEngine(bd("90"), fat, snf, null)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new PricingEngine(bd("0"), fat, snf, clr))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(new PricingEngine(bd("0.01"), fat, snf, clr)).isNotNull();
	}

	// Given a different base rate and tiers
	// When the same Intake is priced
	// Then the payout follows the configuration, not a constant (REQ-FUNC-PRICE.4)
	@Test
	void reqFuncPrice4_givenOtherBaseRate_whenPriced_thenPayoutFollowsConfiguration() {
		PricingEngine cheaper = new PricingEngine(bd("45.00"), PricingFixtures.fatTiers(), PricingFixtures.snfTiers(),
				new LrTreatedAsClr());
		assertThat(cheaper.price(bd("10"), bd("30"), bd("4.0")).payout().toPlainString()).isEqualTo("544.50");
	}
}
