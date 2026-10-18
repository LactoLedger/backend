package lk.lactoledger.intake;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * The created Milk Intake Record: exactly the Appendix B.4 attributes (REQ-FUNC-PRICE.6), no balance and no mobile
 * number. Decimals are JSON numbers at their column scales (volume, lr, fat, snf and payout 2 dp, nf 4 dp), ADR-0007 I4.
 */
public record IntakeResponse(String intakeId, String farmerId, String collectionCenterId, BigDecimal volumeLiters,
		BigDecimal lr, BigDecimal fatPercent, BigDecimal snf, BigDecimal nf, BigDecimal payoutAmount,
		LocalDateTime intakeTimestamp) {
}
