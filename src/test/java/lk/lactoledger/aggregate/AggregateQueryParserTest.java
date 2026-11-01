package lk.lactoledger.aggregate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

import lk.lactoledger.common.InvalidRequestException;

import org.junit.jupiter.api.Test;

/** Query validation of the aggregate routes (REQ-FUNC-AUTH.4, ADR-0016 D3, D4). The clock is fixed. */
class AggregateQueryParserTest {

	private final AggregateQueryParser parser = new AggregateQueryParser(
			Clock.fixed(Instant.parse("2026-10-15T12:00:00Z"), ZoneOffset.UTC));

	private static Map<String, String[]> params(String... keyValues) {
		Map<String, String[]> map = new HashMap<>();
		for (int i = 0; i < keyValues.length; i += 2) {
			map.put(keyValues[i], new String[] { keyValues[i + 1] });
		}
		return map;
	}

	// Given no parameters
	// When parsed
	// Then the period is the current UTC month, page 1, limit 20
	@Test
	void reqFuncAuth4_givenNoParameters_whenParsed_thenCurrentUtcMonthAndDefaultPaging() {
		AggregateQuery query = parser.parse(Map.of());

		assertThat(query.period()).isEqualTo(new AggregatePeriod(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)));
		assertThat(query.page().page()).isEqualTo(1);
		assertThat(query.page().limit()).isEqualTo(20);
	}

	// Given from and to, inclusive
	// When parsed
	// Then the window is [from 00:00, to + 1 day 00:00)
	@Test
	void reqFuncAuth4_givenFromAndTo_whenParsed_thenHalfOpenWindow() {
		AggregatePeriod period = parser.parse(params("from", "2026-02-28", "to", "2026-02-28")).period();

		assertThat(period.startTime()).hasToString("2026-02-28T00:00");
		assertThat(period.endTimeExclusive()).hasToString("2026-03-01T00:00");
	}

	// Given exactly MAX_RANGE_DAYS days and one more
	// When parsed
	// Then 366 days is accepted and 367 is rejected
	@Test
	void reqFuncAuth4_givenRangeAtAndOverMax_whenParsed_thenBoundaryExact() {
		assertThat(parser.parse(params("from", "2026-01-01", "to", "2027-01-01")).period()).isNotNull();
		assertThatThrownBy(() -> parser.parse(params("from", "2026-01-01", "to", "2027-01-02")))
				.isInstanceOf(InvalidRequestException.class);
	}

	// Given bad input
	// When parsed
	// Then each is an InvalidRequestException
	@Test
	void reqFuncAuth4_givenBadInput_whenParsed_thenInvalidRequest() {
		for (Map<String, String[]> bad : java.util.List.of(params("from", "2026-13-01"), params("from", "yesterday"),
				params("to", "2026-10-1"), params("from", ""), params("from", "2026-10-02", "to", "2026-10-01"),
				params("page", "0"), params("page", "x"), params("limit", "101"), params("limit", "0"),
				params("collectionCenterId", "x"), params("farmerId", "x"), params("sort", "name"))) {
			assertThatThrownBy(() -> parser.parse(bad)).isInstanceOf(InvalidRequestException.class);
		}
		Map<String, String[]> repeated = new HashMap<>();
		repeated.put("from", new String[] { "2026-10-01", "2026-10-02" });
		assertThatThrownBy(() -> parser.parse(repeated)).isInstanceOf(InvalidRequestException.class);
	}
}
