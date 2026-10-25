package lk.lactoledger.collectioncenter;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.ResourceNotFoundException;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes Collection Centers (SRS Appendix B.2). Every method takes a CallerScope (ADR-0005, G3). Creating a
 * center is Admin-only (enforced in the service, ADR-0006 D5). Reads are own-center only (REQ-FUNC-AUTH.3), so a
 * center created through the API is invisible to its creator until it has an Admin (TBD-18, ADR-0006 addendum 4).
 */
@Repository
public class CollectionCenterRepository {

	private static final String INSERT = "INSERT INTO collection_center (collection_center_id, name, region) "
			+ "VALUES (:collectionCenterId, :name, :region)";
	private static final String FIND_BY_ID = "SELECT collection_center_id, name, region, disbursement_frequency FROM collection_center "
			+ "WHERE collection_center_id = :collectionCenterId AND collection_center_id = :scopeId";
	private static final String FIND_OWN = "SELECT collection_center_id, name, region, disbursement_frequency FROM collection_center "
			+ "WHERE collection_center_id = :scopeId ORDER BY name, collection_center_id LIMIT :limit OFFSET :offset";
	private static final String COUNT_OWN = "SELECT COUNT(*) FROM collection_center WHERE collection_center_id = :scopeId";

	private static final String FIND_FREQUENCY = "SELECT disbursement_frequency FROM collection_center "
			+ "WHERE collection_center_id = :scopeId";

	private static final String UPDATE_FREQUENCY = "UPDATE collection_center SET disbursement_frequency = :frequency "
			+ "WHERE collection_center_id = :scopeId";

	private static final RowMapper<CollectionCenter> ROW = (rs, n) -> new CollectionCenter(
			rs.getString("collection_center_id"), rs.getString("name"), rs.getString("region"),
			DisbursementFrequency.valueOf(rs.getString("disbursement_frequency")));

	private final JdbcClient jdbc;

	public CollectionCenterRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** @throws AccessDeniedException when the scope is not a Collection Center scope */
	public CollectionCenter insert(CallerScope scope, String name, String region) {
		if (!(scope instanceof CenterScope)) {
			throw new AccessDeniedException("Only a Collection Center caller may create a Collection Center");
		}
		String id = UUID.randomUUID().toString();
		jdbc.sql(INSERT).param("collectionCenterId", id).param("name", name).param("region", region).update();
		// A new center takes the column default (TBD-28), so the record can say it without a second read.
		return new CollectionCenter(id, name, region, DisbursementFrequency.MONTHLY);
	}

	/** The caller's own center only, so the page holds at most one row. @throws AccessDeniedException for other scopes */
	public Page<CollectionCenter> findPage(CallerScope scope, int page, int limit) {
		String centerId = centerId(scope);
		List<CollectionCenter> rows = jdbc.sql(FIND_OWN).param("scopeId", centerId).param("limit", limit)
				.param("offset", (long) (page - 1) * limit).query(ROW).list();
		long total = jdbc.sql(COUNT_OWN).param("scopeId", centerId).query(Long.class).single();
		return new Page<>(rows, total, page, limit);
	}

	/** Empty when the id is not the caller's own center or does not exist; the two cases are indistinguishable. */
	public Optional<CollectionCenter> findById(CallerScope scope, String collectionCenterId) {
		return jdbc.sql(FIND_BY_ID).param("collectionCenterId", collectionCenterId).param("scopeId", centerId(scope))
				.query(ROW).optional();
	}

	/** The caller's own center's Disbursement cadence (REQ-FUNC-DISB.11); empty when that center does not exist. */
	public Optional<DisbursementFrequency> findDisbursementFrequency(CallerScope scope) {
		return jdbc.sql(FIND_FREQUENCY).param("scopeId", centerId(scope))
				.query((rs, n) -> DisbursementFrequency.valueOf(rs.getString("disbursement_frequency"))).optional();
	}

	/**
	 * Sets the cadence of the caller's own center and nothing else (REQ-FUNC-DISB.11, ADR-0013 D2).
	 *
	 * @throws ResourceNotFoundException when the center does not exist
	 */
	public void updateDisbursementFrequency(CallerScope scope, DisbursementFrequency frequency) {
		int rows = jdbc.sql(UPDATE_FREQUENCY).param("frequency", frequency.name()).param("scopeId", centerId(scope))
				.update();
		if (rows != 1) {
			throw new ResourceNotFoundException();
		}
	}

	private static String centerId(CallerScope scope) {
		if (scope instanceof CenterScope center) {
			return center.collectionCenterId();
		}
		throw new AccessDeniedException("Only a Collection Center caller may read Collection Centers");
	}
}
