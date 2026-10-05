package lk.lactoledger.db;

import java.util.Arrays;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Read-only view of the current database schema, built on information_schema.
 * All queries are parameterized and scoped to the connected schema via DATABASE().
 */
public class SchemaInspector {

	static final String FLYWAY_HISTORY_TABLE = "flyway_schema_history";

	public record Column(String name, String type, boolean nullable, String defaultValue) {
	}

	public record Index(String name, List<String> columns, boolean unique) {
	}

	public record ForeignKey(String name, String column, String referencedTable, String referencedColumn) {
	}

	public record CheckConstraint(String name, String clause) {
	}

	public record TableOptions(String engine, String collation) {
	}

	private final JdbcTemplate jdbc;

	public SchemaInspector(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** Base tables in the schema, excluding the Flyway history table. */
	public List<String> tableNames() {
		return jdbc.queryForList(
				"SELECT TABLE_NAME AS n FROM information_schema.TABLES "
						+ "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' "
						+ "AND TABLE_NAME <> ? ORDER BY TABLE_NAME",
				String.class, FLYWAY_HISTORY_TABLE);
	}

	public boolean tableExists(String table) {
		Integer count = jdbc.queryForObject(
				"SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
				Integer.class, table);
		return count != null && count > 0;
	}

	/** Storage engine and table collation of a table; the list is empty if the table does not exist. */
	public List<TableOptions> tableOptions(String table) {
		return jdbc.query(
				"SELECT ENGINE AS e, TABLE_COLLATION AS c FROM information_schema.TABLES "
						+ "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
				(rs, i) -> new TableOptions(rs.getString("e"), rs.getString("c")), table);
	}

	public List<Column> columns(String table) {
		return jdbc.query(
				"SELECT COLUMN_NAME AS n, COLUMN_TYPE AS t, IS_NULLABLE AS nl, COLUMN_DEFAULT AS d "
						+ "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? "
						+ "ORDER BY ORDINAL_POSITION",
				(rs, i) -> new Column(rs.getString("n"), rs.getString("t"),
						"YES".equals(rs.getString("nl")), rs.getString("d")),
				table);
	}

	/** Raw information_schema EXTRA of a column (e.g. "DEFAULT_GENERATED on update CURRENT_TIMESTAMP"); empty if no such column. */
	public String columnExtra(String table, String column) {
		List<String> extras = jdbc.queryForList(
				"SELECT EXTRA FROM information_schema.COLUMNS "
						+ "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
				String.class, table, column);
		return extras.isEmpty() ? "" : extras.get(0);
	}

	public List<Index> indexes(String table) {
		return jdbc.query(
				"SELECT INDEX_NAME AS n, MIN(NON_UNIQUE) AS nu, "
						+ "GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) AS cols "
						+ "FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? "
						+ "GROUP BY INDEX_NAME ORDER BY INDEX_NAME",
				(rs, i) -> new Index(rs.getString("n"), List.of(rs.getString("cols").split(",")),
						rs.getInt("nu") == 0),
				table);
	}

	public List<ForeignKey> foreignKeys(String table) {
		return jdbc.query(
				"SELECT CONSTRAINT_NAME AS n, COLUMN_NAME AS c, REFERENCED_TABLE_NAME AS rt, "
						+ "REFERENCED_COLUMN_NAME AS rc FROM information_schema.KEY_COLUMN_USAGE "
						+ "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND REFERENCED_TABLE_NAME IS NOT NULL "
						+ "ORDER BY CONSTRAINT_NAME, ORDINAL_POSITION",
				(rs, i) -> new ForeignKey(rs.getString("n"), rs.getString("c"), rs.getString("rt"),
						rs.getString("rc")),
				table);
	}

	public List<CheckConstraint> checkConstraints(String table) {
		return jdbc.query(
				"SELECT cc.CONSTRAINT_NAME AS n, cc.CHECK_CLAUSE AS clause "
						+ "FROM information_schema.TABLE_CONSTRAINTS tc "
						+ "JOIN information_schema.CHECK_CONSTRAINTS cc "
						+ "ON cc.CONSTRAINT_SCHEMA = tc.CONSTRAINT_SCHEMA AND cc.CONSTRAINT_NAME = tc.CONSTRAINT_NAME "
						+ "WHERE tc.TABLE_SCHEMA = DATABASE() AND tc.TABLE_NAME = ? AND tc.CONSTRAINT_TYPE = 'CHECK' "
						+ "ORDER BY cc.CONSTRAINT_NAME",
				(rs, i) -> new CheckConstraint(rs.getString("n"), rs.getString("clause")),
				table);
	}

	/** Allowed values of an ENUM column, in declaration order; empty if the column is not an ENUM. */
	public List<String> enumValues(String table, String column) {
		List<String> types = jdbc.queryForList(
				"SELECT COLUMN_TYPE FROM information_schema.COLUMNS "
						+ "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ? AND DATA_TYPE = 'enum'",
				String.class, table, column);
		return types.isEmpty() ? List.of() : parseEnumValues(types.get(0));
	}

	static List<String> parseEnumValues(String columnType) {
		String inner = columnType.substring("enum('".length(), columnType.length() - "')".length());
		return Arrays.asList(inner.split("','"));
	}
}
