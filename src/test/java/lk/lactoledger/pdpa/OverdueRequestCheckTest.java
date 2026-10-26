package lk.lactoledger.pdpa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * The daily check with a fixed Clock and a fake repository (REQ-NF-SEC-3.6, ADR-0015 D7). Plain JUnit: no Spring context,
 * no database. Traceability (SRS Appendix F): TC-BB-PDPA-12.
 */
@ExtendWith(OutputCaptureExtension.class)
class OverdueRequestCheckTest {

	private static final Instant NOW = Instant.parse("2026-11-20T06:00:00Z");
	private static final LocalDateTime NOW_LOCAL = LocalDateTime.of(2026, 11, 20, 6, 0, 0);

	private final OpenRequestScanRepository repository = mock(OpenRequestScanRepository.class);

	private OverdueRequestCheck check(int dueSoonDays) {
		return new OverdueRequestCheck(repository, new PdpaProperties(null, dueSoonDays),
				Clock.fixed(NOW, ZoneOffset.UTC));
	}

	private static OpenRequest open(String id, LocalDateTime due) {
		return new OpenRequest(id, DataSubjectRequestStatus.OPEN, due);
	}

	// Given an overdue request, one due in 2 days and one due in 10 days
	// When the scheduled method runs at the fixed time
	// Then one WARN line names the overdue and the due-soon request ids with counts, not the far one, and nothing else
	@Test
	void reqNfSec36_givenOverdueAndDueSoon_whenRunning_thenOneWarnWithIdsAndCountsOnly(CapturedOutput output) {
		when(repository.findAllOpen()).thenReturn(List.of(open("late-id", NOW_LOCAL.minusDays(1)),
				open("soon-id", NOW_LOCAL.plusDays(2)), open("far-id", NOW_LOCAL.plusDays(10))));

		check(3).run();

		String log = output.getAll();
		assertThat(log).contains("WARN").contains("Data Subject requests need attention").contains("overdue=1")
				.contains("late-id").contains("dueSoon=1").contains("soon-id").doesNotContain("far-id");
		List<String> lines = log.lines().filter(l -> l.contains("need attention")).toList();
		assertThat(lines).hasSize(1);
		assertThat(lines.get(0)).doesNotContainIgnoringCase("farmer").doesNotContain("v1:");
	}

	// Given nothing overdue or due soon
	// When the check runs
	// Then nothing is logged and the report is empty
	@Test
	void reqNfSec36_givenNothingDue_whenRunning_thenNoLogLine(CapturedOutput output) {
		when(repository.findAllOpen()).thenReturn(List.of(open("far-id", NOW_LOCAL.plusDays(10))));

		OverdueReport report = check(3).check(NOW_LOCAL);

		assertThat(report.isEmpty()).isTrue();
		assertThat(output.getAll()).doesNotContain("need attention");
	}

	// Given the same requests
	// When the check is called with different instants
	// Then the report follows the instant given, not the wall clock (a pure method with a movable now)
	@Test
	void reqNfSec36_givenMovableNow_whenChecking_thenReportFollowsTheInstant() {
		when(repository.findAllOpen()).thenReturn(List.of(open("r", NOW_LOCAL.plusDays(2))));
		OverdueRequestCheck check = check(3);

		assertThat(check.check(NOW_LOCAL).dueSoonIds()).containsExactly("r");
		assertThat(check.check(NOW_LOCAL.plusDays(2).plusSeconds(1)).overdueIds()).containsExactly("r");
		assertThat(check.check(NOW_LOCAL.minusDays(5)).isEmpty()).isTrue();
	}
}
