package lk.lactoledger.disbursement;

import java.math.BigDecimal;
import java.time.LocalDate;

import lk.lactoledger.collectioncenter.DisbursementFrequency;

/** A validated Disbursement ready to insert as INITIATED; the amount is at scale 2. toString prints no id and no amount. */
public record NewDisbursement(String farmerId, String initiatingStaffId, DisbursementMethod method,
		BigDecimal amount, LocalDate date, DisbursementFrequency frequencyContext) {

	@Override
	public String toString() {
		return "NewDisbursement";
	}
}
