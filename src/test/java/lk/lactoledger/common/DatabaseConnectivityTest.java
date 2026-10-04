package lk.lactoledger.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Integration test against the local Docker MySQL container.
 * Requires `docker compose up -d` to have been run and the DB_URL, DB_USERNAME, DB_PASSWORD,
 * CORS_ORIGIN, JWT_SECRET (and the other required application.yml) variables to be set.
 * Testcontainers will replace this dependency on a running container in a later epic.
 */
@SpringBootTest
class DatabaseConnectivityTest {

	@Autowired
	private DataSource dataSource;

	// Given docker compose up -d has been run
	// When the backend application.yml points at localhost:3306
	// Then the backend starts without a database connection error
	@Test
	void givenLocalDockerMysql_whenOpeningConnection_thenSelectOneSucceeds() throws Exception {
		try (Connection connection = dataSource.getConnection()) {
			assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
		}

		JdbcTemplate jdbc = new JdbcTemplate(dataSource);
		assertThat(jdbc.queryForObject("SELECT 1", Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT @@default_storage_engine", String.class)).isEqualTo("InnoDB");
	}
}
