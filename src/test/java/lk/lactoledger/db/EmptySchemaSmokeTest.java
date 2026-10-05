package lk.lactoledger.db;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class EmptySchemaSmokeTest extends AbstractMySqlIntegrationTest {

	@Autowired
	private Flyway flyway;

	// Given a MySQL 8.4 Testcontainers instance and an empty db/migration location
	// When the Spring context starts and Flyway runs
	// Then the server is MySQL 8.4 with InnoDB as the default engine
	@Test
	void reqNfScal62_givenTestcontainer_whenContextStarts_thenMySql84WithInnoDb() {
		assertThat(jdbcTemplate.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4");
		assertThat(jdbcTemplate.queryForObject("SELECT @@default_storage_engine", String.class))
				.isEqualTo("InnoDB");
	}

	// Given an empty db/migration location
	// When Flyway has run against the clean database
	// Then no migrations are known to Flyway
	@Test
	void reqNfScal62_givenEmptyMigrationLocation_whenFlywayRuns_thenNoMigrationsApplied() {
		assertThat(flyway.info().all()).isEmpty();
	}

	// Given a clean database with no migrations
	// When SchemaInspector lists tables (excluding flyway_schema_history)
	// Then it returns no tables
	@Test
	void reqNfScal62_givenCleanDatabase_whenInspectingSchema_thenNoTables() {
		assertThat(new SchemaInspector(jdbcTemplate).tableNames()).isEmpty();
	}
}
