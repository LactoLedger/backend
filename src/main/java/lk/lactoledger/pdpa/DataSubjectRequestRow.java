package lk.lactoledger.pdpa;

import java.time.LocalDateTime;

/** One row of data_subject_request (SRS Appendix B.11). Ids and timestamps only: no personal data. */
public record DataSubjectRequestRow(String requestId, String farmerId, DataSubjectRequestType requestType,
		DataSubjectRequestStatus status, LocalDateTime receivedAt, LocalDateTime dueAt, LocalDateTime resolvedAt,
		String loggedByStaffId, String resolvedByStaffId) {

	DataSubjectRequestView toView() {
		return new DataSubjectRequestView(requestId, farmerId, requestType, status, receivedAt, dueAt, resolvedAt);
	}

	DataSubjectRequestListItem toListItem(boolean overdue) {
		return new DataSubjectRequestListItem(requestId, farmerId, requestType, status, receivedAt, dueAt, resolvedAt,
				overdue);
	}
}
