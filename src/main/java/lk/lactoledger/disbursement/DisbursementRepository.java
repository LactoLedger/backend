package lk.lactoledger.disbursement;

import java.sql.Date;
import java.util.Optional;
import java.util.UUID;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.common.ResourceNotFoundException;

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
			+ "d.amount, d.disbursement_date, d.frequency_context, d.status FROM disbursement d "
			+ "JOIN farmer f ON f.farmer_id = d.farmer_id "
			+ "WHERE d.disbursement_id = :disbursementId AND f.collection_center_id = :scopeId";

	private static final RowMapper<Disbursement> ROW = (rs, n) -> new Disbursement(rs.getString("disbursement_id"),
			rs.getString("farmer_id"), rs.getString("initiating_staff_id"),
			DisbursementMethod.valueOf(rs.getString("method")), rs.getBigDecimal("amount"),
			rs.getDate("disbursement_date").toLocalDate(),
			DisbursementFrequency.valueOf(rs.getString("frequency_context")),
			DisbursementStatus.valueOf(rs.getString("status")));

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

	private static String centerId(CallerScope scope) {
		if (scope instanceof CenterScope center) {
			return center.collectionCenterId();
		}
		throw new AccessDeniedException("Only a Collection Center caller may use Disbursements");
	}
}
