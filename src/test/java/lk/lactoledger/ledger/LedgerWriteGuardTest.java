package lk.lactoledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Invariant 3 / REQ-FUNC-LEDGER.5 / REQ-NF-SAFE-2.1: nothing outside lk.lactoledger.ledger may mention the balance
 * column or the history table. A text scan of every main source file outside the Ledger package: no code line
 * (comments excluded) may contain either name. This covers every path in the module, the Intake increase, the
 * Disbursement decrease and the read-only audit alike, because they all live in the ledger package. Plain JUnit: no Spring context, no container.
 * Traceability (SRS Appendix F): TC-WB-LEDGER-04.
 */
class LedgerWriteGuardTest {

	private static final Path MAIN = Path.of("src", "main", "java");
	private static final Path LEDGER_PACKAGE = Path.of("lk", "lactoledger", "ledger");

	/** Lines of code (not comment lines) that mention ledger_balance or ledger_entry, in any case. */
	static List<String> offendingLines(List<String> lines) {
		return lines.stream().filter(l -> !isComment(l.trim())).filter(l -> {
			// sms_receipt.accumulated_ledger_balance (SRS B.7) is a copy on another table, not the Ledger's column.
			String lower = l.toLowerCase().replace("accumulated_ledger_balance", "");
			return lower.contains("ledger_balance") || lower.contains("ledger_entry");
		}).toList();
	}

	private static boolean isComment(String trimmed) {
		return trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*");
	}

	// Given sample lines that write, read and merely document the column and the table
	// When the rule is applied
	// Then the code lines are reported and the comment lines are not (so the rule can fail)
	@Test
	void reqFuncLedger5_givenSampleLines_whenRuleApplied_thenOnlyCodeLinesAreReported() {
		List<String> sample = List.of("\"UPDATE farmer SET ledger_balance = 0 WHERE farmer_id = :id\"",
				"+ \"INSERT INTO LEDGER_ENTRY (ledger_entry_id) VALUES (:id)\"",
				"\"SELECT 1 FROM Ledger_Entry\"", " * Nothing here writes ledger_balance or ledger_entry.",
				"// ledger_entry stays with the Ledger module", "/* ledger_balance */",
				"SELECT farmer_id FROM farmer", "INSERT INTO sms_receipt (accumulated_ledger_balance) VALUES (:b)",
				"UPDATE farmer SET ledger_balance = 0 -- copy: accumulated_ledger_balance");
		assertThat(offendingLines(sample)).containsExactly(sample.get(0), sample.get(1), sample.get(2),
				sample.get(8));
	}

	// Given every main source file outside the ledger package
	// When scanning for ledger_balance and ledger_entry
	// Then no code line mentions either
	@Test
	void reqFuncLedger5_invariant3_givenSourcesOutsideLedgerPackage_whenScanning_thenNothingMentionsLedgerStorage()
			throws IOException {
		List<Path> sources;
		try (Stream<Path> files = Files.walk(MAIN)) {
			sources = files.filter(p -> p.toString().endsWith(".java"))
					.filter(p -> !MAIN.relativize(p).startsWith(LEDGER_PACKAGE)).toList();
		}
		assertThat(sources).as("scanned files").extracting(p -> p.getFileName().toString())
				.contains("FarmerRepository.java", "FarmerCCService.java");
		for (Path source : sources) {
			assertThat(offendingLines(Files.readAllLines(source))).as(source.toString()).isEmpty();
		}
	}

	// Given the Ledger package itself
	// When the scan roots are listed
	// Then the ledger sources are the ones excluded, and they do mention the storage (the scan is meaningful)
	@Test
	void reqFuncLedger5_givenLedgerPackage_whenScanned_thenItIsTheOnlyPlaceMentioningLedgerStorage()
			throws IOException {
		List<String> lines = Files.readAllLines(MAIN.resolve(LEDGER_PACKAGE).resolve("LedgerRepository.java"));
		assertThat(offendingLines(lines)).isNotEmpty();
	}
}
