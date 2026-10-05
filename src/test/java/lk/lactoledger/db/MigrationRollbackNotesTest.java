package lk.lactoledger.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Checks the manual rollback notes at the end of each migration (ADR-0001: migrations are forward-only; the notes
 * are documentation, never executed by Flyway). Plain JUnit: no Spring context, no container.
 */
class MigrationRollbackNotesTest {

	private static final String ROLLBACK_MARKER = "-- Rollback (manual, never executed by Flyway";
	private static final Pattern CREATE_TABLE = Pattern.compile("CREATE TABLE (\\w+)");
	private static final Pattern REFERENCES = Pattern.compile("REFERENCES\\s+(\\w+)");
	private static final Pattern DROP_NOTE = Pattern.compile("^-- DROP TABLE (\\w+);$");

	/** Migration file name -> SQL lines, in ascending version order. */
	private static final Map<String, List<String>> MIGRATIONS = new LinkedHashMap<>();

	@BeforeAll
	static void loadMigrations() throws IOException {
		Resource[] resources = new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/V*.sql");
		Arrays.sort(resources, (a, b) -> Integer.compare(version(a), version(b)));
		for (Resource resource : resources) {
			String sql = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			MIGRATIONS.put(resource.getFilename(), sql.lines().toList());
		}
	}

	private static int version(Resource resource) {
		return Integer.parseInt(resource.getFilename().substring(1, resource.getFilename().indexOf("__")));
	}

	// ---- parsing helpers ----------------------------------------------------------------------------------

	private static List<String> sqlLines(List<String> lines) {
		return lines.stream().filter(l -> !l.trim().startsWith("--")).toList();
	}

	private static List<String> matches(Pattern pattern, List<String> lines) {
		List<String> found = new ArrayList<>();
		for (String line : lines) {
			Matcher m = pattern.matcher(line);
			while (m.find()) {
				found.add(m.group(1));
			}
		}
		return found;
	}

	private static List<String> createdTables(List<String> lines) {
		return matches(CREATE_TABLE, sqlLines(lines));
	}

	private static int markerIndex(List<String> lines) {
		for (int i = 0; i < lines.size(); i++) {
			if (lines.get(i).startsWith(ROLLBACK_MARKER)) {
				return i;
			}
		}
		return -1;
	}

	private static List<String> rollbackBlock(List<String> lines) {
		return lines.subList(markerIndex(lines) + 1, lines.size());
	}

	private static List<String> droppedTables(List<String> lines) {
		List<String> drops = new ArrayList<>();
		for (String line : rollbackBlock(lines)) {
			Matcher m = DROP_NOTE.matcher(line.trim());
			if (m.matches()) {
				drops.add(m.group(1));
			}
		}
		return drops;
	}

	/** Table -> tables it references, derived from the REFERENCES clauses inside its own CREATE TABLE statement. */
	private static Map<String, Set<String>> references() {
		Map<String, Set<String>> refs = new LinkedHashMap<>();
		MIGRATIONS.values().forEach(lines -> collectReferences(String.join("\n", sqlLines(lines)), refs));
		return refs;
	}

	private static void collectReferences(String sql, Map<String, Set<String>> refs) {
		for (String statement : sql.split(";")) {
			List<String> created = matches(CREATE_TABLE, List.of(statement));
			for (String table : created) {
				Set<String> targets = new LinkedHashSet<>(matches(REFERENCES, List.of(statement)));
				targets.remove(table);
				refs.put(table, targets);
			}
		}
	}

	// ---- tests --------------------------------------------------------------------------------------------

	// Given the migrations on the classpath
	// When listing them
	// Then versions 1 to 7 are present
	@Test
	void givenMigrationsOnClasspath_whenListing_thenSevenFilesFoundInVersionOrder() {
		assertThat(MIGRATIONS.keySet()).extracting(n -> n.substring(0, n.indexOf("__")))
				.containsExactly("V1", "V2", "V3", "V4", "V5", "V6", "V7");
	}

	// Given each migration file
	// When reading its end
	// Then it has a "Rollback (manual, never executed by Flyway" block and only comment lines follow it
	@Test
	void givenEachMigration_whenReadingEnd_thenManualRollbackBlockIsLastAndCommented() {
		MIGRATIONS.forEach((name, lines) -> {
			assertThat(markerIndex(lines)).as("%s has a rollback marker", name).isNotNegative();
			assertThat(rollbackBlock(lines)).as("%s rollback block is comments only", name)
					.allSatisfy(l -> assertThat(l.trim()).satisfiesAnyOf(
							x -> assertThat(x).isEmpty(), x -> assertThat(x).startsWith("--")));
		});
	}

	// Given each migration file
	// When comparing its commented DROP TABLE statements with its CREATE TABLE statements
	// Then they cover exactly the same tables, in reverse creation order
	@Test
	void givenEachMigration_whenComparingDropsToCreates_thenSameTablesInReverseOrder() {
		MIGRATIONS.forEach((name, lines) -> {
			List<String> expected = new ArrayList<>(createdTables(lines));
			Collections.reverse(expected);
			assertThat(droppedTables(lines)).as("%s rollback drops", name).isEqualTo(expected);
		});
	}

	// Given the rollback blocks applied in reverse version order (V7 -> V1)
	// When each table is dropped
	// Then no table still present references it (derived from the REFERENCES clauses in the SQL)
	@Test
	void givenRollbackBlocksInReverseVersionOrder_whenDroppingTables_thenNoReferencedTableDroppedFirst() {
		Map<String, Set<String>> refs = references();
		Set<String> alive = new LinkedHashSet<>(refs.keySet());
		List<List<String>> reversed = new ArrayList<>(MIGRATIONS.values());
		Collections.reverse(reversed);
		for (List<String> lines : reversed) {
			droppedTables(lines).forEach(table -> dropChecked(table, alive, refs));
		}
		assertThat(alive).as("every table dropped by the full rollback").isEmpty();
	}

	private static void dropChecked(String table, Set<String> alive, Map<String, Set<String>> refs) {
		assertThat(alive).as("%s exists when dropped", table).contains(table);
		alive.remove(table);
		assertThat(alive).as("tables still present that reference %s", table)
				.noneMatch(other -> refs.get(other).contains(table));
	}
}
