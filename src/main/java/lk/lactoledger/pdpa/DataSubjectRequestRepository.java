package lk.lactoledger.pdpa;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.common.Page;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * SQL for data_subject_request (SRS Appendix B.11). There is no collection_center_id column: every statement reaches
 * the Collection Center through the Farmer join, so a request of another center is never visible or changeable
 * (ADR-0015 D5, Invariant 6 in this repository's numbering). Fixed SQL, named parameters. No personal data is selected.
 */
@Repository
public class DataSubjectRequestRepository {

	private static final String COLUMNS = "r.request_id, r.farmer_id, r.request_type, r.status, r.received_at, "
			+ "r.due_at, r.resolved_at, r.logged_by_staff_id, r.resolved_by_staff_id";
	private static final String FROM_SCOPED = " FROM data_subject_request r JOIN farmer f ON f.farmer_id = r.farmer_id ";
	private static final String SCOPE = "f.collection_center_id = :scopeId";

	private static final String INSERT = "INSERT INTO data_subject_request (request_id, farmer_id, request_type, "
			+ "status, received_at, due_at, logged_by_staff_id) "
			+ "VALUES (:requestId, :farmerId, :requestType, :status, :receivedAt, :dueAt, :loggedBy)";
	private static final String FIND_FOR_UPDATE = "SELECT " + COLUMNS + FROM_SCOPED
			+ "WHERE r.request_id = :requestId AND " + SCOPE + " FOR UPDATE OF r";
	private static final String COUNT_OPEN_OF_TYPE = "SELECT COUNT(*)" + FROM_SCOPED
			+ "WHERE r.farmer_id = :farmerId AND r.request_type = :requestType AND r.status = 'OPEN' AND " + SCOPE;
	private static final String PAGE = "SELECT " + COLUMNS + FROM_SCOPED + "WHERE r.status = :status AND " + SCOPE
			+ " ORDER BY r.due_at, r.request_id LIMIT :limit OFFSET :offset";
	private static final String COUNT = "SELECT COUNT(*)" + FROM_SCOPED + "WHERE r.status = :status AND " + SCOPE;
	/** Compare-and-set: only a request that is still OPEN moves, so a second writer changes nothing. */
	private static final String MARK_FULFILLED = "UPDATE data_subject_request r JOIN farmer f "
			+ "ON f.farmer_id = r.farmer_id SET r.status = 'FULFILLED', r.resolved_at = :resolvedAt, "
			+ "r.resolved_by_staff_id = :resolvedBy WHERE r.request_id = :requestId AND r.status = 'OPEN' AND " + SCOPE;

	private static final RowMapper<DataSubjectRequestRow> ROW = (rs, n) -> new DataSubjectRequestRow(
			rs.getString("request_id"), rs.getString("farmer_id"),
			DataSubjectRequestType.valueOf(rs.getString("request_type")),
			DataSubjectRequestStatus.valueOf(rs.getString("status")), rs.getObject("received_at", LocalDateTime.class),
			rs.getObject("due_at", LocalDateTime.class), rs.getObject("resolved_at", LocalDateTime.class),
			rs.getString("logged_by_staff_id"), rs.getString("resolved_by_staff_id"));

	private final JdbcClient jdbc;

	public DataSubjectRequestRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Inserts an OPEN request. The caller has locked the Farmer of its own center first, so the row is for a Farmer in
	 * scope.
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public void insert(CallerScope scope, DataSubjectRequestRow row) {
		centerId(scope);
		jdbc.sql(INSERT).param("requestId", row.requestId()).param("farmerId", row.farmerId())
				.param("requestType", row.requestType().name()).param("status", row.status().name())
				.param("receivedAt", row.receivedAt()).param("dueAt", row.dueAt())
				.param("loggedBy", row.loggedByStaffId()).update();
	}

	/**
	 * Locks and returns the request. Empty when it does not exist or its Farmer is in another center; the two cases are
	 * indistinguishable (ADR-0005 G5).
	 */
	public Optional<DataSubjectRequestRow> findForUpdate(CallerScope scope, String requestId) {
		return jdbc.sql(FIND_FOR_UPDATE).param("requestId", requestId).param("scopeId", centerId(scope)).query(ROW)
				.optional();
	}

	/** Whether the Farmer has an OPEN request of this type (the caller holds the Farmer lock). */
	public boolean existsOpen(CallerScope scope, String farmerId, DataSubjectRequestType type) {
		return jdbc.sql(COUNT_OPEN_OF_TYPE).param("farmerId", farmerId).param("requestType", type.name())
				.param("scopeId", centerId(scope)).query(Long.class).single() > 0;
	}

	/** One page of the center's requests with the given status, due date ascending then id. Page starts at 1. */
	public Page<DataSubjectRequestRow> findPage(CallerScope scope, DataSubjectRequestStatus status, int page,
			int limit) {
		String scopeId = centerId(scope);
		List<DataSubjectRequestRow> rows = jdbc.sql(PAGE).param("status", status.name()).param("scopeId", scopeId)
				.param("limit", limit).param("offset", (long) (page - 1) * limit).query(ROW).list();
		long total = jdbc.sql(COUNT).param("status", status.name()).param("scopeId", scopeId).query(Long.class)
				.single();
		return new Page<>(rows, total, page, limit);
	}

	/** @return the number of rows changed: 1, or 0 when the request is missing, out of scope or no longer OPEN */
	public int markFulfilled(CallerScope scope, String requestId, LocalDateTime resolvedAt, String resolvedByStaffId) {
		return jdbc.sql(MARK_FULFILLED).param("resolvedAt", resolvedAt).param("resolvedBy", resolvedByStaffId)
				.param("requestId", requestId).param("scopeId", centerId(scope)).update();
	}

	private static String centerId(CallerScope scope) {
		if (scope instanceof CenterScope center) {
			return center.collectionCenterId();
		}
		throw new AccessDeniedException("Only a Collection Center caller may use Data Subject requests");
	}
}
