package lk.lactoledger.intake;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Exactly one per Milk Intake Record, published inside the Intake transaction (ADR-0007 I3, REQ-FUNC-PRICE.8). It
 * carries what the SMS Receipt needs (REQ-FUNC-SMS.1). The SMS consumer in {@code notification} is a
 * {@code @TransactionalEventListener(AFTER_COMMIT)} and {@code @Async} listener (ADR-0009); this component never calls it.
 * Carries a mobile number and a balance, so toString prints only the class name.
 */
public record MilkIntakeRecordedEvent(String intakeId, String farmerId, String mobileNumber, BigDecimal volumeLiters,
		BigDecimal lr, BigDecimal fatPercent, BigDecimal snf, BigDecimal accumulatedBalance,
		Instant intakeTimestamp) {

	@Override
	public String toString() {
		return "MilkIntakeRecordedEvent";
	}
}
