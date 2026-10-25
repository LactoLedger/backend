package lk.lactoledger.portal;

import java.math.BigDecimal;

/** One month of the earnings trend (REQ-FUNC-PORTAL.4, ADR-0014 D9): earned, paid and reversed amounts, scale 2. */
public record EarningsPoint(String month, BigDecimal earnedAmount, BigDecimal paidAmount, BigDecimal reversedAmount) {

	@Override
	public String toString() {
		return "EarningsPoint";
	}
}
