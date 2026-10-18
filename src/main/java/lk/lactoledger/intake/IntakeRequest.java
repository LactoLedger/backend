package lk.lactoledger.intake;

import java.math.BigDecimal;

/**
 * The body of POST /api/v1/intakes (SRS 4.3.4). Nothing else is bound, so a client cannot supply nf, snf, the payout or
 * a timestamp (INV-01: no manual override); unknown JSON fields are ignored (ADR-0007 I4).
 */
public record IntakeRequest(String farmerId, String collectionCenterId, BigDecimal volumeLiters, BigDecimal lr,
		BigDecimal fatPercent) {
}
