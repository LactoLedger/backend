package lk.lactoledger.intake;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Exactly one per Milk Intake Record, published inside the Intake transaction (ADR-0007 I3, REQ-FUNC-PRICE.8). It
 * carries what the SMS Receipt needs (REQ-FUNC-SMS.1). The Epic 7 consumer will be a
 * {@code @TransactionalEventListener(AFTER_COMMIT)} and {@code @Async} listener; this component never calls it.
 * Carries a mobile number and a balance, so toString prints only the class name.
 */
public record MilkIntakeRecordedEvent(String intakeId, String farmerId, String mobileNumber, BigDecimal volumeLiters,
		BigDecimal lr, BigDecimal fatPercent, BigDecimal snf, BigDecimal accumulatedBalance,
		LocalDateTime intakeTimestamp) {

	@Override
	public String toString() {
		return "MilkIntakeRecordedEvent";
	}
}
