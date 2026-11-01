package lk.lactoledger.aggregate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;

import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.PageParams;

import org.springframework.stereotype.Component;

/**
 * Validates the query string of the three aggregate routes (ADR-0016 D3, D4): only {@code from}, {@code to},
 * {@code page} and {@code limit} are accepted, so a {@code collectionCenterId} or {@code farmerId} is a 400 and is never
 * silently ignored. The period defaults to the current UTC month.
 */
@Component
public class AggregateQueryParser {

	/** ASSUMPTION (TBD-38): the longest period a request may ask for, in days. */
	static final int MAX_RANGE_DAYS = 366;

	private static final Set<String> ALLOWED = Set.of("from", "to", "page", "limit");
	private static final String DEFAULT_PAGE = "1";
	private static final String DEFAULT_LIMIT = "20";

	private final Clock clock;

	public AggregateQueryParser(Clock clock) {
		this.clock = clock;
	}

	/**
	 * @throws InvalidRequestException for an unknown or repeated parameter, a bad date, from after to, a range over
	 *                                 MAX_RANGE_DAYS, or bad paging
	 */
	public AggregateQuery parse(Map<String, String[]> parameters) {
		if (!ALLOWED.containsAll(parameters.keySet())) {
			throw new InvalidRequestException();
		}
		YearMonth current = YearMonth.from(clock.instant().atOffset(ZoneOffset.UTC));
		LocalDate from = date(parameters, "from", current.atDay(1));
		LocalDate to = date(parameters, "to", current.atEndOfMonth());
		requireValidRange(from, to);
		return new AggregateQuery(new AggregatePeriod(from, to),
				PageParams.of(integer(parameters, "page", DEFAULT_PAGE), integer(parameters, "limit", DEFAULT_LIMIT)));
	}

	private static void requireValidRange(LocalDate from, LocalDate to) {
		if (from.isAfter(to) || ChronoUnit.DAYS.between(from, to) + 1 > MAX_RANGE_DAYS) {
			throw new InvalidRequestException();
		}
	}

	private static LocalDate date(Map<String, String[]> parameters, String name, LocalDate fallback) {
		String value = single(parameters, name, null);
		try {
			return value == null ? fallback : LocalDate.parse(value);
		}
		catch (DateTimeParseException e) {
			throw new InvalidRequestException();
		}
	}

	private static int integer(Map<String, String[]> parameters, String name, String fallback) {
		try {
			return Integer.parseInt(single(parameters, name, fallback));
		}
		catch (NumberFormatException e) {
			throw new InvalidRequestException();
		}
	}

	private static String single(Map<String, String[]> parameters, String name, String fallback) {
		String[] values = parameters.get(name);
		if (values == null) {
			return fallback;
		}
		if (values.length != 1) {
			throw new InvalidRequestException();
		}
		return values[0];
	}
}
