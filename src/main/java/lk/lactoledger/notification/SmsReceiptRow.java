package lk.lactoledger.notification;

import java.math.BigDecimal;

/** The values of one sms_receipt row (SRS Appendix B.7), copied from the event. Carries a number and a balance. */
record SmsReceiptRow(String intakeId, String farmerId, String mobileNumber, BigDecimal volumeLiters, BigDecimal lr,
		BigDecimal fatPercent, BigDecimal snf, BigDecimal accumulatedBalance) {

	@Override
	public String toString() {
		return "SmsReceiptRow";
	}
}
