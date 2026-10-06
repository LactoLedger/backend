package lk.lactoledger.auth;

import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL only: the login row of an Aggregator Management identity (aggregator_management_official). */
@Repository
public class AggregatorLoginRepository {

	public record Row(String officialId, String credentialsHash) {

		/** Never prints the hash. */
		@Override
		public String toString() {
			return "AggregatorLoginRepository.Row[officialId=" + officialId + "]";
		}
	}

	private final JdbcClient jdbc;

	public AggregatorLoginRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<Row> findByUsername(String username) {
		return jdbc.sql("SELECT official_id, credentials_hash FROM aggregator_management_official "
				+ "WHERE username = :username")
				.param("username", username)
				.query((rs, n) -> new Row(rs.getString("official_id"), rs.getString("credentials_hash")))
				.optional();
	}
}
