package lk.lactoledger.auth;

import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL only: the login row of a Collection Center Staff/Admin (collection_center_staff). */
@Repository
public class StaffLoginRepository {

	/** @param role the database ENUM value, STAFF or ADMIN; map it only through {@link StaffRole} */
	public record Row(String staffId, String collectionCenterId, String role, String credentialsHash) {

		/** Never prints the hash. */
		@Override
		public String toString() {
			return "StaffLoginRepository.Row[staffId=" + staffId + "]";
		}
	}

	private final JdbcClient jdbc;

	public StaffLoginRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<Row> findByUsername(String username) {
		return jdbc.sql("SELECT staff_id, collection_center_id, role, credentials_hash "
				+ "FROM collection_center_staff WHERE username = :username")
				.param("username", username)
				.query((rs, n) -> new Row(rs.getString("staff_id"), rs.getString("collection_center_id"),
						rs.getString("role"), rs.getString("credentials_hash")))
				.optional();
	}
}
