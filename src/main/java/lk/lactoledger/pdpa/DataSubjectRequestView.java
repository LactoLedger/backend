package lk.lactoledger.pdpa;

import java.time.LocalDateTime;

/**
 * The request record returned by POST /api/v1/pdpa/requests (SRS 4.3.4). Timestamps are server UTC. The staff ids are
 * not part of the response.
 */
public record DataSubjectRequestView(String requestId, String farmerId, DataSubjectRequestType requestType,
		DataSubjectRequestStatus status, LocalDateTime receivedAt, LocalDateTime dueAt, LocalDateTime resolvedAt) {
}
