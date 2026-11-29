package lk.lactoledger.intake;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * INV-01 and INV-03, producer side: a Milk Intake Record is immutable, so its stored NF, SNF and payout can never be
 * edited after the insert. A text scan of every main source file: no statement may UPDATE or DELETE milk_intake_record,
 * and none may SET nf_value or payout_amount. SQL is joined across string literals first, so a split statement is still
 * seen. Plain JUnit: no Spring context, no container.
 */
class IntakeComputedColumnsGuardTest {

	private static final Path MAIN = Path.of("src", "main", "java");
	private static final Pattern WRITE_TO_TABLE = Pattern
			.compile("\\b(update\\s+milk_intake_record|delete\\s+from\\s+milk_intake_record)\\b");
	private static final Pattern SET_COMPUTED_COLUMN = Pattern.compile("\\bset\\b[^;]*\\b(nf_value|payout_amount)\\s*=");

	/** Statements (split at ';') of one source, comments removed, string literals joined, lower case. */
	static List<String> statements(String source) {
		String code = source.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ");
		String joined = code.replace("\"", " ").replace("+", " ").replaceAll("\\s+", " ").toLowerCase();
		return List.of(joined.split(";"));
	}

	/** The statements that break the rule. */
	static List<String> offending(String source) {
		List<String> bad = new ArrayList<>();
		for (String statement : statements(source)) {
			if (WRITE_TO_TABLE.matcher(statement).find() || SET_COMPUTED_COLUMN.matcher(statement).find()) {
				bad.add(statement.trim());
			}
		}
		return bad;
	}

	// Given sample sources that update, delete, set the computed columns, split a statement over literals, and merely
	//       insert, select or comment
	// When the rule is applied
	// Then exactly the writing ones are reported (so the rule can fail)
	@Test
	void reqFuncPrice6_invariant1_givenSampleSources_whenRuleApplied_thenOnlyForbiddenWritesAreReported() {
		assertThat(offending("jdbc.sql(\"UPDATE milk_intake_record SET volume_liters = 1\").update();")).hasSize(1);
		assertThat(offending("jdbc.sql(\"DELETE FROM milk_intake_record WHERE intake_id = :id\").update();"))
				.hasSize(1);
		assertThat(offending("jdbc.sql(\"UPDATE other_table SET payout_amount = 0\").update();")).hasSize(1);
		assertThat(offending("String s = \"UPDATE farmer \" + \"SET nf_value = :n \" + \"WHERE 1 = 1\";")).hasSize(1);
		assertThat(offending("String s = \"UPDATE \" + \"milk_intake_record \" + \"SET x = 1\";")).hasSize(1);
		assertThat(offending("String s = \"INSERT INTO milk_intake_record (nf_value, payout_amount) VALUES (:n, :p)\";"))
				.isEmpty();
		assertThat(offending("String s = \"SELECT nf_value, payout_amount FROM milk_intake_record WHERE nf_value = 1\";"))
				.isEmpty();
		assertThat(offending("// UPDATE milk_intake_record SET nf_value = 1\n/* DELETE FROM milk_intake_record */"))
				.isEmpty();
	}

	// Given every main source file
	// When scanning for writes to milk_intake_record and to its computed columns
	// Then none exists, and the scan does see the table (it is meaningful)
	@Test
	void reqFuncPrice6_invariant1_givenMainSources_whenScanning_thenNoUpdateDeleteOrComputedColumnSet()
			throws IOException {
		List<Path> sources;
		try (Stream<Path> files = Files.walk(MAIN)) {
			sources = files.filter(p -> p.toString().endsWith(".java")).toList();
		}
		boolean tableSeen = false;
		for (Path source : sources) {
			String text = Files.readString(source);
			tableSeen |= text.toLowerCase().contains("milk_intake_record");
			assertThat(offending(text)).as(source.toString()).isEmpty();
		}
		assertThat(sources).as("scanned files").extracting(p -> p.getFileName().toString())
				.contains("IntakeRepository.java", "IntakeService.java");
		assertThat(tableSeen).as("some source mentions milk_intake_record").isTrue();
	}
}
