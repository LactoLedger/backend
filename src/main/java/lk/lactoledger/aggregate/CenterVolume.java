package lk.lactoledger.aggregate;

import java.math.BigDecimal;

public record CenterVolume(String collectionCenterId, String name, String region, BigDecimal totalVolumeLiters) {
}
