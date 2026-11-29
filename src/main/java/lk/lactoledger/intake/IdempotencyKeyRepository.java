package lk.lactoledger.intake;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Persistence of Intake idempotency keys (SRS Appendix B.12, ADR-0019). Every statement is scoped by the caller's
 * Collection Center from the scope, never from the request. Fixed SQL, named parameters. It never logs or returns a
 * key. TBD-24: nothing is ever deleted here; a retention purge is not implemented and would be added next to
 * {@link #claim}.
 */
@Repository
public class IdempotencyKeyRepository {

	private static final String CLAIM = "INSERT INTO intake_idempotency_key (collection_center_id, idempotency_key, "
			+ "request_hash) VALUES (:center, :key, :hash)";
	private static final String ATTACH = "UPDATE intake_idempotency_key SET intake_id = :intakeId "
			+ "WHERE collection_center_id = :center AND idempotency_key = :key AND intake_id IS NULL";
	private static final String FIND = "SELECT k.request_hash, i.intake_id, i.farmer_id, i.collection_center_id, "
			+ "i.volume_liters, i.lr_clr, i.fat_percent, i.snf_percent, i.nf_value, i.payout_amount, "
			+ "i.intake_timestamp FROM intake_idempotency_key k JOIN milk_intake_record i ON i.intake_id = k.intake_id "
			+ "WHERE k.collection_center_id = :center AND k.idempotency_key = :key";

	/** The stored hash and the original record of a key. */
	record StoredIntake(String requestHash, IntakeResponse response) {
	}

	private final JdbcClient jdbc;

	public IdempotencyKeyRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Claims the key by a plain INSERT. A second claim waits on the first transaction's row lock and then fails, or
	 * succeeds if the first one rolled back (a failed request does not consume the key).
	 *
	 * @throws IdempotencyKeyAlreadyClaimedException when the key is already stored for this center
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	void claim(CallerScope scope, IdempotencyKey key, String requestHash) {
		try {
			jdbc.sql(CLAIM).param("center", centerId(scope)).param("key", key.value()).param("hash", requestHash)
					.update();
		}
		catch (DuplicateKeyException e) {
			throw new IdempotencyKeyAlreadyClaimedException(requestHash, e);
		}
	}

	/** Links the claimed key to its Intake, in the claiming transaction. */
	void attach(CallerScope scope, IdempotencyKey key, String intakeId) {
		int updated = jdbc.sql(ATTACH).param("intakeId", intakeId).param("center", centerId(scope))
				.param("key", key.value()).update();
		if (updated != 1) {
			throw new IllegalStateException("Idempotency key was not claimed");
		}
	}

	/** The original of a committed key, or empty when there is none. */
	Optional<StoredIntake> find(CallerScope scope, IdempotencyKey key) {
		return jdbc.sql(FIND).param("center", centerId(scope)).param("key", key.value())
				.query((rs, row) -> new StoredIntake(rs.getString("request_hash"), toResponse(rs))).optional();
	}

	private static IntakeResponse toResponse(java.sql.ResultSet rs) throws java.sql.SQLException {
		return new IntakeResponse(rs.getString("intake_id"), rs.getString("farmer_id"),
				rs.getString("collection_center_id"), rs.getBigDecimal("volume_liters"), rs.getBigDecimal("lr_clr"),
				rs.getBigDecimal("fat_percent"), rs.getBigDecimal("snf_percent"), rs.getBigDecimal("nf_value"),
				rs.getBigDecimal("payout_amount"),
				rs.getObject("intake_timestamp", LocalDateTime.class).toInstant(ZoneOffset.UTC));
	}

	private static String centerId(CallerScope scope) {
		if (scope instanceof CenterScope center) {
			return center.collectionCenterId();
		}
		throw new AccessDeniedException("Only a Collection Center caller may use Intake idempotency keys");
	}
}
