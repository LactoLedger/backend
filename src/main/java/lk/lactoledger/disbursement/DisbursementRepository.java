package lk.lactoledger.disbursement;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.common.ResourceNotFoundException;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Persistence of Disbursements (SRS Appendix B.6). The scope sits in the SQL: the insert is produced only for a Farmer of
 * the caller's center and the read joins the Farmer for it (ADR-0005 G3). Fixed SQL, named parameters. It writes the
 * disbursement table and nothing else; only DisbursementService uses it.
 */
@Repository
public class DisbursementRepository {

	/** The status is the column default INITIATED, written out so the stage is explicit. */
	private static final String INSERT = "INSERT INTO disbursement (disbursement_id, farmer_id, initiating_staff_id, "
			+ "method, amount, disbursement_date, frequency_context, status) "
			+ "SELECT :disbursementId, f.farmer_id, :staffId, :method, :amount, :date, :frequency, 'INITIATED' "
			+ "FROM farmer f WHERE f.farmer_id = :farmerId AND f.collection_center_id = :scopeId";
	private static final String FIND_BY_ID = "SELECT d.disbursement_id, d.farmer_id, d.initiating_staff_id, d.method, "
			+ "d.amount, d.disbursement_date, d.frequency_context, d.status, d.reversal_of_disbursement_id FROM disbursement d "
			+ "JOIN farmer f ON f.farmer_id = d.farmer_id "
			+ "WHERE d.disbursement_id = :disbursementId AND f.collection_center_id = :scopeId";

	/** Compare-and-set: only the expected current status moves, only for a Farmer of the caller's center (ADR-0010 D6). */
	private static final String MOVE_TO_PROOF_UPLOADED = "UPDATE disbursement d JOIN farmer f ON f.farmer_id = d.farmer_id "
			+ "SET d.status = 'PROOF_UPLOADED', d.proof_of_payment_file_ref = :fileRef "
			+ "WHERE d.disbursement_id = :disbursementId AND d.status = 'INITIATED' AND f.collection_center_id = :scopeId";
	private static final String MOVE_TO_CONFIRMED = "UPDATE disbursement d JOIN farmer f ON f.farmer_id = d.farmer_id "
			+ "SET d.status = 'CONFIRMED' "
			+ "WHERE d.disbursement_id = :disbursementId AND d.status = 'PROOF_UPLOADED' AND f.collection_center_id = :scopeId";

	/** Flag: only a CONFIRMED row that is not a Reversal, for a Farmer of the caller's center (ADR-0011 D3, D4). */
	private static final String MARK_DISPUTED = "UPDATE disbursement d JOIN farmer f ON f.farmer_id = d.farmer_id "
			+ "SET d.status = 'DISPUTED', d.dispute_reason = :reason "
			+ "WHERE d.disbursement_id = :disbursementId AND d.status = 'CONFIRMED' "
			+ "AND d.reversal_of_disbursement_id IS NULL AND f.collection_center_id = :scopeId";
	/**
	 * One INSERT ... SELECT from the original: farmer, method, amount and frequency come from its row in SQL, never from
	 * a parameter (ADR-0011 D6). Only a DISPUTED/FLAGGED original that is not itself a Reversal, in the caller's center.
	 */
	private static final String INSERT_REVERSAL = "INSERT INTO disbursement (disbursement_id, farmer_id, "
			+ "initiating_staff_id, method, amount, disbursement_date, frequency_context, status, "
			+ "reversal_of_disbursement_id, reversal_justification_file_ref) "
			+ "SELECT :newId, o.farmer_id, :staffId, o.method, o.amount, :date, o.frequency_context, 'CONFIRMED', "
			+ "o.disbursement_id, :justificationRef FROM disbursement o JOIN farmer f ON f.farmer_id = o.farmer_id "
			+ "WHERE o.disbursement_id = :originalId AND o.status IN ('DISPUTED', 'FLAGGED') "
			+ "AND o.reversal_of_disbursement_id IS NULL AND f.collection_center_id = :scopeId";
	private static final String FIND_REVERSAL_OF = "SELECT r.disbursement_id FROM disbursement r "
			+ "JOIN farmer f ON f.farmer_id = r.farmer_id "
			+ "WHERE r.reversal_of_disbursement_id = :originalId AND f.collection_center_id = :scopeId";

	private static final RowMapper<Disbursement> ROW = (rs, n) -> new Disbursement(rs.getString("disbursement_id"),
			rs.getString("farmer_id"), rs.getString("initiating_staff_id"),
			DisbursementMethod.valueOf(rs.getString("method")), rs.getBigDecimal("amount"),
			rs.getDate("disbursement_date").toLocalDate(),
			DisbursementFrequency.valueOf(rs.getString("frequency_context")),
			DisbursementStatus.valueOf(rs.getString("status")), rs.getString("reversal_of_disbursement_id"));

	private final JdbcClient jdbc;

	public DisbursementRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Inserts the Disbursement as INITIATED and returns its new id.
	 *
	 * @throws ResourceNotFoundException when the Farmer is missing or outside the scope (nothing is inserted)
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public String insert(CallerScope scope, NewDisbursement disbursement) {
		String disbursementId = UUID.randomUUID().toString();
		int inserted = jdbc.sql(INSERT).param("disbursementId", disbursementId)
				.param("staffId", disbursement.initiatingStaffId()).param("method", disbursement.method().name())
				.param("amount", disbursement.amount()).param("date", Date.valueOf(disbursement.date()))
				.param("frequency", disbursement.frequencyContext().name()).param("farmerId", disbursement.farmerId())
				.param("scopeId", centerId(scope)).update();
		if (inserted != 1) {
			throw new ResourceNotFoundException();
		}
		return disbursementId;
	}

	/** Empty when the Disbursement is missing or its Farmer is in another center; the two cases are indistinguishable. */
	public Optional<Disbursement> findById(CallerScope scope, String disbursementId) {
		return jdbc.sql(FIND_BY_ID).param("disbursementId", disbursementId).param("scopeId", centerId(scope))
				.query(ROW).optional();
	}

	/**
	 * INITIATED to PROOF_UPLOADED, storing the opaque file reference (REQ-FUNC-DISB.3, .4). Changes only status and the
	 * reference (INV-08).
	 *
	 * @return 1 when it moved, 0 when the row is not INITIATED any more or is outside the scope
	 */
	public int moveToProofUploaded(CallerScope scope, String disbursementId, String fileRef) {
		return jdbc.sql(MOVE_TO_PROOF_UPLOADED).param("fileRef", fileRef).param("disbursementId", disbursementId)
				.param("scopeId", centerId(scope)).update();
	}

	/**
	 * PROOF_UPLOADED to CONFIRMED (REQ-FUNC-DISB.4). Changes only status (INV-08).
	 *
	 * @return 1 when it moved, 0 when the row is not PROOF_UPLOADED or is outside the scope
	 */
	public int moveToConfirmed(CallerScope scope, String disbursementId) {
		return jdbc.sql(MOVE_TO_CONFIRMED).param("disbursementId", disbursementId).param("scopeId", centerId(scope))
				.update();
	}

	/**
	 * CONFIRMED to DISPUTED with the reason (REQ-FUNC-DISB.6). Changes only status and dispute_reason (INV-08).
	 *
	 * @return 1 when it moved, 0 when the row is not a CONFIRMED non-Reversal or is outside the scope
	 */
	public int markDisputed(CallerScope scope, String disbursementId, String reason) {
		return jdbc.sql(MARK_DISPUTED).param("reason", reason).param("disbursementId", disbursementId)
				.param("scopeId", centerId(scope)).update();
	}

	/**
	 * Creates the Reversal row of a DISPUTED/FLAGGED original, copying its farmer, method, amount and frequency in SQL.
	 *
	 * @return 1 when created, 0 when the original is missing, outside the scope or not flagged
	 * @throws DisbursementAlreadyReversedException when the unique idx_disbursement_reversal rejects a second Reversal
	 */
	public int insertReversal(CallerScope scope, String originalId, String newId, String approvingStaffId,
			LocalDate date, String justificationRef) {
		try {
			return jdbc.sql(INSERT_REVERSAL).param("newId", newId).param("staffId", approvingStaffId)
					.param("date", Date.valueOf(date)).param("justificationRef", justificationRef)
					.param("originalId", originalId).param("scopeId", centerId(scope)).update();
		}
		catch (DuplicateKeyException secondReversal) {
			// The backstop of ADR-0011 D5; no cause is chained.
			throw new DisbursementAlreadyReversedException();
		}
	}

	/** The id of the Reversal of this original, if one exists in the caller's center. */
	public Optional<String> findReversalOf(CallerScope scope, String originalId) {
		return jdbc.sql(FIND_REVERSAL_OF).param("originalId", originalId).param("scopeId", centerId(scope))
				.query(String.class).optional();
	}

	private static String centerId(CallerScope scope) {
		if (scope instanceof CenterScope center) {
			return center.collectionCenterId();
		}
		throw new AccessDeniedException("Only a Collection Center caller may use Disbursements");
	}
}
