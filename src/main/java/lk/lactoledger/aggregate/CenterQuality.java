package lk.lactoledger.aggregate;

import java.math.BigDecimal;

/** The averages are {@code null} when the Collection Center had no Intake in the period. */
public record CenterQuality(String collectionCenterId, String name, String region, BigDecimal averageFatPercent,
		BigDecimal averageSnfPercent) {
}
