package lk.lactoledger.pdpa;

import java.util.List;

/** The requests that need attention: already overdue, and due within the window (ADR-0015 D7). Ids only. */
public record OverdueReport(List<String> overdueIds, List<String> dueSoonIds) {

	public boolean isEmpty() {
		return overdueIds.isEmpty() && dueSoonIds.isEmpty();
	}
}
