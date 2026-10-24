package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * INV-08 as a text scan of DisbursementRepository: every UPDATE on the disbursement table sets only status and
 * proof_of_payment_file_ref (never farmer_id, amount, method or disbursement_date), and nothing deletes from it
 * (REQ-FUNC-DISB.10, ADR-0010 D6). The rule is a function, shown to fail on fixtures. Stage 3 will extend the allowed
 * columns with the dispute and Reversal fields. Plain JUnit: no Spring context, no container.
 * Traceability (SRS Appendix F): TC-WB-DISB-04, TC-WB-DISB-06.
 */
class DisbursementImmutabilityGuardTest {

	private static final Path REPOSITORY = Path.of("src", "main", "java", "lk", "lactoledger", "disbursement",
			"DisbursementRepository.java");
	/** The only columns an UPDATE may set in this stage. */
	private static final Set<String> ALLOWED_COLUMNS = Set.of("status", "proof_of_payment_file_ref");
	private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
	private static final Pattern LINE_COMMENT = Pattern.compile("//[^\\n]*");
	private static final Pattern CONCATENATION = Pattern.compile("\"\\s*\\+\\s*\"");
	private static final Pattern UPDATE = Pattern.compile("UPDATE\\s+disbursement\\b.*?\\bSET\\b(.*?)\\bWHERE\\b",
			Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
	private static final Pattern DELETE = Pattern.compile("DELETE\\s+FROM\\s+disbursement\\b",
			Pattern.CASE_INSENSITIVE);

	/** The source without comments, with string concatenations joined, so a split SQL string reads as one. */
	static String code(String source) {
		String noBlock = BLOCK_COMMENT.matcher(source).replaceAll(" ");
		String noLine = LINE_COMMENT.matcher(noBlock).replaceAll(" ");
		return CONCATENATION.matcher(noLine).replaceAll("");
	}

	/** Column names assigned by each UPDATE on disbursement, without any alias prefix. */
	static List<String> updatedColumns(String source) {
		List<String> columns = new ArrayList<>();
		Matcher update = UPDATE.matcher(code(source));
		while (update.find()) {
			for (String assignment : update.group(1).split(",")) {
				String left = assignment.split("=")[0].trim();
				columns.add(left.substring(left.lastIndexOf('.') + 1).toLowerCase());
			}
		}
		return columns;
	}

	/** Columns an UPDATE sets that are not allowed, and any DELETE, as readable findings. */
	static List<String> violations(String source, Set<String> allowed) {
		List<String> found = new ArrayList<>();
		updatedColumns(source).stream().filter(c -> !allowed.contains(c)).forEach(c -> found.add("UPDATE sets " + c));
		if (DELETE.matcher(code(source)).find()) {
			found.add("DELETE FROM disbursement");
		}
		return found;
	}

	// Given fixture SQL that updates amount, farmer_id and the allowed columns through an alias, and one that deletes
	// When the rule is applied
	// Then the forbidden columns and the DELETE are reported, and the allowed update is not (so the rule can fail)
	@Test
	void invariant8_givenFixtureSql_whenRuleApplied_thenOnlyForbiddenColumnsAndDeletesReported() {
		String bad = "String A = \"UPDATE disbursement d JOIN farmer f ON f.farmer_id = d.farmer_id \"\n"
				+ "  + \"SET d.status = 'X', d.amount = :a, farmer_id = :f WHERE d.disbursement_id = :id\";\n"
				+ "String B = \"DELETE FROM disbursement WHERE disbursement_id = :id\";\n"
				+ "String C = \"UPDATE disbursement SET method = :m, disbursement_date = :d WHERE x = 1\";\n";
		String good = "String A = \"UPDATE disbursement d SET d.status = 'CONFIRMED', d.proof_of_payment_file_ref = :r \"\n"
				+ "  + \"WHERE d.disbursement_id = :id\"; // UPDATE disbursement SET amount = 1 WHERE x\n"
				+ "/* DELETE FROM disbursement */";

		assertThat(violations(bad, ALLOWED_COLUMNS)).containsExactlyInAnyOrder("UPDATE sets amount",
				"UPDATE sets farmer_id", "DELETE FROM disbursement", "UPDATE sets method",
				"UPDATE sets disbursement_date");
		assertThat(updatedColumns(good)).containsExactly("status", "proof_of_payment_file_ref");
		assertThat(violations(good, ALLOWED_COLUMNS)).isEmpty();
	}

	// Given DisbursementRepository
	// When scanning its SQL
	// Then both UPDATEs are found, they set only status and proof_of_payment_file_ref, and nothing deletes
	@Test
	void invariant8_givenDisbursementRepository_whenScanningSql_thenOnlyStatusAndFileRefAreUpdated() throws IOException {
		String source = Files.readString(REPOSITORY);

		assertThat(updatedColumns(source)).as("scan is meaningful").containsExactly("status",
				"proof_of_payment_file_ref", "status");
		assertThat(violations(source, ALLOWED_COLUMNS)).isEmpty();
	}
}
