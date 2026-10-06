package lk.lactoledger.inquiry;

import java.util.List;

/** One page of rows plus the total, for the {@code meta} block of SRS 4.3.2. */
public record Page<T>(List<T> rows, long total, int page, int limit) {

	public long totalPages() {
		return (total + limit - 1) / limit;
	}
}
