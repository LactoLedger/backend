package lk.lactoledger.common;

/** The one pagination rule of REQ-NF-PERF-1.4: page from 1, limit from 1 to 100. */
public record PageParams(int page, int limit) {

	public static final int MAX_LIMIT = 100;

	/** @throws InvalidRequestException when page is below 1 or limit is outside 1..100 */
	public static PageParams of(int page, int limit) {
		if (page < 1 || limit < 1 || limit > MAX_LIMIT) {
			throw new InvalidRequestException();
		}
		return new PageParams(page, limit);
	}

	/** Rows to skip. */
	public long offset() {
		return (long) (page - 1) * limit;
	}
}
