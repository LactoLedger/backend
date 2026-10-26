package lk.lactoledger.pdpa;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.junit.jupiter.api.Test;

/** The 21-day rule and the overdue rule (REQ-FUNC-PDPA.3, REQ-NF-SEC-3.6, ADR-0015 D18). Plain JUnit and jqwik. */
class DsrDeadlinesTest {

	private static final LocalDateTime RECEIVED = LocalDateTime.of(2026, 11, 2, 6, 0, 0);
	private static final LocalDateTime DUE = LocalDateTime.of(2026, 11, 23, 6, 0, 0);

	@Provide
	Arbitrary<LocalDateTime> instants() {
		return Arbitraries.longs().between(0, 4_000_000_000L).map(s -> LocalDateTime.of(2000, 1, 1, 0, 0).plusSeconds(s));
	}

	// Given a request received on 2 November
	// When the due date is computed
	// Then it is exactly 21 days later, to the second
	@Test
	void reqFuncPdpa3_givenReceivedInstant_whenComputingDueAt_thenExactlyTwentyOneDaysLater() {
		assertThat(DsrDeadlines.dueAt(RECEIVED)).isEqualTo(DUE);
		assertThat(DsrDeadlines.RESPONSE_DAYS).isEqualTo(21);
	}

	// Given any received instant
	// When the due date is computed
	// Then it is exactly 21 * 24 hours later
	@Property(tries = 300)
	void reqFuncPdpa3_givenAnyInstant_whenComputingDueAt_thenExactlyTwentyOneDaysOfSeconds(
			@ForAll("instants") LocalDateTime received) {
		assertThat(java.time.Duration.between(received, DsrDeadlines.dueAt(received)).getSeconds())
				.isEqualTo(21L * 24 * 3600);
	}

	// Given an OPEN request due at Day 21
	// When now is a second before, exactly at, and a second after the due date
	// Then it is overdue only strictly after the due date
	@Test
	void reqNfSec36_givenOpenRequest_whenNowAroundDueAt_thenOverdueOnlyStrictlyAfter() {
		assertThat(DsrDeadlines.isOverdue(DataSubjectRequestStatus.OPEN, DUE, DUE.minusSeconds(1))).isFalse();
		assertThat(DsrDeadlines.isOverdue(DataSubjectRequestStatus.OPEN, DUE, DUE)).isFalse();
		assertThat(DsrDeadlines.isOverdue(DataSubjectRequestStatus.OPEN, DUE, DUE.plusSeconds(1))).isTrue();
	}

	// Given a FULFILLED request long past its due date
	// When asked whether it is overdue or due soon
	// Then never: only OPEN requests can be late
	@Test
	void reqNfSec36_givenFulfilledRequest_whenAskedOverdueOrDueSoon_thenNever() {
		assertThat(DsrDeadlines.isOverdue(DataSubjectRequestStatus.FULFILLED, DUE, DUE.plusDays(90))).isFalse();
		assertThat(DsrDeadlines.isDueSoon(DataSubjectRequestStatus.FULFILLED, DUE, DUE.minusDays(1), 3)).isFalse();
	}

	// Given an OPEN request due at Day 21 and a window of 3 days
	// When now is 4 days before, exactly 3 days before, at the due date and after it
	// Then it is due soon from exactly 3 days before until the due date, and not after (then it is overdue)
	@Test
	void reqNfSec36_givenWindowOfThreeDays_whenNowMoves_thenDueSoonOnlyInsideTheWindow() {
		assertThat(DsrDeadlines.isDueSoon(DataSubjectRequestStatus.OPEN, DUE, DUE.minusDays(4), 3)).isFalse();
		assertThat(DsrDeadlines.isDueSoon(DataSubjectRequestStatus.OPEN, DUE, DUE.minusDays(3), 3)).isTrue();
		assertThat(DsrDeadlines.isDueSoon(DataSubjectRequestStatus.OPEN, DUE, DUE, 3)).isTrue();
		assertThat(DsrDeadlines.isDueSoon(DataSubjectRequestStatus.OPEN, DUE, DUE.plusSeconds(1), 3)).isFalse();
		assertThat(DsrDeadlines.isDueSoon(DataSubjectRequestStatus.OPEN, DUE, DUE.minusDays(3).minusSeconds(1), 3))
				.isFalse();
	}

	// Given any received instant and any offset in seconds
	// When overdue is asked at received + 21 days + offset
	// Then it is true exactly when the offset is positive
	@Property(tries = 400)
	void reqNfSec36_givenAnyInstantAndOffset_whenAskingOverdue_thenTrueExactlyForPositiveOffset(
			@ForAll("instants") LocalDateTime received,
			@ForAll @net.jqwik.api.constraints.LongRange(min = -100000, max = 100000) long offset) {
		LocalDateTime due = DsrDeadlines.dueAt(received);
		assertThat(DsrDeadlines.isOverdue(DataSubjectRequestStatus.OPEN, due, due.plusSeconds(offset)))
				.isEqualTo(offset > 0);
	}
}
