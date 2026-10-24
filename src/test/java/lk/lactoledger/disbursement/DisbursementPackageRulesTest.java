package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Structure of the Disbursement package: only DisbursementService uses DisbursementRepository, the package never
 * touches the Ledger's storage (LedgerRepository) or notification, and money never touches float/double (INV-01,
 * INV-05). Each rule is a function, shown to fail on fixtures. Traceability (SRS Appendix F): TC-WB-DISB-01, TC-WB-DISB-02.
 */
class DisbursementPackageRulesTest {

	private static final Path SOURCES = Path.of("src", "main", "java", "lk", "lactoledger", "disbursement");
	private static final Pattern FLOATING_POINT = Pattern.compile("\\b(float|double|Float|Double)\\b");
	private static final List<String> FORBIDDEN = List.of("ledgerrepository", "lk.lactoledger.notification",
			"smsgateway");

	// ---- fixtures -----------------------------------------------------------------------------------------

	/** Stands in for the Ledger's repository, whose real name contains the forbidden word. */
	abstract static class LedgerRepositoryFixture {
	}

	abstract static class LedgerStorageUserFixture {
		LedgerRepositoryFixture storage;
	}

	abstract static class RepositoryUserFixture {
		DisbursementRepository repository;
	}

	abstract static class StorageUserFixture {
		ProofStorage storage;
	}

	abstract static class CryptoUserFixture {
		javax.crypto.Cipher cipher;
	}

	// ---- rules --------------------------------------------------------------------------------------------

	/** Classes in the package pattern with a dependency on a class whose name contains a forbidden word. */
	static List<String> dependingOnForbidden(JavaClasses classes, String packagePattern, List<String> forbidden) {
		return classes.stream().filter(c -> c.getPackageName().matches(packagePattern))
				.filter(c -> c.getDirectDependenciesFromSelf().stream().anyMatch(d -> {
					String target = d.getTargetClass().getName().toLowerCase();
					return forbidden.stream().anyMatch(target::contains);
				})).map(JavaClass::getName).toList();
	}

	/** Classes other than the allowed one that depend directly on DisbursementRepository. */
	static List<String> repositoryUsersExcept(JavaClasses classes, String allowedSimpleName) {
		return classes.stream().filter(c -> !c.getSimpleName().equals(allowedSimpleName))
				.filter(c -> !c.getSimpleName().equals("DisbursementRepository"))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getName().equals(DisbursementRepository.class.getName())))
				.map(JavaClass::getName).toList();
	}

	/** Classes other than the allowed ones that depend directly on the target class. */
	static List<String> usersOfExcept(JavaClasses classes, Class<?> target, Set<String> allowedSimpleNames) {
		return classes.stream().filter(c -> !allowedSimpleNames.contains(c.getSimpleName()))
				.filter(c -> !c.getName().equals(target.getName()))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getName().equals(target.getName())))
				.map(JavaClass::getName).toList();
	}

	/** Classes in the package pattern that depend on javax.crypto, except the allowed ones. */
	static List<String> cryptoImportersIn(JavaClasses classes, String packagePattern, Set<String> allowedSimpleNames) {
		return classes.stream().filter(c -> c.getPackageName().matches(packagePattern))
				.filter(c -> !allowedSimpleNames.contains(c.getSimpleName()))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getPackageName().startsWith("javax.crypto")))
				.map(JavaClass::getName).toList();
	}

	static List<String> floatingPointLines(Path root) throws IOException {
		try (Stream<Path> files = Files.walk(root)) {
			return files.filter(f -> f.toString().endsWith(".java")).flatMap(f -> lines(f).stream())
					.filter(l -> !isComment(l.trim()))
					.filter(l -> FLOATING_POINT.matcher(withoutTrailingComment(l)).find()).toList();
		}
	}

	private static String withoutTrailingComment(String line) {
		int comment = line.indexOf("//");
		return comment < 0 ? line : line.substring(0, comment);
	}

	private static List<String> lines(Path file) {
		try {
			return Files.readAllLines(file);
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private static boolean isComment(String trimmed) {
		return trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*");
	}

	private static JavaClasses main() {
		return new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("lk.lactoledger");
	}

	// ---- the rules can fail -------------------------------------------------------------------------------

	// Given fixtures that use a Ledger storage class and the repository, and sample sources with and without float/double
	// When the rules are applied
	// Then only the offenders are reported
	@Test
	void reqFuncDisb1_givenFixtures_whenRulesApplied_thenOnlyOffendersReported(@TempDir Path dir) throws IOException {
		JavaClasses fixtures = new ClassFileImporter().importClasses(LedgerStorageUserFixture.class,
				LedgerRepositoryFixture.class, RepositoryUserFixture.class);
		assertThat(dependingOnForbidden(fixtures, "lk\\.lactoledger\\.disbursement", FORBIDDEN))
				.containsExactly(LedgerStorageUserFixture.class.getName());
		assertThat(repositoryUsersExcept(fixtures, "SomeoneElse")).containsExactly(RepositoryUserFixture.class.getName());
		assertThat(repositoryUsersExcept(fixtures, "RepositoryUserFixture")).isEmpty();

		Files.writeString(dir.resolve("Bad.java"), "double x = 1.0;\n// double in a comment\nprivate float y;\n");
		Files.writeString(dir.resolve("Good.java"), "BigDecimal money = BigDecimal.ZERO; // not a float\n");
		assertThat(floatingPointLines(dir)).containsExactlyInAnyOrder("double x = 1.0;", "private float y;");
	}

	// Given fixtures that use ProofStorage and javax.crypto
	// When the rules are applied
	// Then only the offenders are reported, and an allowed class is not
	@Test
	void reqNfSec31_givenFixtures_whenStorageAndCryptoRulesApplied_thenOnlyOffendersReported() {
		JavaClasses fixtures = new ClassFileImporter().importClasses(StorageUserFixture.class, CryptoUserFixture.class);

		assertThat(usersOfExcept(fixtures, ProofStorage.class, Set.of("SomeoneElse")))
				.containsExactly(StorageUserFixture.class.getName());
		assertThat(usersOfExcept(fixtures, ProofStorage.class, Set.of("StorageUserFixture"))).isEmpty();
		assertThat(cryptoImportersIn(fixtures, "lk\\.lactoledger\\.disbursement", Set.of("SomeoneElse")))
				.containsExactly(CryptoUserFixture.class.getName());
		assertThat(cryptoImportersIn(fixtures, "lk\\.lactoledger\\.disbursement", Set.of("CryptoUserFixture")))
				.isEmpty();
	}

	// ---- the rules hold for the project -------------------------------------------------------------------

	// Given every main class in lk.lactoledger.disbursement
	// When looking for dependencies on the Ledger's repository or on notification
	// Then there are none: the Ledger is reached only through LedgerService (INV-05)
	@Test
	void reqFuncDisb1_givenDisbursementPackage_whenLookingForLedgerStorageOrNotification_thenNone() {
		JavaClasses main = main();
		assertThat(main.contain(DisbursementService.class)).isTrue();
		assertThat(dependingOnForbidden(main, "lk\\.lactoledger\\.disbursement.*", FORBIDDEN)).isEmpty();
	}

	// Given every main class
	// When looking for users of DisbursementRepository
	// Then only DisbursementService depends on it
	@Test
	void reqFuncDisb1_givenMainClasses_whenLookingForRepositoryUsers_thenOnlyDisbursementService() {
		assertThat(repositoryUsersExcept(main(), "DisbursementService")).isEmpty();
	}

	// Given every main class
	// When looking for users of ProofStorage
	// Then only DisbursementService uses it (and EncryptedFileProofStorage, which implements it)
	@Test
	void reqNfSec31_givenMainClasses_whenLookingForProofStorageUsers_thenOnlyDisbursementService() {
		assertThat(usersOfExcept(main(), ProofStorage.class, Set.of("DisbursementService", "EncryptedFileProofStorage")))
				.isEmpty();
	}

	// Given every main class in lk.lactoledger.disbursement
	// When looking for javax.crypto imports
	// Then only EncryptedFileProofStorage has any
	@Test
	void reqNfSec31_givenDisbursementPackage_whenLookingForJavaxCrypto_thenOnlyEncryptedFileProofStorage() {
		JavaClasses main = main();
		assertThat(main.contain(EncryptedFileProofStorage.class)).isTrue();
		assertThat(cryptoImportersIn(main, "lk\\.lactoledger\\.disbursement.*", Set.of("EncryptedFileProofStorage")))
				.isEmpty();
	}

	// Given the sources of the disbursement package
	// When scanning for float and double
	// Then money never touches floating point (Invariant 1)
	@Test
	void invariant1_givenDisbursementSources_whenScanningForFloatingPoint_thenNone() throws IOException {
		assertThat(SOURCES).isDirectory();
		assertThat(floatingPointLines(SOURCES)).isEmpty();
	}
}
