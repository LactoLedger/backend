package lk.lactoledger.aggregate;

import java.math.BigDecimal;
import java.util.List;

/** {@code totalVolumeLiters} is over all Collection Centers; {@code centers} is one page. */
public record VolumeReport(PeriodView period, BigDecimal totalVolumeLiters, List<CenterVolume> centers) {
}
