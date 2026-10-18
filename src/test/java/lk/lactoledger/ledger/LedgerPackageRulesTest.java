package lk.lactoledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Structure of the Ledger module (REQ-FUNC-LEDGER.5, ADR-0007 L3, L6, L7): only the ledger package may use
 * LedgerRepository, LockedLedger cannot be constructed from outside, and no float/double in the package. Each rule is a
 * function, shown to fail on fixtures.
 * Traceability (SRS Appendix F): TC-WB-LEDGER-04.
 */
class LedgerPackageRulesTest {

	private static final Path LEDGER_SOURCES = Path.of("src", "main", "java", "lk", "lactoledger", "ledger");
	private static final Pattern FLOATING_POINT = Pattern.compile("\\b(float|double|Float|Double)\\b");

	// ---- fixtures: nested in this package, which the project-wide rules below skip by name ----------------

	/** Stands in for a class outside the ledger package that uses the repository. */
	abstract static class OutsideUserFixture {
		LedgerRepository repository;
	}

	abstract static class UnrelatedFixture {
		String text;
	}

	// ---- rules --------------------------------------------------------------------------------------------

	/** Classes outside the given package prefix that depend directly on LedgerRepository. */
	static List<String> repositoryUsersOutside(JavaClasses classes, String allowedPackagePrefix) {
		return classes.stream().filter(c -> !c.getPackageName().startsWith(allowedPackagePrefix) || isFixture(c))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getName().equals(LedgerRepository.class.getName())))
				.map(JavaClass::getName).toList();
	}

	private static boolean isFixture(JavaClass c) {
		return c.getName().contains("Fixture");
	}

	/** Names of the public constructors of the class. */
	static List<String> publicConstructors(Class<?> type) {
		return java.util.Arrays.stream(type.getDeclaredConstructors()).filter(c -> Modifier.isPublic(c.getModifiers()))
				.map(c -> type.getSimpleName()).toList();
	}

	/** Code lines (comments excluded) that mention float or double as a whole word, under root. */
	static List<String> floatingPointLines(Path root) throws IOException {
		try (Stream<Path> files = Files.walk(root)) {
			return files.filter(f -> f.toString().endsWith(".java")).flatMap(f -> lines(f).stream())
					.filter(l -> !isComment(l.trim())).filter(l -> FLOATING_POINT.matcher(withoutTrailingComment(l)).find())
					.toList();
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

	private static JavaClasses fixtures() {
		return new ClassFileImporter().importClasses(OutsideUserFixture.class, UnrelatedFixture.class);
	}

	// ---- the rules can fail -------------------------------------------------------------------------------

	// Given fixtures, a class with a public constructor, and sample sources with and without float/double
	// When the rules are applied
	// Then only the offenders are reported
	@Test
	void reqFuncLedger5_givenFixtures_whenRulesApplied_thenOnlyOffendersReported(@TempDir Path dir)
			throws IOException {
		assertThat(repositoryUsersOutside(fixtures(), "lk.lactoledger.ledger"))
				.containsExactly(OutsideUserFixture.class.getName());

		assertThat(publicConstructors(LedgerEntryResult.class)).isNotEmpty();
		assertThat(publicConstructors(LockedLedger.class)).isEmpty();

		Files.writeString(dir.resolve("Bad.java"),
				"double x = 1.0;\n// a double in a comment\nprivate float y;\nBigDecimal Doubled = null;\n");
		Files.writeString(dir.resolve("Good.java"), "BigDecimal money = BigDecimal.ZERO; // not a float\n");
		assertThat(floatingPointLines(dir)).containsExactlyInAnyOrder("double x = 1.0;", "private float y;");
	}

	// ---- the rules hold for the project -------------------------------------------------------------------

	// Given every main class
	// When looking for users of LedgerRepository
	// Then only classes in lk.lactoledger.ledger depend on it
	@Test
	void reqFuncLedger5_givenMainClasses_whenLookingForRepositoryUsers_thenOnlyLedgerPackage() {
		JavaClasses main = main();
		assertThat(main.contain(LedgerRepository.class)).isTrue();
		assertThat(repositoryUsersOutside(main, "lk.lactoledger.ledger")).isEmpty();
	}

	// Given the LockedLedger class
	// When its constructors are listed
	// Then none is public, so only LedgerService (same package) can create one
	@Test
	void reqFuncLedger5_givenLockedLedger_whenListingConstructors_thenNoneIsPublic() {
		assertThat(LockedLedger.class.getDeclaredConstructors()).isNotEmpty();
		assertThat(publicConstructors(LockedLedger.class)).isEmpty();
	}

	// Given the sources of the ledger package
	// When scanning for float and double
	// Then money never touches floating point
	@Test
	void reqFuncLedger5_givenLedgerSources_whenScanningForFloatingPoint_thenNone() throws IOException {
		assertThat(LEDGER_SOURCES).isDirectory();
		assertThat(floatingPointLines(LEDGER_SOURCES)).isEmpty();
	}
}
