package lk.lactoledger.pricing;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * An immutable, gap-free tier lookup for one axis (Fat% or SNF%), Appendix C.2 (REQ-FUNC-PRICE.5).
 *
 * <p>
 * D2 (TBD-02 assumption): the whole valid input range must be covered, so the lowest tier is a baseline whose minimum
 * threshold is {@code <= 0}. The illustrative 3.0/3.5/4.0 and 8.0/8.5/9.0 thresholds alone would leave Fat% below 3.0
 * and SNF% below 8.0 without a tier; a table that does not start at or below zero is refused at construction. The real
 * DAPH baseline tier is still unknown (TBD-02, TBD-04).
 */
public final class TierTable {

	private final List<PricingTier> tiers;

	/** Sorts ascending, then rejects an empty list, duplicate thresholds and a lowest threshold above zero. */
	public TierTable(List<PricingTier> tiers) {
		List<PricingTier> sorted = sortedCopy(tiers);
		requireDistinctThresholds(sorted);
		requireBaselineTier(sorted);
		this.tiers = sorted;
	}

	/**
	 * The multiplier of the highest tier whose minimum threshold is {@code <= value}; a value exactly on a boundary takes
	 * that tier, not the one below (Appendix C.2).
	 *
	 * @throws IllegalStateException if no tier matches: a tier-configuration error, not a client error
	 */
	public BigDecimal multiplierFor(BigDecimal value) {
		Objects.requireNonNull(value, "value");
		BigDecimal matched = null;
		for (PricingTier tier : tiers) {
			if (value.compareTo(tier.minThreshold()) >= 0) {
				matched = tier.multiplier();
			}
		}
		if (matched == null) {
			throw new IllegalStateException("Value falls below the lowest configured pricing tier");
		}
		return matched;
	}

	/** The tiers in ascending threshold order. */
	public List<PricingTier> tiers() {
		return tiers;
	}

	private static List<PricingTier> sortedCopy(List<PricingTier> tiers) {
		Objects.requireNonNull(tiers, "tiers");
		if (tiers.isEmpty()) {
			throw new IllegalArgumentException("A tier table needs at least one tier");
		}
		return tiers.stream().sorted(Comparator.comparing(PricingTier::minThreshold)).toList();
	}

	private static void requireDistinctThresholds(List<PricingTier> sorted) {
		for (int i = 1; i < sorted.size(); i++) {
			if (sorted.get(i).minThreshold().compareTo(sorted.get(i - 1).minThreshold()) == 0) {
				throw new IllegalArgumentException("Duplicate tier threshold");
			}
		}
	}

	private static void requireBaselineTier(List<PricingTier> sorted) {
		if (sorted.get(0).minThreshold().signum() > 0) {
			throw new IllegalArgumentException("The lowest tier threshold must be <= 0 so every valid value has a tier");
		}
	}
}
