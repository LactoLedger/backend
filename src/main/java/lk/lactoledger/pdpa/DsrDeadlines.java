package lk.lactoledger.pdpa;

import java.time.LocalDateTime;

/**
 * The 21-day rule of Constraint 3 (REQ-FUNC-PDPA.3, REQ-NF-SEC-3.6) in one place (ADR-0015 D18). All instants are
 * server UTC {@link LocalDateTime} values from the injected Clock, never client-supplied. A request is overdue only when
 * {@code now} is strictly after the due date: a request fulfilled exactly at {@code due_at} is on time.
 */
public final class DsrDeadlines {

	/** Constraint 3: a substantive response within 21 days of the request. */
	public static final int RESPONSE_DAYS = 21;

	private DsrDeadlines() {
	}

	/** {@code received_at} plus 21 days; the only place where {@code due_at} is computed. */
	public static LocalDateTime dueAt(LocalDateTime receivedAt) {
		return receivedAt.plusDays(RESPONSE_DAYS);
	}

	/** OPEN and {@code now} strictly after the due date. */
	public static boolean isOverdue(DataSubjectRequestStatus status, LocalDateTime dueAt, LocalDateTime now) {
		return status == DataSubjectRequestStatus.OPEN && now.isAfter(dueAt);
	}

	/** OPEN, not overdue yet, and due within {@code days} days from {@code now} (the boundary day counts). */
	public static boolean isDueSoon(DataSubjectRequestStatus status, LocalDateTime dueAt, LocalDateTime now, int days) {
		return status == DataSubjectRequestStatus.OPEN && !now.isAfter(dueAt) && !dueAt.isAfter(now.plusDays(days));
	}
}
