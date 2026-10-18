package lk.lactoledger.pricing;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared test configuration. The numbers are the illustrative placeholders of SRS Appendix C.2 (not DAPH-sourced,
 * TBD-02) plus the baseline tier each axis needs (D2).
 */
final class PricingFixtures {

	static final BigDecimal BASE_RATE = bd("90.00");

	private PricingFixtures() {
	}

	static BigDecimal bd(String value) {
		return new BigDecimal(value);
	}

	static TierTable fatTiers() {
		return new TierTable(List.of(tier("0", "0.90"), tier("3.0", "1.00"), tier("3.5", "1.05"), tier("4.0", "1.10")));
	}

	static TierTable snfTiers() {
		return new TierTable(List.of(tier("0", "0.90"), tier("8.0", "1.00"), tier("8.5", "1.05"), tier("9.0", "1.10")));
	}

	static PricingTier tier(String minThreshold, String multiplier) {
		return new PricingTier(bd(minThreshold), bd(multiplier));
	}

	static PricingEngine engine() {
		return new PricingEngine(BASE_RATE, fatTiers(), snfTiers(), new LrTreatedAsClr());
	}

	static PricingEngine engine(ClrSource clrSource) {
		return new PricingEngine(BASE_RATE, fatTiers(), snfTiers(), clrSource);
	}

	/** An engine whose rate and flat tiers make rounding visible: payout = volume x rate. */
	static PricingEngine flatEngine(String baseRate) {
		TierTable flat = new TierTable(List.of(tier("0", "1")));
		return new PricingEngine(bd(baseRate), flat, flat, new LrTreatedAsClr());
	}

	/** A ClrSource spy: counts calls and passes the value through. */
	static final class CountingClr implements ClrSource {

		private final AtomicInteger calls = new AtomicInteger();

		@Override
		public BigDecimal toClr(BigDecimal enteredLr) {
			calls.incrementAndGet();
			return enteredLr;
		}

		int calls() {
			return calls.get();
		}
	}
}
