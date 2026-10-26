package lk.lactoledger.pdpa;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

/**
 * The pure selection of the daily check (ADR-0015 D7, D18): given requests and {@code now}, which are overdue and
 * which are due within {@code dueSoonDays}. Both lists are ordered by due date, then id. Takes no clock and no
 * database, so it is tested on its own.
 */
public final class OverdueSelector {

	private static final Comparator<OpenRequest> BY_DUE = Comparator.comparing(OpenRequest::dueAt)
			.thenComparing(OpenRequest::requestId);

	private OverdueSelector() {
	}

	public static OverdueReport select(List<OpenRequest> requests, LocalDateTime now, int dueSoonDays) {
		List<OpenRequest> ordered = requests.stream().sorted(BY_DUE).toList();
		return new OverdueReport(
				ids(ordered, r -> DsrDeadlines.isOverdue(r.status(), r.dueAt(), now)),
				ids(ordered, r -> DsrDeadlines.isDueSoon(r.status(), r.dueAt(), now, dueSoonDays)));
	}

	private static List<String> ids(List<OpenRequest> ordered, java.util.function.Predicate<OpenRequest> filter) {
		return ordered.stream().filter(filter).map(OpenRequest::requestId).toList();
	}
}
