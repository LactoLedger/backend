package lk.lactoledger.intake;

import java.time.LocalDateTime;
import java.util.List;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Read-only list of one Farmer's Milk Intake Records for the ACCESS export of a Data Subject request (ADR-0015 D6,
 * Invariant 9). The scope-taking sibling of IntakeRepository, which stays as it is, like FarmerIntakeTrendRepository.
 * The Farmer must belong to the caller's Collection Center. Fixed SQL, named parameters.
 */
@Repository
public class FarmerIntakeHistoryRepository {

	private static final String SQL = "SELECT i.intake_id, i.volume_liters, i.lr_clr, i.fat_percent, i.snf_percent, "
			+ "i.nf_value, i.payout_amount, i.intake_timestamp FROM milk_intake_record i "
			+ "JOIN farmer f ON f.farmer_id = i.farmer_id "
			+ "WHERE i.farmer_id = :farmerId AND f.collection_center_id = :scopeId "
			+ "ORDER BY i.intake_timestamp, i.intake_id";

	private static final RowMapper<IntakeHistoryRow> ROW = (rs, n) -> new IntakeHistoryRow(rs.getString("intake_id"),
			rs.getBigDecimal("volume_liters"), rs.getBigDecimal("lr_clr"), rs.getBigDecimal("fat_percent"),
			rs.getBigDecimal("snf_percent"), rs.getBigDecimal("nf_value"), rs.getBigDecimal("payout_amount"),
			rs.getObject("intake_timestamp", LocalDateTime.class));

	private final JdbcClient jdbc;

	public FarmerIntakeHistoryRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Every Milk Intake Record of the Farmer, oldest first. Not paginated: it is one part of one export document.
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public List<IntakeHistoryRow> findAllOfFarmer(CallerScope scope, String farmerId) {
		return jdbc.sql(SQL).param("farmerId", farmerId).param("scopeId", centerId(scope)).query(ROW).list();
	}

	private static String centerId(CallerScope scope) {
		if (scope instanceof CenterScope center) {
			return center.collectionCenterId();
		}
		throw new AccessDeniedException("The intake history export is for a Collection Center caller only");
	}
}
