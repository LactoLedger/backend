package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Invariant 3 / REQ-FUNC-LEDGER.5: only the Ledger module writes farmer.ledger_balance. A text scan of the Farmer
 * package: no code line (comments excluded) may mention the column at all, so no SQL here can read or write it.
 * Plain JUnit: no Spring context, no container.
 */
class FarmerLedgerWriteGuardTest {

	private static final Path FARMER_PACKAGE = Path.of("src", "main", "java", "lk", "lactoledger", "farmer");

	/** Lines of code (not comment lines) that mention ledger_balance, in any case. */
	static List<String> offendingLines(List<String> lines) {
		return lines.stream().filter(l -> !isComment(l.trim()))
				.filter(l -> l.toLowerCase().contains("ledger_balance")).toList();
	}

	private static boolean isComment(String trimmed) {
		return trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*");
	}

	// Given sample lines that write, read and merely document the column
	// When the rule is applied
	// Then the SQL lines are reported and the comment lines are not (so the rule can fail)
	@Test
	void reqFuncLedger5_givenSampleLines_whenRuleApplied_thenOnlyCodeLinesAreReported() {
		List<String> sample = List.of("\"UPDATE farmer SET ledger_balance = 0 WHERE farmer_id = :id\"",
				"+ \"INSERT INTO farmer (farmer_id, LEDGER_BALANCE) VALUES (:id, 0)\"",
				" * Nothing here writes ledger_balance.", "// ledger_balance stays with the Ledger module",
				"/* ledger_balance */", "SELECT farmer_id FROM farmer");
		assertThat(offendingLines(sample)).containsExactly(sample.get(0), sample.get(1));
	}

	// Given every source file of the Farmer package
	// When scanning for the ledger_balance column
	// Then no SQL or code line mentions it
	@Test
	void reqFuncLedger5_invariant3_givenFarmerPackageSources_whenScanning_thenNothingWritesLedgerBalance()
			throws IOException {
		List<Path> sources;
		try (Stream<Path> files = Files.list(FARMER_PACKAGE)) {
			sources = files.filter(p -> p.toString().endsWith(".java")).toList();
		}
		assertThat(sources).as("scanned files").extracting(p -> p.getFileName().toString())
				.contains("FarmerRepository.java", "FarmerCCService.java");
		for (Path source : sources) {
			assertThat(offendingLines(Files.readAllLines(source))).as(source.getFileName().toString()).isEmpty();
		}
	}
}
