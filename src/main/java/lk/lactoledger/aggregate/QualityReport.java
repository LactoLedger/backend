package lk.lactoledger.aggregate;

import java.math.BigDecimal;
import java.util.List;

/** The averages are over all Collection Centers (total sum divided by total count), {@code null} with no Intake. */
public record QualityReport(PeriodView period, BigDecimal averageFatPercent, BigDecimal averageSnfPercent,
		List<CenterQuality> centers) {
}
