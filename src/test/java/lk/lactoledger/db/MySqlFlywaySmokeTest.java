package lk.lactoledger.db;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class MySqlFlywaySmokeTest extends AbstractMySqlIntegrationTest {

	@Autowired
	private Flyway flyway;

	// Given a MySQL 8.4 Testcontainers instance
	// When the Spring context starts and Flyway runs
	// Then the server is MySQL 8.4 with InnoDB as the default engine
	@Test
	void reqNfScal62_givenTestcontainer_whenContextStarts_thenMySql84WithInnoDb() {
		assertThat(jdbcTemplate.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4");
		assertThat(jdbcTemplate.queryForObject("SELECT @@default_storage_engine", String.class))
				.isEqualTo("InnoDB");
	}

	// Given the migrations in db/migration
	// When Flyway has run against the clean database
	// Then all 22 migrations (20 SQL files and the Java V17 and V21) were applied successfully
	@Test
	void reqNfScal62_givenMigrations_whenFlywayRuns_thenAllTwentyTwoMigrationsApplied() {
		SchemaMatchesAppendixBTest.assertAllMigrationsApplied(flyway);
	}

	// Given a database migrated by Flyway
	// When SchemaInspector lists tables (excluding flyway_schema_history)
	// Then exactly the twelve Appendix B tables exist
	@Test
	void reqNfScal62_givenMigratedDatabase_whenInspectingSchema_thenExactlyTwelveAppendixBTables() {
		assertThat(new SchemaInspector(jdbcTemplate).tableNames())
				.containsExactlyElementsOf(SchemaMatchesAppendixBTest.TABLES);
	}
}
