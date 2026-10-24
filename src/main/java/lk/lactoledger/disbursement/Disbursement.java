package lk.lactoledger.disbursement;

import java.math.BigDecimal;
import java.time.LocalDate;

import lk.lactoledger.collectioncenter.DisbursementFrequency;

/**
 * The read model of one Disbursement row (SRS Appendix B.6). The Proof of Payment file reference is deliberately not
 * part of it. toString prints no id and no amount.
 */
public record Disbursement(String disbursementId, String farmerId, String initiatingStaffId,
		DisbursementMethod method, BigDecimal amount, LocalDate date, DisbursementFrequency frequencyContext,
		DisbursementStatus status) {

	public DisbursementResponse toResponse() {
		return new DisbursementResponse(disbursementId, farmerId, initiatingStaffId, method, amount, date,
				frequencyContext, status);
	}

	@Override
	public String toString() {
		return "Disbursement";
	}
}
