package lk.lactoledger.auth;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import lk.lactoledger.auth.CallerScope.CenterScope;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/** SQL only: audit rows in farmer_portal_session (SRS Appendix B.8). The filter never reads them (ADR-0004, F7). */
@Repository
public class PortalSessionRepository {

	private final JdbcClient jdbc;

	public PortalSessionRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Deletes the audit rows of a Farmer of the caller's center (erasure, ADR-0015 D3). The rows hold only a token
	 * fingerprint, but they are the Farmer's session history. An issued JWT stays valid until it expires, because request
	 * authentication never reads these rows (ADR-0004 F7).
	 *
	 * @return the number of rows deleted
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public int deleteOfFarmer(CallerScope scope, String farmerId) {
		if (!(scope instanceof CenterScope center)) {
			throw new AccessDeniedException("Only a Collection Center caller may delete Portal session rows");
		}
		return jdbc.sql("DELETE s FROM farmer_portal_session s JOIN farmer f ON f.farmer_id = s.farmer_id "
				+ "WHERE s.farmer_id = :farmerId AND f.collection_center_id = :scopeId")
				.param("farmerId", farmerId)
				.param("scopeId", center.collectionCenterId())
				.update();
	}

	/** @param tokenFingerprint SHA-256 hex of the JWT, never the JWT itself */
	public void insert(String sessionId, String farmerId, String tokenFingerprint, Instant expiresAt) {
		jdbc.sql("INSERT INTO farmer_portal_session (session_id, farmer_id, session_token, expires_at) "
				+ "VALUES (:sessionId, :farmerId, :sessionToken, :expiresAt)")
				.param("sessionId", sessionId)
				.param("farmerId", farmerId)
				.param("sessionToken", tokenFingerprint)
				.param("expiresAt", LocalDateTime.ofInstant(expiresAt, ZoneOffset.UTC))
				.update();
	}
}
