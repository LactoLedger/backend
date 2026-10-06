package lk.lactoledger.collectioncenter;

import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Pre-authentication repository: it takes no CallerScope because it runs at startup, before any caller exists
 * (ADR-0006 addendum 3, an exception to ADR-0005 G3). Used only by FirstAdminBootstrap. INSERT only: the credential
 * hash is read only by the login repositories (ADR-0004).
 */
@Repository
public class BootstrapAdminRepository {

	private static final String INSERT = "INSERT INTO collection_center_staff (staff_id, username, "
			+ "collection_center_id, role, credentials_hash) "
			+ "VALUES (:staffId, :username, :collectionCenterId, 'ADMIN', :credentialsHash)";

	private final JdbcClient jdbc;

	public BootstrapAdminRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** @return false when the username is already in use (nothing is changed) */
	public boolean insert(String collectionCenterId, String username, String credentialsHash) {
		try {
			jdbc.sql(INSERT).param("staffId", UUID.randomUUID().toString()).param("username", username)
					.param("collectionCenterId", collectionCenterId).param("credentialsHash", credentialsHash)
					.update();
			return true;
		}
		catch (DuplicateKeyException duplicate) {
			return false;
		}
	}
}
