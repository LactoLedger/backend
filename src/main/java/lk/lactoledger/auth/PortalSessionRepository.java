package lk.lactoledger.auth;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL only: audit rows in farmer_portal_session (SRS Appendix B.8). The filter never reads them (ADR-0004, F7). */
@Repository
public class PortalSessionRepository {

	private final JdbcClient jdbc;

	public PortalSessionRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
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
