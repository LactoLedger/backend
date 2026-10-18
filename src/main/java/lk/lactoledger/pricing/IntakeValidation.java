package lk.lactoledger.pricing;

import java.math.BigDecimal;

/**
 * Input checks for the PricingEngine (REQ-FUNC-PRICE.7, D3). A value is rejected, never truncated, if it is null,
 * out of its domain, has more decimals than its column, or overflows it. Limits mirror Appendix B.4: volume
 * DECIMAL(10,2) and positive, lr_clr DECIMAL(6,2), fat_percent DECIMAL(5,2) in [0,100], snf_percent DECIMAL(5,2).
 */
final class IntakeValidation {

	private static final int INPUT_SCALE = 2;
	private static final BigDecimal VOLUME_MAX = new BigDecimal("99999999.99");
	private static final BigDecimal LR_MAX = new BigDecimal("9999.99");
	private static final BigDecimal FAT_MAX = new BigDecimal("100");
	private static final BigDecimal SNF_MAX = new BigDecimal("999.99");

	private IntakeValidation() {
	}

	static void volume(BigDecimal volumeLiters) {
		require(nonNegative(volumeLiters) && volumeLiters.signum() > 0 && fits(volumeLiters, VOLUME_MAX));
	}

	static void lr(BigDecimal lr) {
		require(nonNegative(lr) && fits(lr, LR_MAX));
	}

	static void fat(BigDecimal fatPercent) {
		require(nonNegative(fatPercent) && fits(fatPercent, FAT_MAX));
	}

	static void snf(BigDecimal snfPercent) {
		require(nonNegative(snfPercent) && fits(snfPercent, SNF_MAX));
	}

	private static boolean nonNegative(BigDecimal value) {
		return value != null && value.signum() >= 0;
	}

	/** At most two decimals (trailing zeros ignored) and not above the column maximum. */
	private static boolean fits(BigDecimal value, BigDecimal max) {
		return value.stripTrailingZeros().scale() <= INPUT_SCALE && value.compareTo(max) <= 0;
	}

	private static void require(boolean valid) {
		if (!valid) {
			throw new IntakeValidationException();
		}
	}
}
