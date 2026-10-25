package lk.lactoledger.disbursement;

import java.sql.Date;
import java.time.LocalDate;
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
 * Read-only monthly sums of one Farmer's own Disbursements for the Farmer Portal dashboard (REQ-FUNC-PORTAL.4, .5,
 * Invariant 9, ADR-0014 D9, D10). The scope-taking sibling of DisbursementRepository, which stays as it is. Paid is an
 * original Disbursement in CONFIRMED, DISPUTED or FLAGGED (its Ledger decrease was applied and a flag does not undo it);
 * reversed is a CONFIRMED Reversal Disbursement. INITIATED and PROOF_UPLOADED count nowhere. One table, one Farmer: no
 * JOIN, and the only GROUP BY is the month. Fixed SQL, named parameters.
 */
@Repository
public class FarmerDisbursementTrendRepository {

	private static final String SQL = "SELECT DATE_FORMAT(disbursement_date, '%Y-%m') AS month_bucket, "
			+ "COALESCE(SUM(CASE WHEN reversal_of_disbursement_id IS NULL "
			+ "AND status IN ('CONFIRMED', 'DISPUTED', 'FLAGGED') THEN amount ELSE 0 END), 0) AS paid_sum, "
			+ "COALESCE(SUM(CASE WHEN reversal_of_disbursement_id IS NOT NULL "
			+ "AND status = 'CONFIRMED' THEN amount ELSE 0 END), 0) AS reversed_sum FROM disbursement "
			+ "WHERE farmer_id = :scopeId AND disbursement_date >= :from AND disbursement_date < :to "
			+ "GROUP BY DATE_FORMAT(disbursement_date, '%Y-%m')";

	private static final RowMapper<DisbursementTrendRow> ROW = (rs, n) -> new DisbursementTrendRow(
			rs.getString("month_bucket"), rs.getBigDecimal("paid_sum"), rs.getBigDecimal("reversed_sum"));

	private final JdbcClient jdbc;

	public FarmerDisbursementTrendRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * The Farmer's own monthly sums for Disbursement dates in {@code [from, to)}. Months with nothing are not returned.
	 *
	 * @throws AccessDeniedException when the scope is not a FarmerScope
	 */
	public List<DisbursementTrendRow> findMonthly(CallerScope scope, LocalDate from, LocalDate to) {
		return jdbc.sql(SQL).param("scopeId", farmerId(scope)).param("from", Date.valueOf(from))
				.param("to", Date.valueOf(to)).query(ROW).list();
	}

	private static String farmerId(CallerScope scope) {
		return switch (scope) {
			case FarmerScope farmer -> farmer.farmerId();
			case CenterScope center -> throw new AccessDeniedException("The disbursement trend is for a Farmer only");
			case AggregateScope aggregate -> throw new AccessDeniedException("The disbursement trend is for a Farmer only");
		};
	}
}
