package lk.lactoledger.aggregate;

import java.math.BigDecimal;

public record CenterPayout(String collectionCenterId, String name, String region, BigDecimal earnedAmount,
		BigDecimal paidAmount, BigDecimal reversedAmount) {
}
