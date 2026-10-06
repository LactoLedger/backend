package lk.lactoledger.collectioncenter;

import java.util.UUID;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Inserts Collection Center Staff/Admin accounts (SRS Appendix B.3). Contains no SELECT: the credential hash is read
 * only by the login repositories (ADR-0004; ADR-0006 addendum 2).
 */
@Repository
public class StaffAccountRepository {

	private static final String INSERT = "INSERT INTO collection_center_staff (staff_id, username, "
			+ "collection_center_id, role, credentials_hash) "
			+ "VALUES (:staffId, :username, :collectionCenterId, :role, :credentialsHash)";

	private final JdbcClient jdbc;

	public StaffAccountRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * @return the new staff id
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 * @throws DuplicateUsernameException when the username is already in use
	 */
	public String insert(CallerScope scope, NewStaffAccount account) {
		if (!(scope instanceof CenterScope center)) {
			throw new AccessDeniedException("Only a Collection Center caller may create a Staff/Admin account");
		}
		String staffId = UUID.randomUUID().toString();
		try {
			// TBD-08: Single affiliation is the adopted default: one collection_center_id, taken from the token,
			// never from the request (ADR-0006 addendum 2).
			jdbc.sql(INSERT).param("staffId", staffId).param("username", account.username())
					.param("collectionCenterId", center.collectionCenterId()).param("role", account.role().name())
					.param("credentialsHash", account.credentialsHash()).update();
		}
		catch (DuplicateKeyException duplicate) {
			throw new DuplicateUsernameException();
		}
		return staffId;
	}
}
