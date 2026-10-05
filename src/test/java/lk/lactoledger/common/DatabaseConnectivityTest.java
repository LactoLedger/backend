package lk.lactoledger.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;

/**
 * Integration test against a Testcontainers MySQL 8.4 container (see AbstractMySqlIntegrationTest).
 * It needs only a running Docker daemon: no docker compose and no DB_* or other environment variables.
 */
class DatabaseConnectivityTest extends AbstractMySqlIntegrationTest {

	// Given a Testcontainers MySQL 8.4 container wired in through @ServiceConnection
	// When the backend opens a connection through the auto-configured DataSource
	// Then the backend starts without a database connection error
	@Test
	void givenTestcontainersMysql_whenOpeningConnection_thenSelectOneSucceeds() throws Exception {
		try (Connection connection = dataSource.getConnection()) {
			assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
		}

		JdbcTemplate jdbc = new JdbcTemplate(dataSource);
		assertThat(jdbc.queryForObject("SELECT 1", Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT @@default_storage_engine", String.class)).isEqualTo("InnoDB");
	}
}
