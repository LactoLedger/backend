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
 * ADR-0015 D19 as structure, in the style of {@link MobileNumberAccessArchTest}: only {@code FarmerRepository} and the
 * V21 migration class name the three protected text columns in main code, so the stored form (ciphertext) cannot leak
 * through a new query. The rule is shown to fail on a fixture.
 * Traceability (SRS Appendix F): TC-WB-PDPA-01.
 */
class FarmerTextColumnAccessArchTest {

	static final Set<String> TEXT_COLUMN_USERS = Set.of("FarmerRepository.java",
			"V21__encrypt_farmer_contact_and_bank_text.java");
	static final List<String> COLUMNS = List.of("contact_details", "bank_name", "bank_account_holder_name");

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

	// Given fixtures that do and do not name a column
	// When the rule is applied
	// Then only the offending file is reported
	@Test
	void reqFuncPdpa4_givenFixtures_whenSearchingTextColumn_thenOnlyOffenderReported(@TempDir Path dir)
			throws IOException {
		Files.writeString(dir.resolve("Leaky.java"), "String sql = \"SELECT bank_name FROM farmer\";");
		Files.writeString(dir.resolve("Clean.java"), "String sql = \"SELECT farmer_id FROM farmer\";");
		assertThat(filesMentioning(dir, "bank_name")).containsExactly("Leaky.java");
	}

	// Given the main sources
	// When searching for each of the three protected text columns
	// Then only FarmerRepository and the V21 migration mention them
	@Test
	void reqFuncPdpa4_givenMainSources_whenSearchingTextColumns_thenOnlyRepositoryAndV21() throws IOException {
		for (String column : COLUMNS) {
			assertThat(filesMentioning(Path.of("src", "main", "java"), column))
					.as(column).isSubsetOf(TEXT_COLUMN_USERS).isNotEmpty();
		}
	}
}
