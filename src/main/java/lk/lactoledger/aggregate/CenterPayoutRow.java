package lk.lactoledger.aggregate;

import java.math.BigDecimal;

/** One Collection Center's paid and reversed totals over the period (same status rules as the Farmer dashboard). */
public record CenterPayoutRow(String collectionCenterId, BigDecimal paidSum, BigDecimal reversedSum) {
}
