package lk.lactoledger.disbursement;

import java.math.BigDecimal;
import java.time.LocalDate;

import lk.lactoledger.collectioncenter.DisbursementFrequency;

/**
 * The Reversal Disbursement returned by POST /api/v1/disbursements/:id/reversal (SRS 4.3.4): the Disbursement fields plus
 * the id of the original. It never carries a file reference. toString prints no id and no amount.
 */
public record ReversalResponse(String disbursementId, String farmerId, String initiatingStaffId,
		DisbursementMethod method, BigDecimal amount, LocalDate date, DisbursementFrequency frequencyContext,
		DisbursementStatus status, String reversalOfDisbursementId) {

	@Override
	public String toString() {
		return "ReversalResponse";
	}
}
