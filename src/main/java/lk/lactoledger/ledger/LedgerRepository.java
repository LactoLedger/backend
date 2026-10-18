package lk.lactoledger.ledger;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * SQL for the Ledger module (SRS Appendix B.1 ledger_balance, B.5 ledger_entry). Every statement carries the scope in
 * its WHERE clause, so isolation is enforced here (Invariants 6 and 8). The SQL strings are fixed constants; only
 * values are bound, by name. No arithmetic and no balance comparison happens here: that is LedgerArithmetic.
 */
@Repository
public class LedgerRepository {

	/** Exclusive row lock; waits for a concurrent holder (ADR-0007 L3). */
	private static final String LOCK_BALANCE = "SELECT ledger_balance FROM farmer "
			+ "WHERE farmer_id = :farmerId AND collection_center_id = :scopeId FOR UPDATE";
	private static final String UPDATE_BALANCE = "UPDATE farmer SET ledger_balance = :balance "
			+ "WHERE farmer_id = :farmerId AND collection_center_id = :scopeId";
	/** Inserts only when the Farmer is in scope and the Intake exists for that same Farmer: 0 rows otherwise. */
	private static final String INSERT_INTAKE_INCREASE = "INSERT INTO ledger_entry (ledger_entry_id, farmer_id, "
			+ "event_type, amount, source_intake_id, source_disbursement_id, resulting_balance, created_at) "
			+ "SELECT :entryId, f.farmer_id, 'INTAKE_INCREASE', :amount, i.intake_id, NULL, :balance, :createdAt "
			+ "FROM farmer f JOIN milk_intake_record i ON i.farmer_id = f.farmer_id "
			+ "WHERE f.farmer_id = :farmerId AND f.collection_center_id = :scopeId AND i.intake_id = :intakeId";
	/** A locking read, so it sees the latest committed rows whatever snapshot the transaction already holds. */
	private static final String ENTRY_FOR_INTAKE = "SELECT le.ledger_entry_id FROM ledger_entry le "
			+ "JOIN farmer f ON f.farmer_id = le.farmer_id "
			+ "WHERE le.source_intake_id = :intakeId AND le.farmer_id = :farmerId "
			+ "AND f.collection_center_id = :scopeId FOR UPDATE OF le";

	private final JdbcClient jdbc;

	public LedgerRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Locks the Farmer row until the transaction ends and returns its balance. Empty when the Farmer does not exist or
	 * is outside the scope; the two cases are indistinguishable.
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public Optional<BigDecimal> lockBalance(CallerScope scope, String farmerId) {
		return jdbc.sql(LOCK_BALANCE).param("farmerId", farmerId).param("scopeId", centerId(scope))
				.query(BigDecimal.class).optional();
	}

	/**
	 * @return rows matched: 1, or 0 when the Farmer is missing or out of scope
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public int updateBalance(CallerScope scope, String farmerId, BigDecimal balance) {
		return jdbc.sql(UPDATE_BALANCE).param("balance", balance).param("farmerId", farmerId)
				.param("scopeId", centerId(scope)).update();
	}

	/**
	 * Appends one INTAKE_INCREASE entry (source_disbursement_id stays NULL).
	 *
	 * @return rows inserted: 1, or 0 when the Farmer is out of scope or the Intake does not belong to the Farmer
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public int insertIntakeIncrease(CallerScope scope, String ledgerEntryId, String farmerId, String intakeId,
			BigDecimal amount, BigDecimal resultingBalance, LocalDateTime createdAt) {
		return jdbc.sql(INSERT_INTAKE_INCREASE).param("entryId", ledgerEntryId).param("amount", amount)
				.param("balance", resultingBalance).param("createdAt", createdAt).param("farmerId", farmerId)
				.param("scopeId", centerId(scope)).param("intakeId", intakeId).update();
	}

	/**
	 * Whether an entry already exists for the Intake. A locking read: called while holding the Farmer row lock it is
	 * race-free (ADR-0007 L4).
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public boolean existsEntryForIntake(CallerScope scope, String farmerId, String intakeId) {
		return !jdbc.sql(ENTRY_FOR_INTAKE).param("intakeId", intakeId).param("farmerId", farmerId)
				.param("scopeId", centerId(scope)).query(String.class).list().isEmpty();
	}

	private static String centerId(CallerScope scope) {
		if (scope instanceof CenterScope center) {
			return center.collectionCenterId();
		}
		throw new AccessDeniedException("Only a Collection Center caller may use the Ledger");
	}
}
