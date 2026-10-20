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

	private static final String READ_BALANCE = "SELECT ledger_balance FROM farmer "
			+ "WHERE farmer_id = :farmerId AND collection_center_id = :scopeId";
	/**
	 * Inserts only when the Farmer is in scope and the Disbursement is that Farmer's, CONFIRMED, not a Reversal and of
	 * exactly the given amount: 0 rows otherwise. The entry amount is the Disbursement's amount, negated.
	 */
	private static final String INSERT_DISBURSEMENT_DECREASE = "INSERT INTO ledger_entry (ledger_entry_id, farmer_id, "
			+ "event_type, amount, source_intake_id, source_disbursement_id, resulting_balance, created_at) "
			+ "SELECT :entryId, f.farmer_id, 'DISBURSEMENT_DECREASE', -d.amount, NULL, d.disbursement_id, :balance, "
			+ ":createdAt FROM farmer f JOIN disbursement d ON d.farmer_id = f.farmer_id "
			+ "WHERE f.farmer_id = :farmerId AND f.collection_center_id = :scopeId "
			+ "AND d.disbursement_id = :disbursementId AND d.status = 'CONFIRMED' "
			+ "AND d.reversal_of_disbursement_id IS NULL AND d.amount = :amount";
	private static final String ENTRY_FOR_DISBURSEMENT = "SELECT le.ledger_entry_id FROM ledger_entry le "
			+ "JOIN farmer f ON f.farmer_id = le.farmer_id "
			+ "WHERE le.source_disbursement_id = :disbursementId AND le.farmer_id = :farmerId "
			+ "AND f.collection_center_id = :scopeId FOR UPDATE OF le";

	/**
	 * The stored balance and the sum of all entry amounts in ONE statement, so one snapshot answers both. No lock: an
	 * audit must not block Intake. No entries sum to 0.00. No row when the Farmer is missing or out of scope.
	 */
	private static final String READ_BALANCES = "SELECT f.ledger_balance AS stored_balance, "
			+ "COALESCE(SUM(le.amount), 0.00) AS replayed_balance FROM farmer f "
			+ "LEFT JOIN ledger_entry le ON le.farmer_id = f.farmer_id "
			+ "WHERE f.farmer_id = :farmerId AND f.collection_center_id = :scopeId "
			+ "GROUP BY f.farmer_id, f.ledger_balance";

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

	/**
	 * Reads the balance WITHOUT a lock: not authoritative, only for the creation-time pre-check. Empty when the
	 * Farmer does not exist or is outside the scope.
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public Optional<BigDecimal> readBalance(CallerScope scope, String farmerId) {
		return jdbc.sql(READ_BALANCE).param("farmerId", farmerId).param("scopeId", centerId(scope))
				.query(BigDecimal.class).optional();
	}

	/**
	 * Appends one DISBURSEMENT_DECREASE entry (source_intake_id stays NULL, amount is stored negative). The
	 * Disbursement row must already be saved as CONFIRMED in the same transaction (SRS Appendix C.3, steps 3 then 4).
	 *
	 * @param amount the Disbursement's positive amount; it must equal the stored one
	 * @return rows inserted: 1, or 0 when the Farmer is out of scope or the Disbursement is not the Farmer's, not
	 *         CONFIRMED, a Reversal, or of another amount
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public int insertDisbursementDecrease(CallerScope scope, String ledgerEntryId, String farmerId,
			String disbursementId, BigDecimal amount, BigDecimal resultingBalance, LocalDateTime createdAt) {
		return jdbc.sql(INSERT_DISBURSEMENT_DECREASE).param("entryId", ledgerEntryId).param("amount", amount)
				.param("balance", resultingBalance).param("createdAt", createdAt).param("farmerId", farmerId)
				.param("scopeId", centerId(scope)).param("disbursementId", disbursementId).update();
	}

	/**
	 * Whether a decrease entry already exists for the Disbursement. A locking read, race-free under the Farmer row
	 * lock (INV-05: exactly one decrease per Disbursement).
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public boolean existsEntryForDisbursement(CallerScope scope, String farmerId, String disbursementId) {
		return !jdbc.sql(ENTRY_FOR_DISBURSEMENT).param("disbursementId", disbursementId).param("farmerId", farmerId)
				.param("scopeId", centerId(scope)).query(String.class).list().isEmpty();
	}

	/**
	 * Replayed sum and stored balance of the Farmer, without a lock. Empty when the Farmer does not exist or is
	 * outside the scope; the two cases are indistinguishable.
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public Optional<LedgerBalances> readBalances(CallerScope scope, String farmerId) {
		return jdbc.sql(READ_BALANCES).param("farmerId", farmerId).param("scopeId", centerId(scope))
				.query((rs, row) -> new LedgerBalances(rs.getBigDecimal("replayed_balance"),
						rs.getBigDecimal("stored_balance")))
				.optional();
	}

	private static String centerId(CallerScope scope) {
		if (scope instanceof CenterScope center) {
			return center.collectionCenterId();
		}
		throw new AccessDeniedException("Only a Collection Center caller may use the Ledger");
	}
}
