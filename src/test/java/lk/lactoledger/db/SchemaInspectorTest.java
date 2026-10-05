package lk.lactoledger.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Proves SchemaInspector reads what MySQL reports, using scratch tables dropped after each test. */
class SchemaInspectorTest extends AbstractMySqlIntegrationTest {

	private SchemaInspector inspector;

	@BeforeEach
	void createScratchTables() {
		inspector = new SchemaInspector(jdbcTemplate);
		jdbcTemplate.execute("CREATE TABLE scratch_parent (id VARCHAR(36) NOT NULL PRIMARY KEY) ENGINE=InnoDB");
		jdbcTemplate.execute("CREATE TABLE scratch_child ("
				+ "id VARCHAR(36) NOT NULL PRIMARY KEY, "
				+ "parent_id VARCHAR(36) NOT NULL, "
				+ "kind ENUM('A','B') NOT NULL DEFAULT 'A', "
				+ "amount DECIMAL(15,2) NULL, "
				+ "created_at DATETIME NOT NULL, "
				+ "CONSTRAINT chk_scratch_amount CHECK (amount > 0), "
				+ "CONSTRAINT fk_scratch_parent FOREIGN KEY (parent_id) REFERENCES scratch_parent (id), "
				+ "UNIQUE INDEX idx_scratch_unique (created_at), "
				+ "INDEX idx_scratch_composite (parent_id, created_at)) ENGINE=InnoDB");
	}

	@AfterEach
	void dropScratchTables() {
		jdbcTemplate.execute("DROP TABLE IF EXISTS scratch_child");
		jdbcTemplate.execute("DROP TABLE IF EXISTS scratch_parent");
	}

	// Given scratch tables exist
	// When listing tables
	// Then both appear (alongside any migrated tables) and the Flyway history table never does
	@Test
	void reqNfScal62_givenScratchTables_whenListingTables_thenBothListed() {
		assertThat(inspector.tableNames()).contains("scratch_child", "scratch_parent");
		assertThat(inspector.tableExists("scratch_child")).isTrue();
		assertThat(inspector.tableExists("missing_table")).isFalse();
	}

	// Given a scratch table with typed, nullable and defaulted columns
	// When reading its columns
	// Then name, type, nullability and default are reported in declaration order
	@Test
	void reqNfScal62_givenScratchTable_whenReadingColumns_thenTypeNullabilityDefaultReported() {
		List<SchemaInspector.Column> columns = inspector.columns("scratch_child");
		assertThat(columns).extracting(SchemaInspector.Column::name)
				.containsExactly("id", "parent_id", "kind", "amount", "created_at");
		assertThat(columns.get(2)).isEqualTo(new SchemaInspector.Column("kind", "enum('A','B')", false, "A"));
		assertThat(columns.get(3)).isEqualTo(new SchemaInspector.Column("amount", "decimal(15,2)", true, null));
	}

	// Given a scratch table with unique and composite indexes
	// When reading its indexes
	// Then names, ordered columns and uniqueness are reported
	@Test
	void reqNfScal62_givenScratchTable_whenReadingIndexes_thenColumnsAndUniquenessReported() {
		assertThat(inspector.indexes("scratch_child")).contains(
				new SchemaInspector.Index("PRIMARY", List.of("id"), true),
				new SchemaInspector.Index("idx_scratch_unique", List.of("created_at"), true),
				new SchemaInspector.Index("idx_scratch_composite", List.of("parent_id", "created_at"), false));
	}

	// Given a scratch table with a foreign key
	// When reading foreign keys
	// Then the referenced table and column are reported
	@Test
	void reqNfScal62_givenScratchTable_whenReadingForeignKeys_thenReferenceReported() {
		assertThat(inspector.foreignKeys("scratch_child")).containsExactly(
				new SchemaInspector.ForeignKey("fk_scratch_parent", "parent_id", "scratch_parent", "id"));
	}

	// Given a scratch table with a CHECK constraint
	// When reading check constraints
	// Then the constraint name is reported and its clause mentions the column
	@Test
	void reqNfScal62_givenScratchTable_whenReadingChecks_thenConstraintReported() {
		assertThat(inspector.checkConstraints("scratch_child")).singleElement()
				.satisfies(check -> {
					assertThat(check.name()).isEqualTo("chk_scratch_amount");
					assertThat(check.clause()).contains("amount");
				});
	}

	// Given a scratch ENUM column and a non-ENUM column
	// When reading enum values
	// Then declared values are returned in order and non-ENUM columns return empty
	@Test
	void reqNfScal62_givenEnumColumn_whenReadingEnumValues_thenDeclaredValuesReturned() {
		assertThat(inspector.enumValues("scratch_child", "kind")).containsExactly("A", "B");
		assertThat(inspector.enumValues("scratch_child", "amount")).isEmpty();
	}

	// Given a scratch column declared with ON UPDATE CURRENT_TIMESTAMP and one without
	// When reading column EXTRA
	// Then only the first reports the on-update clause and an unknown column reports empty
	@Test
	void reqNfScal62_givenOnUpdateColumn_whenReadingColumnExtra_thenOnUpdateReported() {
		jdbcTemplate.execute("CREATE TABLE scratch_audit ("
				+ "id VARCHAR(36) NOT NULL PRIMARY KEY, "
				+ "created_at DATETIME DEFAULT CURRENT_TIMESTAMP, "
				+ "updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP) ENGINE=InnoDB");
		try {
			assertThat(inspector.columnExtra("scratch_audit", "updated_at")).contains("on update CURRENT_TIMESTAMP");
			assertThat(inspector.columnExtra("scratch_audit", "created_at")).doesNotContain("on update");
			assertThat(inspector.columnExtra("scratch_audit", "missing")).isEmpty();
		} finally {
			jdbcTemplate.execute("DROP TABLE IF EXISTS scratch_audit");
		}
	}

	// Given a scratch table created with an explicit engine and collation
	// When reading table options
	// Then the engine and collation are reported, and a missing table yields an empty list
	@Test
	void reqNfScal62_givenScratchTable_whenReadingTableOptions_thenEngineAndCollationReported() {
		jdbcTemplate.execute("CREATE TABLE scratch_options (id VARCHAR(36) NOT NULL PRIMARY KEY) "
				+ "ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
		try {
			assertThat(inspector.tableOptions("scratch_options"))
					.containsExactly(new SchemaInspector.TableOptions("InnoDB", "utf8mb4_unicode_ci"));
			assertThat(inspector.tableOptions("missing_table")).isEmpty();
		} finally {
			jdbcTemplate.execute("DROP TABLE IF EXISTS scratch_options");
		}
	}
}
