package lk.lactoledger.disbursement;

import java.math.BigDecimal;
import java.time.LocalDate;

import lk.lactoledger.collectioncenter.DisbursementFrequency;

/**
 * The Disbursement returned by POST /api/v1/disbursements (SRS 4.3.4). The amount is a JSON number at scale 2. It never
 * carries the Proof of Payment file reference. toString prints no id and no amount.
 */
public record DisbursementResponse(String disbursementId, String farmerId, String initiatingStaffId,
		DisbursementMethod method, BigDecimal amount, LocalDate date, DisbursementFrequency frequencyContext,
		DisbursementStatus status) {

	@Override
	public String toString() {
		return "DisbursementResponse";
	}
}
