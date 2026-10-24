package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * TBD-03 (REQ-FUNC-DISB.8, Rule 7 approval) stays visible in the code: DisbursementService must keep the exact open-item
 * comment right where the approving staff id is used, so removing the self-approval marker needs a conscious
 * documentation decision (ADR-0011 D9). The rule is a function, shown to fail on fixtures. Plain JUnit: no Spring context.
 * Traceability (SRS Appendix F): TC-WB-DISB-08.
 */
class DisbursementTbd03CommentGuardTest {

	private static final Path SERVICE = Path.of("src", "main", "java", "lk", "lactoledger", "disbursement",
			"DisbursementService.java");
	/** The comment text, exactly as the project owner specified it. */
	static final String COMMENT = "// OPEN ITEM — TBD-03: currently self-approved, approvingStaffId is NOT validated against "
			+ "original.initiatingStaffId; do not remove this comment without an explicit knowledge_base.md update.";

	/** True when a line is exactly the comment and the next two lines use approvingStaffId. */
	static boolean hasMarkerBeforeApproverUse(List<String> lines) {
		for (int i = 0; i < lines.size(); i++) {
			if (lines.get(i).trim().equals(COMMENT)) {
				return lines.subList(i + 1, Math.min(lines.size(), i + 3)).stream()
						.anyMatch(l -> l.contains("approvingStaffId"));
			}
		}
		return false;
	}

	// Given fixture sources with the exact comment, without it, with changed wording, and with it far from the use
	// When the rule is applied
	// Then only the first passes (so the rule can fail)
	@Test
	void reqFuncDisb8_tbd03_givenFixtureSources_whenRuleApplied_thenOnlyExactCommentNextToUsePasses() {
		List<String> good = List.of("\t\t" + COMMENT, "\t\tint n = repository.insertReversal(scope, id, newId, approvingStaffId);");
		List<String> missing = List.of("\t\tint n = repository.insertReversal(scope, id, newId, approvingStaffId);");
		List<String> reworded = List.of("\t\t// OPEN ITEM — TBD-03: self-approved for now.",
				"\t\tint n = repository.insertReversal(scope, id, newId, approvingStaffId);");
		List<String> shortened = List.of("\t\t" + COMMENT.replace(" do not remove this comment without an explicit knowledge_base.md update.", ""),
				"\t\tint n = repository.insertReversal(scope, id, newId, approvingStaffId);");
		List<String> far = List.of("\t\t" + COMMENT, "\t\tint a = 1;", "\t\tint b = 2;",
				"\t\tint n = repository.insertReversal(scope, id, newId, approvingStaffId);");

		assertThat(hasMarkerBeforeApproverUse(good)).isTrue();
		assertThat(hasMarkerBeforeApproverUse(missing)).isFalse();
		assertThat(hasMarkerBeforeApproverUse(reworded)).isFalse();
		assertThat(hasMarkerBeforeApproverUse(shortened)).isFalse();
		assertThat(hasMarkerBeforeApproverUse(far)).isFalse();
	}

	// Given DisbursementService
	// When scanning its source
	// Then the exact TBD-03 comment is there, next to the use of approvingStaffId
	@Test
	void reqFuncDisb8_tbd03_givenDisbursementService_whenScanning_thenExactOpenItemCommentPresent() throws IOException {
		assertThat(hasMarkerBeforeApproverUse(Files.readAllLines(SERVICE))).isTrue();
	}
}
