package lk.lactoledger.intake;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.common.ResourceNotFoundException;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Persistence of Milk Intake Records (SRS Appendix B.4). The scope sits in the WHERE clause of the insert, so the data
 * layer enforces isolation (ADR-0007 I6). Fixed SQL, named parameters. It writes this one table and nothing else.
 */
@Repository
public class IntakeRepository {

	/** lr is stored in lr_clr (TBD-01). The row is produced only when the Farmer is in the caller's center. */
	private static final String INSERT = "INSERT INTO milk_intake_record (intake_id, farmer_id, collection_center_id, "
			+ "volume_liters, lr_clr, fat_percent, snf_percent, nf_value, payout_amount, intake_timestamp) "
			+ "SELECT :intakeId, f.farmer_id, f.collection_center_id, :volume, :lr, :fat, :snf, :nf, :payout, "
			+ ":timestamp FROM farmer f WHERE f.farmer_id = :farmerId AND f.collection_center_id = :scopeId";

	private final JdbcClient jdbc;

	public IntakeRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Inserts the record and returns its new id.
	 *
	 * @throws ResourceNotFoundException when the Farmer is missing or outside the scope (nothing is inserted)
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public String insert(CallerScope scope, NewIntake intake) {
		String intakeId = UUID.randomUUID().toString();
		int inserted = jdbc.sql(INSERT).param("intakeId", intakeId).param("volume", intake.volumeLiters())
				.param("lr", intake.lr()).param("fat", intake.fatPercent()).param("snf", intake.snf())
				.param("nf", intake.nf()).param("payout", intake.payoutAmount())
				.param("timestamp", LocalDateTime.ofInstant(intake.intakeTimestamp(), ZoneOffset.UTC)).param("farmerId", intake.farmerId())
				.param("scopeId", centerId(scope)).update();
		if (inserted != 1) {
			throw new ResourceNotFoundException();
		}
		return intakeId;
	}

	private static String centerId(CallerScope scope) {
		if (scope instanceof CenterScope center) {
			return center.collectionCenterId();
		}
		throw new AccessDeniedException("Only a Collection Center caller may record Intakes");
	}
}
