package lk.lactoledger.pdpa;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.junit.jupiter.api.Test;

/** The pure selection of the daily check (REQ-NF-SEC-3.6, ADR-0015 D7, D18). Plain JUnit and jqwik. */
class OverdueSelectorTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 20, 6, 0, 0);

	private static OpenRequest open(String id, LocalDateTime due) {
		return new OpenRequest(id, DataSubjectRequestStatus.OPEN, due);
	}

	// Given requests that are overdue, exactly due now, due in 2 days, in 3 days, in 4 days, plus a FULFILLED one
	// When selected with a 3-day window
	// Then the overdue and due-soon lists hold the right ids, each ordered by due date then id, and the FULFILLED one
	//      appears nowhere
	@Test
	void reqNfSec36_givenMixedRequests_whenSelecting_thenOverdueAndDueSoonSeparatedAndOrdered() {
		List<OpenRequest> requests = List.of(open("d-in-4", NOW.plusDays(4)), open("c-in-3", NOW.plusDays(3)),
				open("b-in-2", NOW.plusDays(2)), open("a-now", NOW), open("z-late", NOW.minusSeconds(1)),
				open("y-late", NOW.minusDays(5)),
				new OpenRequest("done", DataSubjectRequestStatus.FULFILLED, NOW.minusDays(30)));

		OverdueReport report = OverdueSelector.select(requests, NOW, 3);

		assertThat(report.overdueIds()).containsExactly("y-late", "z-late");
		assertThat(report.dueSoonIds()).containsExactly("a-now", "b-in-2", "c-in-3");
		assertThat(report.isEmpty()).isFalse();
	}

	// Given no requests, or only requests far from their due date
	// When selected
	// Then the report is empty
	@Test
	void reqNfSec36_givenNothingDue_whenSelecting_thenEmptyReport() {
		assertThat(OverdueSelector.select(List.of(), NOW, 3).isEmpty()).isTrue();
		assertThat(OverdueSelector.select(List.of(open("far", NOW.plusDays(10))), NOW, 3).isEmpty()).isTrue();
	}

	// Given a window of 0 days
	// When selected
	// Then only a request due exactly now is due soon
	@Test
	void reqNfSec36_givenZeroDayWindow_whenSelecting_thenOnlyExactlyDueNow() {
		OverdueReport report = OverdueSelector.select(List.of(open("now", NOW), open("later", NOW.plusSeconds(1))),
				NOW, 0);
		assertThat(report.dueSoonIds()).containsExactly("now");
	}

	@Provide
	Arbitrary<List<OpenRequest>> requests() {
		Arbitrary<OpenRequest> one = Arbitraries.integers().between(-30 * 24 * 3600, 30 * 24 * 3600)
				.flatMap(offset -> Arbitraries.of(DataSubjectRequestStatus.values())
						.map(status -> new OpenRequest(java.util.UUID.randomUUID().toString(), status,
								NOW.plusSeconds(offset))));
		return one.list().ofMaxSize(25);
	}

	// Given any requests and any window
	// When selected
	// Then the lists are disjoint, hold only OPEN requests, and agree with the single-request rules
	@Property(tries = 300)
	void reqNfSec36_givenAnyRequests_whenSelecting_thenListsAgreeWithRules(@ForAll("requests") List<OpenRequest> requests,
			@ForAll @net.jqwik.api.constraints.IntRange(min = 0, max = 10) int days) {
		OverdueReport report = OverdueSelector.select(requests, NOW, days);

		List<String> expectedOverdue = new ArrayList<>();
		List<String> expectedSoon = new ArrayList<>();
		requests.stream().sorted(java.util.Comparator.comparing(OpenRequest::dueAt).thenComparing(OpenRequest::requestId))
				.forEach(r -> {
					if (DsrDeadlines.isOverdue(r.status(), r.dueAt(), NOW)) {
						expectedOverdue.add(r.requestId());
					}
					if (DsrDeadlines.isDueSoon(r.status(), r.dueAt(), NOW, days)) {
						expectedSoon.add(r.requestId());
					}
				});
		assertThat(report.overdueIds()).containsExactlyElementsOf(expectedOverdue);
		assertThat(report.dueSoonIds()).containsExactlyElementsOf(expectedSoon);
		assertThat(java.util.Collections.disjoint(report.overdueIds(), report.dueSoonIds())).isTrue();
	}
}
