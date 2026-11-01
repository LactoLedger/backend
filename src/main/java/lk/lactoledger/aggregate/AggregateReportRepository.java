package lk.lactoledger.aggregate;

import java.sql.Date;
import java.time.LocalDate;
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
 * Read-only sums per Collection Center for Aggregator Management (REQ-FUNC-AUTH.4, Invariant 9, ADR-0016 D5). The
 * inverse of the Farmer trend repositories: only an AggregateScope gets data. Every Collection Center is listed, with
 * zeros when it had no activity. The only GROUP BY is the Collection Center; no Farmer, Intake or Disbursement id is
 * selected. Fixed SQL, named parameters. Both queries use the same ORDER BY, so a page holds the same Centers in both.
 *
 * <p>A Disbursement belongs to the Collection Center of its Farmer (ADR-0005 G3, the join every Disbursement read
 * already uses; ADR-0016 D7). That mapping is the join through {@code farmer} in {@code PAYOUT_SQL} and nowhere else.
 */
@Repository
public class AggregateReportRepository {

	private static final String INTAKE_SQL = "SELECT c.collection_center_id, c.name, c.region, "
			+ "COALESCE(SUM(m.volume_liters), 0) AS volume_sum, COALESCE(SUM(m.fat_percent), 0) AS fat_sum, "
			+ "COALESCE(SUM(m.snf_percent), 0) AS snf_sum, COALESCE(SUM(m.payout_amount), 0) AS earned_sum, "
			+ "COUNT(m.intake_id) AS sample_count FROM collection_center c LEFT JOIN milk_intake_record m "
			+ "ON m.collection_center_id = c.collection_center_id AND m.intake_timestamp >= :from "
			+ "AND m.intake_timestamp < :to GROUP BY c.collection_center_id ORDER BY c.name, c.collection_center_id";

	private static final String PAYOUT_SQL = "SELECT c.collection_center_id, "
			+ "COALESCE(SUM(CASE WHEN d.reversal_of_disbursement_id IS NULL "
			+ "AND d.status IN ('CONFIRMED', 'DISPUTED', 'FLAGGED') THEN d.amount ELSE 0 END), 0) AS paid_sum, "
			+ "COALESCE(SUM(CASE WHEN d.reversal_of_disbursement_id IS NOT NULL "
			+ "AND d.status = 'CONFIRMED' THEN d.amount ELSE 0 END), 0) AS reversed_sum "
			+ "FROM collection_center c LEFT JOIN farmer f ON f.collection_center_id = c.collection_center_id "
			+ "LEFT JOIN disbursement d ON d.farmer_id = f.farmer_id AND d.disbursement_date >= :from "
			+ "AND d.disbursement_date < :to GROUP BY c.collection_center_id ORDER BY c.name, c.collection_center_id";

	private static final RowMapper<CenterVolumeQualityRow> INTAKE_ROW = (rs, n) -> new CenterVolumeQualityRow(
			rs.getString("collection_center_id"), rs.getString("name"), rs.getString("region"),
			rs.getBigDecimal("volume_sum"), rs.getBigDecimal("fat_sum"), rs.getBigDecimal("snf_sum"),
			rs.getBigDecimal("earned_sum"), rs.getLong("sample_count"));

	private static final RowMapper<CenterPayoutRow> PAYOUT_ROW = (rs, n) -> new CenterPayoutRow(
			rs.getString("collection_center_id"), rs.getBigDecimal("paid_sum"), rs.getBigDecimal("reversed_sum"));

	private final JdbcClient jdbc;

	public AggregateReportRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Volume, Fat%, SNF% and payout sums per Collection Center for Intakes in {@code [from, to)} (UTC), by name then id.
	 *
	 * @throws AccessDeniedException when the scope is not an AggregateScope
	 */
	public List<CenterVolumeQualityRow> findVolumeAndQuality(CallerScope scope, LocalDateTime from, LocalDateTime to) {
		requireAggregate(scope);
		return jdbc.sql(INTAKE_SQL).param("from", from).param("to", to).query(INTAKE_ROW).list();
	}

	/**
	 * Paid and reversed sums per Collection Center for Disbursement dates in {@code [from, to)}, by name then id.
	 *
	 * @throws AccessDeniedException when the scope is not an AggregateScope
	 */
	public List<CenterPayoutRow> findPayouts(CallerScope scope, LocalDate from, LocalDate to) {
		requireAggregate(scope);
		return jdbc.sql(PAYOUT_SQL).param("from", Date.valueOf(from)).param("to", Date.valueOf(to)).query(PAYOUT_ROW)
				.list();
	}

	private static void requireAggregate(CallerScope scope) {
		switch (scope) {
			case AggregateScope aggregate -> {
			}
			case CenterScope center -> throw new AccessDeniedException("The aggregate reports are for Aggregator Management only");
			case FarmerScope farmer -> throw new AccessDeniedException("The aggregate reports are for Aggregator Management only");
		}
	}
}
