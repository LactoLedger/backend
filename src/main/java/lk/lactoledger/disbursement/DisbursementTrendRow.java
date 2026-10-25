package lk.lactoledger.disbursement;

import java.math.BigDecimal;

/**
 * One month of a Farmer's own Disbursements (REQ-FUNC-PORTAL.4): {@code paid} is the sum of original Disbursements whose
 * Ledger decrease has been applied, {@code reversed} the sum of Reversal Disbursements. {@code month} is {@code YYYY-MM}.
 * Carries amounts, so it prints only its class name.
 */
public record DisbursementTrendRow(String month, BigDecimal paid, BigDecimal reversed) {

	@Override
	public String toString() {
		return "DisbursementTrendRow";
	}
}
