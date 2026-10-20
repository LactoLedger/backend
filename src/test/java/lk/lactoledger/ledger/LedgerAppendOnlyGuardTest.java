package lk.lactoledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * REQ-FUNC-LEDGER.7: the Ledger history is append-only. A text scan of every main Java source and every Flyway
 * migration: no statement may UPDATE, DELETE FROM, TRUNCATE, REPLACE INTO or DROP TABLE the {@code ledger_entry} table.
 * INSERT, SELECT and {@code FOR UPDATE OF le} are allowed. Comments are stripped first, string concatenations are
 * joined and whitespace is collapsed, so a statement split across lines is still found. Test helpers under
 * {@code src/test} are excluded on purpose: they delete rows to clean up the shared container. This is a text scan,
 * not a database guarantee; a database-level backstop is not built (ADR-0008 D11). Plain JUnit: no Spring, no
 * container. Traceability (SRS Appendix F): TC-WB-LEDGER-04, TC-BB-LEDGER-06.
 */
class LedgerAppendOnlyGuardTest {

	private static final Path JAVA = Path.of("src", "main", "java");
	private static final Path MIGRATIONS = Path.of("src", "main", "resources", "db", "migration");
	private static final Pattern DESTRUCTIVE = Pattern.compile("(?i)\\b(?:update|delete\\s+from|truncate(?:\\s+table)?|"
			+ "replace\\s+into|drop\\s+table(?:\\s+if\\s+exists)?)\\s+(?:`?\\w+`?\\s*\\.\\s*)?`?ledger_entry\\b");
	private static final Pattern JOINED_STRINGS = Pattern.compile("\"\\s*\\+\\s*\"");

	// ---- rule ---------------------------------------------------------------------------------------------

	/** Java source without comments; string and character literals are kept (and may contain // or /*). */
	static String stripJavaComments(String source) {
		StringBuilder out = new StringBuilder();
		int i = 0;
		while (i < source.length()) {
			char c = source.charAt(i);
			char next = i + 1 < source.length() ? source.charAt(i + 1) : '\0';
			if (c == '"' || c == '\'') {
				i = copyLiteral(source, i, out);
			}
			else if (c == '/' && next == '/') {
				i = skipUntil(source, i, "\n", false);
			}
			else if (c == '/' && next == '*') {
				i = skipUntil(source, i + 2, "*/", true);
				out.append(' ');
			}
			else {
				out.append(c);
				i++;
			}
		}
		return out.toString();
	}

	private static int copyLiteral(String source, int start, StringBuilder out) {
		char quote = source.charAt(start);
		out.append(quote);
		int i = start + 1;
		while (i < source.length()) {
			char c = source.charAt(i);
			out.append(c);
			i++;
			if (c == '\\' && i < source.length()) {
				out.append(source.charAt(i));
				i++;
			}
			else if (c == quote) {
				break;
			}
		}
		return i;
	}

	/** Index after the end marker (or the end of the text); a line comment keeps its newline for the caller. */
	private static int skipUntil(String source, int from, String end, boolean consumeEnd) {
		int at = source.indexOf(end, from);
		if (at < 0) {
			return source.length();
		}
		return consumeEnd ? at + end.length() : at;
	}

	/** SQL without -- line comments and block comments. */
	static String stripSqlComments(String sql) {
		return sql.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("--[^\\n]*", " ");
	}

	static String normalise(String withoutComments) {
		return JOINED_STRINGS.matcher(withoutComments).replaceAll("").replaceAll("\\s+", " ");
	}

	/** The destructive statements on ledger_entry found in the text (comments already stripped). */
	static List<String> destructiveStatements(String withoutComments) {
		List<String> found = new ArrayList<>();
		Matcher matcher = DESTRUCTIVE.matcher(normalise(withoutComments));
		while (matcher.find()) {
			found.add(matcher.group());
		}
		return found;
	}

	private static List<String> scanJava(String source) {
		return destructiveStatements(stripJavaComments(source));
	}

	private static List<String> scanSql(String sql) {
		return destructiveStatements(stripSqlComments(sql));
	}

	// ---- the rule can fail --------------------------------------------------------------------------------

	// Given destructive statements written in several ways
	// When the rule is applied
	// Then each is found: one line, lower case, split across concatenated lines, backticked, schema-prefixed
	@Test
	void reqFuncLedger7_givenDestructiveStatements_whenScanned_thenEachIsFound() {
		assertThat(scanJava("String s = \"UPDATE ledger_entry SET amount = 0\";")).hasSize(1);
		assertThat(scanJava("String s = \"delete from ledger_entry where 1=1\";")).hasSize(1);
		assertThat(scanJava("String s = \"TRUNCATE TABLE ledger_entry\";")).hasSize(1);
		assertThat(scanJava("String s = \"truncate ledger_entry\";")).hasSize(1);
		assertThat(scanJava("String s = \"REPLACE INTO ledger_entry (a) VALUES (1)\";")).hasSize(1);
		assertThat(scanJava("String s = \"DROP TABLE IF EXISTS ledger_entry\";")).hasSize(1);
		assertThat(scanJava("String s = \"DELETE \"\n\t\t+ \"FROM \"\n\t\t+ \"ledger_entry\";")).hasSize(1);
		assertThat(scanJava("String s = \"UPDATE\"\n    + \"   `ledger_entry` SET x = 1\";")).hasSize(1);
		assertThat(scanJava("String s = \"UPDATE lactoledger.ledger_entry SET x = 1\";")).hasSize(1);
		assertThat(scanJava("String s = \"UPDATE `lactoledger`.`ledger_entry` SET x = 1\";")).hasSize(1);
		assertThat(scanSql("update ledger_entry set amount = 1;\nDELETE FROM `ledger_entry`;")).hasSize(2);
		assertThat(scanSql("DROP TABLE ledger_entry;")).hasSize(1);
	}

	// Given the allowed forms and comment-only mentions
	// When the rule is applied
	// Then nothing is found
	@Test
	void reqFuncLedger7_givenAllowedFormsAndComments_whenScanned_thenNothingFound() {
		assertThat(scanJava("\"INSERT INTO ledger_entry (a) SELECT 1\"")).isEmpty();
		assertThat(scanJava("\"SELECT le.id FROM ledger_entry le WHERE x FOR UPDATE OF le\"")).isEmpty();
		assertThat(scanJava("\"UPDATE farmer SET ledger_balance = :b JOIN farmer f\"")).isEmpty();
		assertThat(scanJava("// UPDATE ledger_entry is never allowed\nint x = 1;")).isEmpty();
		assertThat(scanJava("/* DELETE FROM ledger_entry */ int x = 1;")).isEmpty();
		assertThat(scanJava("/**\n * TRUNCATE TABLE ledger_entry\n */\nint x;")).isEmpty();
		assertThat(scanSql("-- DROP TABLE ledger_entry;\nSELECT 1;")).isEmpty();
		assertThat(scanSql("/* DELETE FROM ledger_entry */ SELECT 1;")).isEmpty();
		assertThat(scanJava("String url = \"http://example\"; // trailing\nint y;")).isEmpty();
	}

	// Given a destructive statement after a string that contains // (a URL)
	// When the rule is applied
	// Then it is still found, because comment stripping respects string literals
	@Test
	void reqFuncLedger7_givenSlashesInsideStringLiteral_whenScanned_thenLaterStatementStillFound() {
		assertThat(scanJava("String a = \"http://x\"; String b = \"DELETE FROM ledger_entry\";")).hasSize(1);
	}

	// ---- the rule holds for the project -------------------------------------------------------------------

	// Given every main Java source and every Flyway migration
	// When scanning for destructive statements on ledger_entry
	// Then there are none, although the V5 rollback comment does mention DROP TABLE ledger_entry
	@Test
	void reqFuncLedger7_givenMainSourcesAndMigrations_whenScanned_thenLedgerEntryIsAppendOnly() throws IOException {
		List<Path> javaFiles = files(JAVA, ".java");
		List<Path> sqlFiles = files(MIGRATIONS, ".sql");
		assertThat(javaFiles).extracting(p -> p.getFileName().toString()).contains("LedgerRepository.java",
				"GlobalExceptionHandler.java");
		assertThat(sqlFiles).extracting(p -> p.getFileName().toString())
				.contains("V5__create_ledger_entry.sql");
		Path v5 = MIGRATIONS.resolve("V5__create_ledger_entry.sql");
		assertThat(Files.readString(v5)).contains("DROP TABLE ledger_entry");

		for (Path file : javaFiles) {
			assertThat(scanJava(Files.readString(file))).as(file.toString()).isEmpty();
		}
		for (Path file : sqlFiles) {
			assertThat(scanSql(Files.readString(file))).as(file.toString()).isEmpty();
		}
	}

	private static List<Path> files(Path root, String suffix) throws IOException {
		try (Stream<Path> walk = Files.walk(root)) {
			return walk.filter(p -> p.toString().endsWith(suffix)).toList();
		}
	}
}
