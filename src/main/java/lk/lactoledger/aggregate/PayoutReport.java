package lk.lactoledger.aggregate;

import java.math.BigDecimal;
import java.util.List;

/** Earned, paid and reversed are shown side by side and never netted (ADR-0016 D6). Totals are over all Centers. */
public record PayoutReport(PeriodView period, BigDecimal earnedAmount, BigDecimal paidAmount, BigDecimal reversedAmount,
		List<CenterPayout> centers) {
}
