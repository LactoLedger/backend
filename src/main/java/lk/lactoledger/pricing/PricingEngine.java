package lk.lactoledger.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Pure NF, SNF and payout computation (Appendix C.1 and C.2, REQ-FUNC-PRICE.1 to .5 and .7). All arithmetic is
 * BigDecimal (Invariant 1); there is no state beyond the constructor arguments, so identical inputs give identical
 * outputs. The base rate and both tier tables are configuration passed in, never constants here (REQ-FUNC-PRICE.4).
 *
 * <p>
 * D3: NF is rounded to 4 dp (nf_value), SNF to 2 dp (snf_percent), payout to 2 dp (payout_amount), all HALF_UP. The
 * payout is rounded once, at the end. The SNF tier lookup uses the rounded 2 dp SNF, so a stored record reproduces
 * its own payout. Inputs are rejected, not truncated, if they exceed their column (see {@link IntakeValidation}).
 */
public final class PricingEngine {

	/** Rule 1 and Rule 2b constants (Appendix C.1). */
	private static final BigDecimal LR_COEFFICIENT = new BigDecimal("0.25");
	private static final BigDecimal FAT_COEFFICIENT = new BigDecimal("0.22");
	private static final BigDecimal INTERCEPT = new BigDecimal("0.72");
	private static final BigDecimal CLR_DIVISOR = new BigDecimal("4");

	private static final int NF_SCALE = 4;
	private static final int SNF_SCALE = 2;
	private static final int PAYOUT_SCALE = 2;

	private final BigDecimal baseRatePerLiter;
	private final TierTable fatTiers;
	private final TierTable snfTiers;
	private final ClrSource clrSource;

	public PricingEngine(BigDecimal baseRatePerLiter, TierTable fatTiers, TierTable snfTiers, ClrSource clrSource) {
		this.baseRatePerLiter = Objects.requireNonNull(baseRatePerLiter, "baseRatePerLiter");
		this.fatTiers = Objects.requireNonNull(fatTiers, "fatTiers");
		this.snfTiers = Objects.requireNonNull(snfTiers, "snfTiers");
		this.clrSource = Objects.requireNonNull(clrSource, "clrSource");
		if (baseRatePerLiter.signum() <= 0) {
			throw new IllegalArgumentException("Base rate per liter must be positive");
		}
	}

	/** Rule 1: NF = 0.25 x LR + 0.22 x Fat% + 0.72, scale 4. */
	public BigDecimal computeNF(BigDecimal lr, BigDecimal fatPercent) {
		IntakeValidation.lr(lr);
		IntakeValidation.fat(fatPercent);
		return nf(lr, fatPercent);
	}

	/**
	 * Rule 2b: SNF% = CLR / 4 + 0.22 x Fat% + 0.72, rounded to 2 dp. TBD-01: whether the entered LR is already a CLR is
	 * unresolved, so the CLR comes from the {@link ClrSource} seam rather than being assumed here.
	 */
	public BigDecimal computeSNF(BigDecimal enteredLr, BigDecimal fatPercent) {
		IntakeValidation.lr(enteredLr);
		IntakeValidation.fat(fatPercent);
		return snf(enteredLr, fatPercent);
	}

	public BigDecimal fatMultiplier(BigDecimal fatPercent) {
		return fatTiers.multiplierFor(fatPercent);
	}

	public BigDecimal snfMultiplier(BigDecimal snfPercent) {
		return snfTiers.multiplierFor(snfPercent);
	}

	/**
	 * Rule 3: volume x base rate x Fat multiplier x SNF multiplier, scale 2. Every input is checked before any tier
	 * lookup (REQ-FUNC-PRICE.7). {@code snfPercent} must be a 2 dp SNF as returned by {@link #computeSNF}; one too large
	 * for snf_percent is rejected rather than stored truncated.
	 */
	public BigDecimal computePayout(BigDecimal volumeLiters, BigDecimal fatPercent, BigDecimal snfPercent) {
		IntakeValidation.volume(volumeLiters);
		IntakeValidation.fat(fatPercent);
		IntakeValidation.snf(snfPercent);
		return volumeLiters.multiply(baseRatePerLiter).multiply(fatMultiplier(fatPercent))
				.multiply(snfMultiplier(snfPercent)).setScale(PAYOUT_SCALE, RoundingMode.HALF_UP);
	}

	/**
	 * NF, SNF and payout for one Intake. All three inputs are validated first; a rejected Intake performs no NF, SNF or
	 * payout computation and never reaches the {@link ClrSource} (REQ-FUNC-PRICE.7).
	 */
	public PricedIntake price(BigDecimal volumeLiters, BigDecimal lr, BigDecimal fatPercent) {
		IntakeValidation.volume(volumeLiters);
		IntakeValidation.lr(lr);
		IntakeValidation.fat(fatPercent);
		BigDecimal snf = snf(lr, fatPercent);
		return new PricedIntake(nf(lr, fatPercent), snf, computePayout(volumeLiters, fatPercent, snf));
	}

	private static BigDecimal nf(BigDecimal lr, BigDecimal fatPercent) {
		return LR_COEFFICIENT.multiply(lr).add(FAT_COEFFICIENT.multiply(fatPercent)).add(INTERCEPT)
				.setScale(NF_SCALE, RoundingMode.HALF_UP);
	}

	private BigDecimal snf(BigDecimal enteredLr, BigDecimal fatPercent) {
		BigDecimal clr = clrSource.toClr(enteredLr);
		return clr.divide(CLR_DIVISOR).add(FAT_COEFFICIENT.multiply(fatPercent)).add(INTERCEPT)
				.setScale(SNF_SCALE, RoundingMode.HALF_UP);
	}
}
