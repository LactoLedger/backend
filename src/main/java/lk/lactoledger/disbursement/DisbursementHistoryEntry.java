package lk.lactoledger.disbursement;

import java.math.BigDecimal;
import java.time.LocalDate;

import lk.lactoledger.collectioncenter.DisbursementFrequency;

/**
 * One entry of GET /api/v1/disbursements/:id/history (SRS 4.3.4). The dispute reason is set only on the ORIGINAL and the
 * link to the original only on the REVERSAL. It carries no file reference and no timestamp. toString prints no id and
 * no amount.
 */
public record DisbursementHistoryEntry(HistoryRole role, String disbursementId, String farmerId,
		String initiatingStaffId, DisbursementMethod method, BigDecimal amount, LocalDate date,
		DisbursementFrequency frequencyContext, DisbursementStatus status, String disputeReason,
		String reversalOfDisbursementId) {

	@Override
	public String toString() {
		return "DisbursementHistoryEntry";
	}
}
