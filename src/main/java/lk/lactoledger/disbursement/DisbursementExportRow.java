package lk.lactoledger.disbursement;

import java.math.BigDecimal;
import java.time.LocalDate;

import lk.lactoledger.collectioncenter.DisbursementFrequency;

/**
 * One Disbursement of a Farmer as the ACCESS export of a Data Subject request shows it (ADR-0015 D6): amount, method,
 * date, cadence, status and the link to the original for a Reversal. It never carries the Proof of Payment or Reversal
 * justification file reference, the dispute reason or the initiating staff id. Prints only its class name.
 */
public record DisbursementExportRow(String disbursementId, DisbursementMethod method, BigDecimal amount,
		LocalDate date, DisbursementFrequency frequencyContext, DisbursementStatus status,
		String reversalOfDisbursementId) {

	@Override
	public String toString() {
		return "DisbursementExportRow";
	}
}
