package lk.lactoledger.disbursement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import lk.lactoledger.collectioncenter.DisbursementFrequency;

/**
 * One Disbursement as the list and detail reads show it (TBD-39). {@code createdAt} is nullable in the schema. No file
 * reference is carried: neither the Proof of Payment nor the justification. Never printed: it holds an amount.
 */
public record DisbursementView(String disbursementId, String farmerId, String initiatingStaffId,
		DisbursementMethod method, BigDecimal amount, LocalDate date, DisbursementFrequency frequencyContext,
		DisbursementStatus status, String disputeReason, String reversalOfDisbursementId,
		String reversedByDisbursementId, LocalDateTime createdAt) {

	@Override
	public String toString() {
		return "DisbursementView";
	}
}
