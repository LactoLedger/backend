package lk.lactoledger.portal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.IntStream;

/**
 * The dashboard's time window (ADR-0014 D6): {@code months} UTC calendar months from {@code first}. The end is
 * exclusive: the first day of the month after the last one.
 */
public record DashboardWindow(YearMonth first, int months) {

	/** The window of {@code months} months ending with {@code current}. */
	public static DashboardWindow endingWith(YearMonth current, int months) {
		return new DashboardWindow(current.minusMonths(months - 1L), months);
	}

	/** Every month of the window, oldest first. */
	public List<YearMonth> monthList() {
		return IntStream.range(0, months).mapToObj(first::plusMonths).toList();
	}

	public LocalDate startDate() {
		return first.atDay(1);
	}

	public LocalDate endDateExclusive() {
		return first.plusMonths(months).atDay(1);
	}

	public LocalDateTime startTime() {
		return startDate().atStartOfDay();
	}

	public LocalDateTime endTimeExclusive() {
		return endDateExclusive().atStartOfDay();
	}
}
