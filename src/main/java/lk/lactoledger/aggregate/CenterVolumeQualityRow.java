package lk.lactoledger.aggregate;

import java.math.BigDecimal;

/**
 * One Collection Center's sums over the period, straight from the database: volume, Fat%, SNF% and payout totals and
 * the number of samples behind them. No per-record field.
 */
public record CenterVolumeQualityRow(String collectionCenterId, String name, String region, BigDecimal volumeSum,
		BigDecimal fatSum, BigDecimal snfSum, BigDecimal earnedSum, long sampleCount) {
}
