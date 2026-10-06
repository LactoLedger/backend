package lk.lactoledger.collectioncenter;

import java.util.List;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.StaffRole;
import lk.lactoledger.common.Page;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Lists the Staff/Admin accounts of the caller's own Collection Center (SRS Appendix B.3, Appendix E.3). The SQL
 * selects only the four directory columns and never the credential column (ADR-0004); an arch test keeps it so.
 */
@Repository
public class StaffDirectoryRepository {

	private static final String FROM = " FROM collection_center_staff WHERE collection_center_id = :scopeId "
			+ "AND collection_center_id = :collectionCenterId";
	private static final String PAGE = "SELECT staff_id, username, role, collection_center_id" + FROM
			+ " ORDER BY username, staff_id LIMIT :limit OFFSET :offset";
	private static final String COUNT = "SELECT COUNT(*)" + FROM;

	private static final RowMapper<StaffAccountView> ROW = (rs, n) -> new StaffAccountView(rs.getString("staff_id"),
			rs.getString("username"), StaffRole.valueOf(rs.getString("role")), rs.getString("collection_center_id"));

	private final JdbcClient jdbc;

	public StaffDirectoryRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Both the scope's center and the requested center must match, so another center's id yields an empty page.
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public Page<StaffAccountView> findPage(CallerScope scope, String collectionCenterId, int page, int limit) {
		if (!(scope instanceof CenterScope center)) {
			throw new AccessDeniedException("Only a Collection Center caller may list Staff/Admin accounts");
		}
		List<StaffAccountView> rows = jdbc.sql(PAGE).param("scopeId", center.collectionCenterId())
				.param("collectionCenterId", collectionCenterId).param("limit", limit)
				.param("offset", (long) (page - 1) * limit).query(ROW).list();
		long total = jdbc.sql(COUNT).param("scopeId", center.collectionCenterId())
				.param("collectionCenterId", collectionCenterId).query(Long.class).single();
		return new Page<>(rows, total, page, limit);
	}
}
