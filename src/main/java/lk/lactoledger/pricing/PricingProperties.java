package lk.lactoledger.pricing;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Rule 3 configuration (REQ-FUNC-PRICE.4): base rate and the Fat% and SNF% tiers, read from PRICING_* variables.
 * Fails fast at startup; the messages name the property and variable, never a value.
 *
 * <p>
 * TBD-02 / TBD-04: every value is an illustrative placeholder, not DAPH data. D2 (TBD-02 assumption): each axis needs a
 * baseline tier with minimum 0 (the {@code _0_} variables), enforced by {@link TierTable}. The tier count per axis is
 * fixed by the indexed list in application.yml; adding a tier means two more variables and one more yml entry.
 */
@ConfigurationProperties("lactoledger.pricing")
public record PricingProperties(BigDecimal baseRatePerLiter, List<TierEntry> fatTiers, List<TierEntry> snfTiers) {

	private static final String FAT = "lactoledger.pricing.fat-tiers (PRICING_FAT_TIER_*)";
	private static final String SNF = "lactoledger.pricing.snf-tiers (PRICING_SNF_TIER_*)";

	/** One tier as configured: a minimum threshold and the multiplier it earns. */
	public record TierEntry(BigDecimal minThreshold, BigDecimal multiplier) {
	}

	public PricingProperties {
		if (baseRatePerLiter == null || baseRatePerLiter.signum() <= 0) {
			throw new IllegalStateException(
					"lactoledger.pricing.base-rate-per-liter (PRICING_BASE_RATE_PER_LITER) must be set and positive");
		}
		table(FAT, fatTiers);
		table(SNF, snfTiers);
	}

	public TierTable fatTable() {
		return table(FAT, fatTiers);
	}

	public TierTable snfTable() {
		return table(SNF, snfTiers);
	}

	private static TierTable table(String name, List<TierEntry> entries) {
		if (entries == null || entries.isEmpty() || entries.stream().anyMatch(PricingProperties::incomplete)) {
			throw new IllegalStateException(name + " must list at least one tier, each with a minimum and a multiplier");
		}
		try {
			return new TierTable(entries.stream().map(e -> new PricingTier(e.minThreshold(), e.multiplier())).toList());
		}
		catch (IllegalArgumentException invalid) {
			throw new IllegalStateException(name + " is invalid: " + invalid.getMessage(), invalid);
		}
	}

	private static boolean incomplete(TierEntry entry) {
		return entry == null || entry.minThreshold() == null || entry.multiplier() == null;
	}
}
