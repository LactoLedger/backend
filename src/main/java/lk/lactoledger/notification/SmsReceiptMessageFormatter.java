package lk.lactoledger.notification;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import lk.lactoledger.intake.MilkIntakeRecordedEvent;

/**
 * Builds the plain ASCII SMS Receipt body (REQ-FUNC-SMS.1, SRS 4.4 notes: brand name inside the body). BigDecimal
 * only (Invariant 1). The longest possible body for the column domain (volume DECIMAL(10,2), balance DECIMAL(15,2))
 * is far below the 621 character gateway limit. Prints and logs nothing.
 * ASSUMPTION A2: the label is "LR" because TBD-01 (LR vs CLR) is open.
 */
final class SmsReceiptMessageFormatter {

	private static final int SCALE = 2;
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm", Locale.ENGLISH)
			.withZone(ZoneId.of("Asia/Colombo"));

	private SmsReceiptMessageFormatter() {
	}

	static String format(MilkIntakeRecordedEvent event) {
		return "LactoLedger: Milk received " + amount(event.volumeLiters()) + "L, LR " + amount(event.lr()) + ", Fat "
				+ amount(event.fatPercent()) + "%, SNF " + amount(event.snf()) + "%. Balance Rs "
				+ amount(event.accumulatedBalance()) + ". " + TIME.format(event.intakeTimestamp());
	}

	private static String amount(BigDecimal value) {
		return value.setScale(SCALE, RoundingMode.HALF_UP).toPlainString();
	}
}
