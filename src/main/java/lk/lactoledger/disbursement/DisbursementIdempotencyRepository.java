package lk.lactoledger.disbursement;

import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.intake.IdempotencyKey;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Persistence of Disbursement idempotency keys (SRS Appendix B.13, ADR-0022). Every statement is scoped by the caller's
 * Collection Center from the scope, never from the request. Fixed SQL, named parameters. It never logs or returns a
 * key. TBD-24: nothing is ever deleted here.
 */
@Repository
public class DisbursementIdempotencyRepository {

	private static final String CLAIM = "INSERT INTO disbursement_idempotency_key (collection_center_id, "
			+ "idempotency_key, request_hash) VALUES (:center, :key, :hash)";
	private static final String ATTACH = "UPDATE disbursement_idempotency_key SET disbursement_id = :disbursementId "
			+ "WHERE collection_center_id = :center AND idempotency_key = :key AND disbursement_id IS NULL";
	private static final String FIND = "SELECT request_hash, disbursement_id FROM disbursement_idempotency_key "
			+ "WHERE collection_center_id = :center AND idempotency_key = :key";

	/** The stored hash and the Disbursement of a committed key. */
	record StoredKey(String requestHash, String disbursementId) {
	}

	private final JdbcClient jdbc;

	public DisbursementIdempotencyRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Claims the key by a plain INSERT. False when the key is already stored for this center. */
	boolean claim(CallerScope scope, IdempotencyKey key, String requestHash) {
		try {
			jdbc.sql(CLAIM).param("center", centerId(scope)).param("key", key.value()).param("hash", requestHash)
					.update();
			return true;
		}
		catch (DuplicateKeyException e) {
			return false;
		}
	}

	/** Links the claimed key to its Disbursement, in the claiming transaction. */
	void attach(CallerScope scope, IdempotencyKey key, String disbursementId) {
		int updated = jdbc.sql(ATTACH).param("disbursementId", disbursementId).param("center", centerId(scope))
				.param("key", key.value()).update();
		if (updated != 1) {
			throw new IllegalStateException("Idempotency key was not claimed");
		}
	}

	/** The hash and Disbursement of a committed key, or empty when there is none. */
	Optional<StoredKey> find(CallerScope scope, IdempotencyKey key) {
		return jdbc.sql(FIND).param("center", centerId(scope)).param("key", key.value())
				.query((rs, row) -> new StoredKey(rs.getString("request_hash"), rs.getString("disbursement_id")))
				.optional();
	}

	private static String centerId(CallerScope scope) {
		if (scope instanceof CenterScope center) {
			return center.collectionCenterId();
		}
		throw new AccessDeniedException("Only a Collection Center caller may use Disbursement idempotency keys");
	}
}
