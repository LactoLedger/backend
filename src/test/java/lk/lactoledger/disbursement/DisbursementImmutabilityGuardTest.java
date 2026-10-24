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
 * INV-08 as a text scan of DisbursementRepository: every UPDATE on the disbursement table sets only status,
 * proof_of_payment_file_ref and dispute_reason (never farmer_id, amount, method, disbursement_date, frequency_context,
 * initiating_staff_id or a reversal_* column), reversal columns are written only by INSERT, and nothing deletes from the
 * table (REQ-FUNC-DISB.6, .10; INV-07; ADR-0010 D6; ADR-0011 D8). Stage 3 added dispute_reason to the allowed columns.
 * Each rule is a function, shown to fail on fixtures. Plain JUnit: no Spring context, no container.
 * Traceability (SRS Appendix F): TC-WB-DISB-04, TC-WB-DISB-06, TC-WB-DISB-07.
 */
class DisbursementImmutabilityGuardTest {

	private static final Path REPOSITORY = Path.of("src", "main", "java", "lk", "lactoledger", "disbursement",
			"DisbursementRepository.java");
	/** The only columns an UPDATE may set (ADR-0011 D8). */
	private static final Set<String> ALLOWED_COLUMNS = Set.of("status", "proof_of_payment_file_ref", "dispute_reason");
	/** Core, link and staff columns no UPDATE may ever set (INV-08, INV-07). */
	private static final Set<String> NEVER_UPDATED = Set.of("farmer_id", "amount", "method", "disbursement_date",
			"frequency_context", "initiating_staff_id", "reversal_of_disbursement_id", "reversal_justification_file_ref");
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

	/** Columns of the never-updated set that an UPDATE assigns, as readable findings. */
	static List<String> neverUpdatedViolations(String source) {
		return updatedColumns(source).stream().filter(NEVER_UPDATED::contains).map(c -> "UPDATE sets " + c).toList();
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

	// Given fixture SQL that updates a status and the dispute reason, one that sets reversal columns, the initiating
	//       staff and the frequency, and one that only INSERTs the reversal columns
	// When the rules are applied
	// Then the dispute reason is allowed, the reversal, staff and frequency columns are reported by both rules, and an
	//      INSERT of reversal columns is not an UPDATE violation
	@Test
	void invariant7_givenFixtureSql_whenRulesApplied_thenReversalAndStaffColumnsOnlyViaInsert() {
		String allowed = "String A = \"UPDATE disbursement d SET d.status = 'DISPUTED', d.dispute_reason = :r WHERE x = 1\";";
		String bad = "String A = \"UPDATE disbursement SET reversal_of_disbursement_id = :o, "
				+ "reversal_justification_file_ref = :j, initiating_staff_id = :s, frequency_context = 'WEEKLY' WHERE x = 1\";";
		String insert = "String A = \"INSERT INTO disbursement (disbursement_id, reversal_of_disbursement_id, "
				+ "reversal_justification_file_ref) SELECT :n, o.disbursement_id, :j FROM disbursement o WHERE x = 1\";";

		assertThat(violations(allowed, ALLOWED_COLUMNS)).isEmpty();
		assertThat(neverUpdatedViolations(allowed)).isEmpty();
		assertThat(neverUpdatedViolations(bad)).containsExactlyInAnyOrder("UPDATE sets reversal_of_disbursement_id",
				"UPDATE sets reversal_justification_file_ref", "UPDATE sets initiating_staff_id",
				"UPDATE sets frequency_context");
		assertThat(violations(bad, ALLOWED_COLUMNS)).hasSize(4);
		assertThat(violations(insert, ALLOWED_COLUMNS)).isEmpty();
		assertThat(updatedColumns(insert)).isEmpty();
	}

	// Given DisbursementRepository
	// When scanning its SQL
	// Then all five UPDATE assignments are found, they set only status, proof_of_payment_file_ref and dispute_reason, no
	//      core, link or staff column is ever updated, and nothing deletes
	@Test
	void invariant8_givenDisbursementRepository_whenScanningSql_thenOnlyStatusFileRefAndDisputeReasonAreUpdated()
			throws IOException {
		String source = Files.readString(REPOSITORY);

		assertThat(updatedColumns(source)).as("scan is meaningful").containsExactly("status",
				"proof_of_payment_file_ref", "status", "status", "dispute_reason");
		assertThat(violations(source, ALLOWED_COLUMNS)).isEmpty();
		assertThat(neverUpdatedViolations(source)).isEmpty();
	}
}
