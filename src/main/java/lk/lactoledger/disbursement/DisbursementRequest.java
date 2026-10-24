package lk.lactoledger.disbursement;

import java.math.BigDecimal;
import java.time.LocalDate;

import lk.lactoledger.collectioncenter.DisbursementFrequency;

/**
 * The body of POST /api/v1/disbursements (SRS 4.3.4). Nothing else is bound: the status, the staff id and the Proof of
 * Payment reference are never client input. Unknown JSON fields are ignored. toString prints no id and no amount.
 */
public record DisbursementRequest(String farmerId, DisbursementMethod method, BigDecimal amount, LocalDate date,
		DisbursementFrequency frequencyContext) {

	@Override
	public String toString() {
		return "DisbursementRequest";
	}
}
