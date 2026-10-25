package lk.lactoledger.intake;

import java.math.BigDecimal;

/**
 * One month of a Farmer's own Milk Intake Records, as sums (REQ-FUNC-PORTAL.4). {@code month} is {@code YYYY-MM} in
 * UTC. The Fat% and SNF% are sums, not averages: the average is taken in Java with an explicit scale and rounding.
 * Carries volumes and amounts, so it prints only its class name.
 */
public record IntakeTrendRow(String month, BigDecimal totalVolumeLiters, BigDecimal fatPercentSum,
		BigDecimal snfPercentSum, BigDecimal payoutSum, long intakeCount) {

	@Override
	public String toString() {
		return "IntakeTrendRow";
	}
}
