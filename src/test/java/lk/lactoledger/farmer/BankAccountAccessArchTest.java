package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import lk.lactoledger.auth.PhoneType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-0006 D3 and REQ-FUNC-FARMCC.4 as structure: only the protector (and the existing JWT signer) imports javax.crypto,
 * only FarmerRepository mentions the bank account column, and SMS Receipt code never depends on the phone type.
 * Each rule is a function, shown to fail on fixtures. The behavioural regression test for the last rule arrives with
 * Epic 7 (Appendix F traceability).
 * Traceability (SRS Appendix F): TC-BB-FARMCC-03, TC-BB-FARMCC-04.
 */
class BankAccountAccessArchTest {

	/**
	 * Classes allowed to import javax.crypto: the bank account protector, the Proof of Payment file storage (ADR-0010 D8), the
	 * mobile number protector and the mobile number blind index (ADR-0015 D12; the V17 migration uses them and imports no
	 * crypto itself), and the HS256 signer of ADR-0002 (it needs a
	 * SecretKeySpec; it never touches bank data).
	 */
	static final Set<String> CRYPTO_USERS = Set.of("AesGcmBankAccountProtector", "JwtTokenProvider",
			"EncryptedFileProofStorage", "AesGcmPiiProtector", "HmacMobileNumberIndex");
	static final Set<String> BANK_COLUMN_USERS = Set.of("FarmerRepository.java");

	// ---- fixtures: nested, so the project-wide rules skip them (same convention as the other arch tests) ------

	abstract static class CryptoFixture {
		javax.crypto.Cipher cipher;
	}

	abstract static class PlainFixture {
		String text;
	}

	abstract static class PhoneTypeFixture {
		PhoneType type;
	}

	// ---- rules --------------------------------------------------------------------------------------------

	/** Classes with a direct dependency on javax.crypto, except the allowed ones. */
	static List<String> cryptoImporters(JavaClasses classes, Set<String> allowed) {
		return classes.stream().filter(c -> !allowed.contains(c.getSimpleName()))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getPackageName().startsWith("javax.crypto")))
				.map(JavaClass::getName).toList();
	}

	/** File names under root that contain the text. */
	static List<String> filesMentioning(Path root, String text) throws IOException {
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

	/** Classes in the package pattern that depend on auth.PhoneType. */
	static List<String> phoneTypeUsersIn(JavaClasses classes, String packagePattern) {
		return classes.stream().filter(c -> c.getPackageName().matches(packagePattern))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getName().equals(PhoneType.class.getName())))
				.map(JavaClass::getName).toList();
	}

	private static JavaClasses main() {
		return new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("lk.lactoledger");
	}

	private static JavaClasses fixtures() {
		return new ClassFileImporter().importClasses(CryptoFixture.class, PlainFixture.class, PhoneTypeFixture.class);
	}

	// ---- the rules can fail -------------------------------------------------------------------------------

	// Given fixtures that do and do not use javax.crypto, the bank column or PhoneType
	// When the rules are applied
	// Then only the offending fixture is reported, and the allow list silences it
	@Test
	void reqFuncFarmcc3_givenFixtures_whenRulesApplied_thenOnlyOffendersReported(@TempDir Path dir)
			throws IOException {
		JavaClasses fixtures = fixtures();
		assertThat(cryptoImporters(fixtures, Set.of())).containsExactly(CryptoFixture.class.getName());
		assertThat(cryptoImporters(fixtures, Set.of("CryptoFixture"))).isEmpty();

		Files.writeString(dir.resolve("Leaky.java"), "String sql = \"SELECT bank_account_number FROM farmer\";");
		Files.writeString(dir.resolve("Clean.java"), "String sql = \"SELECT farmer_id FROM farmer\";");
		assertThat(filesMentioning(dir, "bank_account_number")).containsExactly("Leaky.java");

		assertThat(phoneTypeUsersIn(fixtures, "lk\\.lactoledger\\.farmer"))
				.containsExactly(PhoneTypeFixture.class.getName());
		assertThat(phoneTypeUsersIn(fixtures, "lk\\.lactoledger\\.notification.*")).isEmpty();
	}

	// ---- the rules hold for the project -------------------------------------------------------------------

	// Given every main class
	// When looking for users of javax.crypto
	// Then only the bank account protector and the JWT signer import it
	@Test
	void reqFuncFarmcc3_givenMainClasses_whenLookingForJavaxCrypto_thenOnlyProtectorAndJwtSigner() {
		JavaClasses classes = main();
		assertThat(classes.contain("lk.lactoledger.common.security.AesGcmBankAccountProtector")).isTrue();
		assertThat(cryptoImporters(classes, CRYPTO_USERS)).isEmpty();
	}

	// Given the main sources
	// When searching for the bank account column
	// Then only FarmerRepository mentions it
	@Test
	void reqFuncFarmcc3_givenMainSources_whenSearchingBankAccountColumn_thenOnlyFarmerRepository() throws IOException {
		assertThat(filesMentioning(Path.of("src", "main", "java"), "bank_account_number"))
				.containsExactlyInAnyOrderElementsOf(BANK_COLUMN_USERS);
	}

	// Given every class in lk.lactoledger.notification (empty today) and its sources
	// When looking for the phone type
	// Then nothing there depends on auth.PhoneType or mentions phone_type (REQ-FUNC-FARMCC.4: SMS Receipt
	//      eligibility never depends on phone type)
	@Test
	void reqFuncFarmcc4_givenNotificationPackage_whenLookingForPhoneType_thenNoDependency() throws IOException {
		assertThat(phoneTypeUsersIn(main(), "lk\\.lactoledger\\.notification.*")).isEmpty();
		Path notification = Path.of("src", "main", "java", "lk", "lactoledger", "notification");
		assertThat(filesMentioning(notification, "phone_type")).isEmpty();
		assertThat(filesMentioning(notification, "PhoneType")).isEmpty();
	}
}
