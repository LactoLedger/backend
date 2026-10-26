package lk.lactoledger.ledger;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Modifier;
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

	/** Stands in for a class inside the ledger package, other than LedgerService, that reaches the SQL. */
	abstract static class InsideRepositoryUserFixture {
		LedgerRepository repository;
	}

	/** Stands in for a class outside the ledger package that uses a public type missing from the allowlist. */
	abstract static class OutsideInternalUserFixture {
		LedgerBalances balances;
		LedgerService service;
	}

	/** Stands in for a class that does its own balance arithmetic. */
	abstract static class InlineArithmeticFixture {
		java.math.BigDecimal take(java.math.BigDecimal balance, java.math.BigDecimal amount) {
			return balance.subtract(amount);
		}
	}

	/** The public types a class outside the package may depend on; a new public type must be added on purpose. */
	static final Set<String> PUBLIC_API = Set.of(LedgerService.class.getName(), LockedLedger.class.getName(),
			LedgerEntryResult.class.getName(), LedgerAudit.class.getName(),
			InsufficientLedgerBalanceException.class.getName(), UnsupportedLedgerMutationException.class.getName(),
			// Read-only row of the ACCESS export of a Data Subject request (ADR-0015 D13).
			LedgerEntryRow.class.getName());
	/** The BigDecimal methods that compute or compare a balance (REQ-FUNC-LEDGER.5). */
	static final Set<String> BALANCE_METHODS = Set.of("add", "subtract", "negate", "compareTo", "multiply", "divide");

	// ---- rules --------------------------------------------------------------------------------------------

	/** Classes outside the given package prefix that depend directly on LedgerRepository. */
	static List<String> repositoryUsersOutside(JavaClasses classes, String allowedPackagePrefix) {
		return classes.stream().filter(c -> !c.getPackageName().startsWith(allowedPackagePrefix) || isFixture(c))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getName().equals(LedgerRepository.class.getName())))
				.map(JavaClass::getName).toList();
	}

	/** Classes other than the allowed one (and the repository itself) that depend directly on LedgerRepository. */
	static List<String> repositoryUsersExcept(JavaClasses classes, String allowedSimpleName) {
		return classes.stream().filter(c -> !c.getSimpleName().equals(allowedSimpleName))
				.filter(c -> !c.getName().equals(LedgerRepository.class.getName()))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getName().equals(LedgerRepository.class.getName())))
				.map(JavaClass::getName).toList();
	}

	/** Classes outside the ledger package that depend on a ledger-package type missing from the allowlist. */
	static List<String> unlistedLedgerTypeUsers(JavaClasses classes, Set<String> allowed) {
		return classes.stream().filter(c -> !c.getPackageName().startsWith("lk.lactoledger.ledger") || isFixture(c))
				.filter(c -> c.getDirectDependenciesFromSelf().stream().anyMatch(d -> {
					JavaClass target = d.getTargetClass();
					return target.getPackageName().equals("lk.lactoledger.ledger") && !allowed.contains(target.getName())
							&& !isFixture(target);
				})).map(JavaClass::getName).toList();
	}

	/** Ledger-package classes other than LedgerArithmetic that call a BigDecimal balance method. */
	static List<String> inlineArithmeticClasses(JavaClasses classes) {
		return classes.stream().filter(c -> c.getPackageName().startsWith("lk.lactoledger.ledger"))
				.filter(c -> !c.getSimpleName().equals("LedgerArithmetic"))
				.filter(c -> c.getMethodCallsFromSelf().stream()
						.anyMatch(call -> call.getTargetOwner().isEquivalentTo(java.math.BigDecimal.class)
								&& BALANCE_METHODS.contains(call.getName())))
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

	private static JavaClasses guardFixtures() {
		return new ClassFileImporter().importClasses(InsideRepositoryUserFixture.class,
				OutsideInternalUserFixture.class, InlineArithmeticFixture.class, UnrelatedFixture.class);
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

	// Given fixtures that reach the repository from inside the package, use an unlisted public type, and subtract
	// When the three guard rules are applied
	// Then each offender is reported and the unrelated fixture is not (so the rules can fail)
	@Test
	void reqFuncLedger5_givenGuardFixtures_whenRulesApplied_thenOnlyOffendersReported() {
		JavaClasses fixtures = guardFixtures();

		assertThat(repositoryUsersExcept(fixtures, "LedgerService")).containsExactly(
				InsideRepositoryUserFixture.class.getName());
		// LedgerRepository is public but not on the allowlist, so its fixture user is reported here too.
		assertThat(unlistedLedgerTypeUsers(fixtures, PUBLIC_API)).containsExactlyInAnyOrder(
				OutsideInternalUserFixture.class.getName(), InsideRepositoryUserFixture.class.getName());
		assertThat(unlistedLedgerTypeUsers(fixtures, Set.of(LedgerBalances.class.getName(),
				LedgerService.class.getName(), LedgerRepository.class.getName()))).isEmpty();
		assertThat(inlineArithmeticClasses(fixtures)).containsExactly(InlineArithmeticFixture.class.getName());
	}

	// ---- the rules hold for the project -------------------------------------------------------------------

	// Given every main class
	// When looking for users of LedgerRepository, inside the package too
	// Then only LedgerService depends on it, so no controller or future class can reach the SQL
	@Test
	void reqNfSafe2_1_givenMainClasses_whenLookingForRepositoryUsers_thenOnlyLedgerService() {
		JavaClasses main = main();
		assertThat(main.contain(LedgerAuditController.class)).isTrue();
		assertThat(repositoryUsersExcept(main, "LedgerService")).isEmpty();
	}

	// Given every main class outside the ledger package
	// When listing the ledger types they depend on
	// Then each is on the public API allowlist (LedgerService, LockedLedger, LedgerEntryResult, LedgerAudit and the
	//      two public exceptions)
	@Test
	void reqNfSafe2_1_givenMainClasses_whenListingLedgerDependencies_thenOnlyPublicApi() {
		JavaClasses main = main();
		assertThat(main.contain("lk.lactoledger.intake.IntakeService")).isTrue();
		assertThat(unlistedLedgerTypeUsers(main, PUBLIC_API)).isEmpty();
	}

	// Given the ledger package
	// When looking for BigDecimal add, subtract, negate, compareTo, multiply or divide calls
	// Then only LedgerArithmetic makes them (SQL such as -d.amount and SUM is a string, not a Java call)
	@Test
	void reqFuncLedger5_givenLedgerClasses_whenLookingForBalanceArithmetic_thenOnlyLedgerArithmetic() {
		JavaClasses main = main();
		assertThat(main.contain(LedgerArithmetic.class)).isTrue();
		assertThat(inlineArithmeticClasses(main)).isEmpty();
	}

	// Given the Intake flow and the Disbursement flow
	// When looking at who depends on LedgerRepository
	// Then neither does: both route through LedgerService (REQ-FUNC-LEDGER.5). The Intake half is active (IntakeService
	//      depends on LedgerService). The Disbursement half is VACUOUS today: lk.lactoledger.disbursement has no classes
	//      yet, so allowEmptyShould(true) lets it pass. It becomes active when Component 6 lands.
	@Test
	void reqFuncLedger5_givenIntakeAndDisbursementFlows_whenLookingAtLedgerAccess_thenOnlyThroughLedgerService() {
		JavaClasses main = main();
		noClasses().that().resideInAPackage("lk.lactoledger.intake..").should().dependOnClassesThat()
				.areAssignableTo(LedgerRepository.class).allowEmptyShould(true).check(main);
		noClasses().that().resideInAPackage("lk.lactoledger.disbursement..").should().dependOnClassesThat()
				.areAssignableTo(LedgerRepository.class).allowEmptyShould(true).check(main);
		assertThat(main.get("lk.lactoledger.intake.IntakeService").getDirectDependenciesFromSelf().stream()
				.map(d -> d.getTargetClass().getName())).contains(LedgerService.class.getName());
	}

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
