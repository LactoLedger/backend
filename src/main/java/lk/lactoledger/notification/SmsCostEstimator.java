package lk.lactoledger.notification;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Estimates what a number of SMS messages costs at the configured rate (REQ-FUNC-PDPA.7, ADR-0015 D28). A pure
 * calculation, a seam for later reporting: nothing calls it at runtime and nothing is automated. BigDecimal only, scale 2
 * (LKR cents), HALF_UP.
 */
public final class SmsCostEstimator {

	public static final int SCALE = 2;
	public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

	private final BigDecimal costPerMessageLkr;

	public SmsCostEstimator(SmsCostProperties properties) {
		this.costPerMessageLkr = properties.costPerMessageLkr();
	}

	/** The cost in LKR of {@code messageCount} messages, at scale 2. A negative count is rejected. */
	public BigDecimal estimate(long messageCount) {
		if (messageCount < 0) {
			throw new IllegalArgumentException("messageCount must not be negative");
		}
		return costPerMessageLkr.multiply(BigDecimal.valueOf(messageCount)).setScale(SCALE, ROUNDING);
	}
}
