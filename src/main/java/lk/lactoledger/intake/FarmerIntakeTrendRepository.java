package lk.lactoledger.intake;

import java.time.LocalDateTime;
import java.util.List;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Read-only monthly sums of one Farmer's own Milk Intake Records for the Farmer Portal dashboard (REQ-FUNC-PORTAL.4, .5,
 * Invariant 9, ADR-0014 D10). The scope-taking sibling of IntakeRepository, which stays as it is. One table, one
 * Farmer: the WHERE clause is the Farmer's id plus the date range, there is no JOIN, and the only GROUP BY is the month.
 * Fixed SQL, named parameters.
 */
@Repository
public class FarmerIntakeTrendRepository {

	private static final String SQL = "SELECT DATE_FORMAT(intake_timestamp, '%Y-%m') AS month_bucket, "
			+ "SUM(volume_liters) AS volume_sum, SUM(fat_percent) AS fat_sum, SUM(snf_percent) AS snf_sum, "
			+ "SUM(payout_amount) AS payout_sum, COUNT(*) AS intake_count FROM milk_intake_record "
			+ "WHERE farmer_id = :scopeId AND intake_timestamp >= :from AND intake_timestamp < :to "
			+ "GROUP BY DATE_FORMAT(intake_timestamp, '%Y-%m')";

	private static final RowMapper<IntakeTrendRow> ROW = (rs, n) -> new IntakeTrendRow(rs.getString("month_bucket"),
			rs.getBigDecimal("volume_sum"), rs.getBigDecimal("fat_sum"), rs.getBigDecimal("snf_sum"),
			rs.getBigDecimal("payout_sum"), rs.getLong("intake_count"));

	private final JdbcClient jdbc;

	public FarmerIntakeTrendRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * The Farmer's own monthly sums for Intakes in {@code [from, to)} (UTC). Months with no Intake are not returned.
	 *
	 * @throws AccessDeniedException when the scope is not a FarmerScope
	 */
	public List<IntakeTrendRow> findMonthly(CallerScope scope, LocalDateTime from, LocalDateTime to) {
		return jdbc.sql(SQL).param("scopeId", farmerId(scope)).param("from", from).param("to", to).query(ROW).list();
	}

	private static String farmerId(CallerScope scope) {
		return switch (scope) {
			case FarmerScope farmer -> farmer.farmerId();
			case CenterScope center -> throw new AccessDeniedException("The intake trend is for a Farmer only");
			case AggregateScope aggregate -> throw new AccessDeniedException("The intake trend is for a Farmer only");
		};
	}
}
