package lk.lactoledger.aggregate;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** The queried UTC calendar days, both ends inclusive (ADR-0016 D3). The query window is half-open: [from, to + 1 day). */
public record AggregatePeriod(LocalDate from, LocalDate to) {

	public LocalDateTime startTime() {
		return from.atStartOfDay();
	}

	public LocalDateTime endTimeExclusive() {
		return endDateExclusive().atStartOfDay();
	}

	public LocalDate endDateExclusive() {
		return to.plusDays(1);
	}
}
