package lk.lactoledger.notification;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One SMS Receipt as the Farmer sees it in receipt history (REQ-FUNC-PORTAL.2). The mobile number is left out on
 * purpose. {@code lrClr} is shown to the Farmer as "LR" (ADR-0009, TBD-01). Carries a balance, so it prints only its
 * class name.
 */
public record ReceiptHistoryRow(String intakeId, BigDecimal volumeLiters, BigDecimal lrClr, BigDecimal fatPercent,
		BigDecimal snfPercent, BigDecimal accumulatedLedgerBalance, LocalDateTime deliveryTimestamp) {

	@Override
	public String toString() {
		return "ReceiptHistoryRow";
	}
}
