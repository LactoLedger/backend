package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-0015 D1, D12 as structure, in the style of the bank account column rule of {@link BankAccountAccessArchTest}: only
 * the three repositories and the V17 migration class name the mobile number column in main code, so the stored form
 * (ciphertext plus hash) cannot leak through a new query. The rule is shown to fail on a fixture.
 * Traceability (SRS Appendix F): TC-WB-PDPA-01.
 */
class MobileNumberAccessArchTest {

	static final Set<String> MOBILE_COLUMN_USERS = Set.of("FarmerRepository.java", "PortalLoginRepository.java",
			"SmsReceiptRepository.java", "V17__encrypt_farmer_mobile_numbers.java");

	private static List<String> filesMentioning(Path root, String text) throws IOException {
		try (Stream<Path> files = Files.walk(root)) {
			return files.filter(f -> f.toString().endsWith(".java")).filter(f -> read(f).contains(text))
					.map(f -> f.getFileName().toString()).toList();
		}
	}

	private static String read(Path file) {
		try {
			return Files.readString(file);
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	// Given fixtures that do and do not name the column
	// When the rule is applied
	// Then only the offending file is reported
	@Test
	void reqFuncPdpa4_givenFixtures_whenSearchingMobileColumn_thenOnlyOffenderReported(@TempDir Path dir)
			throws IOException {
		Files.writeString(dir.resolve("Leaky.java"), "String sql = \"SELECT mobile_number FROM farmer\";");
		Files.writeString(dir.resolve("Clean.java"), "String sql = \"SELECT farmer_id FROM farmer\";");
		assertThat(filesMentioning(dir, "mobile_number")).containsExactly("Leaky.java");
	}

	// Given the main sources
	// When searching for the mobile number column (also inside farmer_mobile_number and mobile_number_hash)
	// Then only FarmerRepository, PortalLoginRepository, SmsReceiptRepository and the V17 migration mention it
	@Test
	void reqFuncPdpa4_givenMainSources_whenSearchingMobileColumn_thenOnlyThreeRepositoriesAndV17()
			throws IOException {
		assertThat(filesMentioning(Path.of("src", "main", "java"), "mobile_number"))
				.containsExactlyInAnyOrderElementsOf(MOBILE_COLUMN_USERS);
	}
}
