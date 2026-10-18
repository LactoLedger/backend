package lk.lactoledger.intake;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One Milk Intake Record ready to insert, every value already at its column scale (ADR-0007 I6). */
public record NewIntake(String farmerId, BigDecimal volumeLiters, BigDecimal lr, BigDecimal fatPercent,
		BigDecimal snf, BigDecimal nf, BigDecimal payoutAmount, LocalDateTime intakeTimestamp) {
}
