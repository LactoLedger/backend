package lk.lactoledger.pdpa;

import java.time.LocalDateTime;

/** What the daily check needs of a request: its id, status and due date. No Farmer, no personal data. */
public record OpenRequest(String requestId, DataSubjectRequestStatus status, LocalDateTime dueAt) {
}
