package lk.lactoledger.pdpa;

import java.time.LocalDateTime;

/** One item of GET /api/v1/pdpa/requests: the request record plus the derived overdue flag; no personal data. */
public record DataSubjectRequestListItem(String requestId, String farmerId, DataSubjectRequestType requestType,
		DataSubjectRequestStatus status, LocalDateTime receivedAt, LocalDateTime dueAt, LocalDateTime resolvedAt,
		boolean overdue) {
}
