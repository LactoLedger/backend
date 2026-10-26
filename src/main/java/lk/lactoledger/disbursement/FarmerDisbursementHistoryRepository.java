package lk.lactoledger.disbursement;

import java.util.List;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.collectioncenter.DisbursementFrequency;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Read-only list of one Farmer's Disbursements for the ACCESS export of a Data Subject request (ADR-0015 D6,
 * Invariant 9). The scope-taking sibling of DisbursementRepository, which stays as it is, like
 * FarmerDisbursementTrendRepository. The Farmer must belong to the caller's Collection Center. It selects no file
 * reference and no dispute reason. Fixed SQL, named parameters.
 */
@Repository
public class FarmerDisbursementHistoryRepository {

	private static final String SQL = "SELECT d.disbursement_id, d.method, d.amount, d.disbursement_date, "
			+ "d.frequency_context, d.status, d.reversal_of_disbursement_id FROM disbursement d "
			+ "JOIN farmer f ON f.farmer_id = d.farmer_id "
			+ "WHERE d.farmer_id = :farmerId AND f.collection_center_id = :scopeId "
			+ "ORDER BY d.disbursement_date, d.disbursement_id";

	private static final RowMapper<DisbursementExportRow> ROW = (rs, n) -> new DisbursementExportRow(
			rs.getString("disbursement_id"), DisbursementMethod.valueOf(rs.getString("method")),
			rs.getBigDecimal("amount"), rs.getDate("disbursement_date").toLocalDate(),
			DisbursementFrequency.valueOf(rs.getString("frequency_context")),
			DisbursementStatus.valueOf(rs.getString("status")), rs.getString("reversal_of_disbursement_id"));

	private final JdbcClient jdbc;

	public FarmerDisbursementHistoryRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Every Disbursement of the Farmer, oldest first. Not paginated: it is one part of one export document.
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public List<DisbursementExportRow> findAllOfFarmer(CallerScope scope, String farmerId) {
		return jdbc.sql(SQL).param("farmerId", farmerId).param("scopeId", centerId(scope)).query(ROW).list();
	}

	private static String centerId(CallerScope scope) {
		if (scope instanceof CenterScope center) {
			return center.collectionCenterId();
		}
		throw new AccessDeniedException("The disbursement history export is for a Collection Center caller only");
	}
}
