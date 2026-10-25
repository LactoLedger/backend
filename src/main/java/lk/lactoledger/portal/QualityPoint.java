package lk.lactoledger.portal;

import java.math.BigDecimal;

/**
 * One month of the quality trend (REQ-FUNC-PORTAL.4): the simple average Fat% and SNF% per Intake, scale 2, or
 * {@code null} when the month has no Intake (ADR-0014 D8).
 */
public record QualityPoint(String month, BigDecimal averageFatPercent, BigDecimal averageSnfPercent) {

	@Override
	public String toString() {
		return "QualityPoint";
	}
}
