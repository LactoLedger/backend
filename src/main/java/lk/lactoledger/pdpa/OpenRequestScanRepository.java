package lk.lactoledger.pdpa;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The one read the daily check needs: every OPEN request across all Collection Centers, id and due date only (ADR-0015
 * D7). The check is a system job with no caller, so it cannot take a CallerScope. Like SmsReceiptRepository, this class
 * is package-private on purpose: being package-private means nothing outside lk.lactoledger.pdpa can call it, which the
 * compiler enforces, so no architecture-test exemption is needed. It selects no Farmer and no personal data.
 */
@Repository
class OpenRequestScanRepository {

	private static final String SQL = "SELECT request_id, due_at FROM data_subject_request WHERE status = 'OPEN' "
			+ "ORDER BY due_at, request_id";

	private final JdbcClient jdbc;

	OpenRequestScanRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	List<OpenRequest> findAllOpen() {
		return jdbc.sql(SQL).query((rs, n) -> new OpenRequest(rs.getString("request_id"),
				DataSubjectRequestStatus.OPEN, rs.getObject("due_at", LocalDateTime.class))).list();
	}
}
