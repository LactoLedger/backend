package lk.lactoledger.pricing;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One tier of a Rule 3 lookup: a value at or above {@code minThreshold} (until the next tier starts) earns
 * {@code multiplier}. Both values are environment-configurable placeholders (REQ-FUNC-PRICE.4, TBD-02).
 */
public record PricingTier(BigDecimal minThreshold, BigDecimal multiplier) {

	public PricingTier {
		Objects.requireNonNull(minThreshold, "minThreshold");
		Objects.requireNonNull(multiplier, "multiplier");
		if (multiplier.signum() <= 0) {
			throw new IllegalArgumentException("Tier multiplier must be positive");
		}
	}
}
