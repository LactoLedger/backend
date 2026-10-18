package lk.lactoledger.intake;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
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
 * Structure of the Intake package (ADR-0007 I3, I6, L6): it never touches notification or an SMS gateway, only
 * IntakeService uses IntakeRepository, and money never touches float/double. Each rule is a function, shown to fail on
 * fixtures. Traceability (SRS Appendix F): TC-WB-PRICE-07.
 */
class IntakePackageRulesTest {

	private static final Path INTAKE_SOURCES = Path.of("src", "main", "java", "lk", "lactoledger", "intake");
	private static final Pattern FLOATING_POINT = Pattern.compile("\\b(float|double|Float|Double)\\b");

	// ---- fixtures -----------------------------------------------------------------------------------------

	abstract static class NotificationUserFixture {
		SmsGatewayFixture gateway;
	}

	/** Stands in for an SMS gateway class (the notification package has no classes yet). */
	abstract static class SmsGatewayFixture {
	}

	abstract static class RepositoryUserFixture {
		IntakeRepository repository;
	}

	// ---- rules --------------------------------------------------------------------------------------------

	/** Classes in the package pattern with a dependency on a package or class whose name contains a forbidden word. */
	static List<String> dependingOnForbidden(JavaClasses classes, String packagePattern, List<String> forbidden) {
		return classes.stream().filter(c -> c.getPackageName().matches(packagePattern))
				.filter(c -> c.getDirectDependenciesFromSelf().stream().anyMatch(d -> {
					String target = d.getTargetClass().getName().toLowerCase();
					return forbidden.stream().anyMatch(target::contains);
				})).map(JavaClass::getName).toList();
	}

	/** Classes other than the allowed one that depend directly on IntakeRepository. */
	static List<String> repositoryUsersExcept(JavaClasses classes, String allowedSimpleName) {
		return classes.stream().filter(c -> !c.getSimpleName().equals(allowedSimpleName))
				.filter(c -> !c.getSimpleName().equals("IntakeRepository"))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getName().equals(IntakeRepository.class.getName())))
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

	// Given fixtures that use notification and the repository, and sample sources with and without float/double
	// When the rules are applied
	// Then only the offenders are reported
	@Test
	void reqFuncSms3_givenFixtures_whenRulesApplied_thenOnlyOffendersReported(@TempDir Path dir) throws IOException {
		JavaClasses fixtures = new ClassFileImporter().importClasses(NotificationUserFixture.class,
				SmsGatewayFixture.class, RepositoryUserFixture.class);
		assertThat(dependingOnForbidden(fixtures, "lk\\.lactoledger\\.intake", List.of("smsgateway")))
				.containsExactly(NotificationUserFixture.class.getName());
		assertThat(repositoryUsersExcept(fixtures, "SomeoneElse")).containsExactly(RepositoryUserFixture.class.getName());
		assertThat(repositoryUsersExcept(fixtures, "RepositoryUserFixture")).isEmpty();

		Files.writeString(dir.resolve("Bad.java"), "double x = 1.0;\n// double in a comment\nprivate float y;\n");
		Files.writeString(dir.resolve("Good.java"), "BigDecimal money = BigDecimal.ZERO; // not a float\n");
		assertThat(floatingPointLines(dir)).containsExactlyInAnyOrder("double x = 1.0;", "private float y;");
	}

	// ---- the rules hold for the project -------------------------------------------------------------------

	// Given every main class in lk.lactoledger.intake
	// When looking for dependencies on notification or an SMS gateway
	// Then there are none (the consumer is Epic 7, REQ-FUNC-SMS.3)
	@Test
	void reqFuncSms3_givenIntakePackage_whenLookingForNotificationDependencies_thenNone() {
		JavaClasses main = main();
		assertThat(main.contain(IntakeService.class)).isTrue();
		assertThat(dependingOnForbidden(main, "lk\\.lactoledger\\.intake.*", List.of("lk.lactoledger.notification",
				"smsgateway", "sms.gateway", "notifylk"))).isEmpty();
	}

	// Given every main class
	// When looking for users of IntakeRepository
	// Then only IntakeService depends on it
	@Test
	void reqFuncPrice8_givenMainClasses_whenLookingForRepositoryUsers_thenOnlyIntakeService() {
		assertThat(repositoryUsersExcept(main(), "IntakeService")).isEmpty();
	}

	// Given the sources of the intake package
	// When scanning for float and double
	// Then money never touches floating point (Invariant 1)
	@Test
	void invariant1_givenIntakeSources_whenScanningForFloatingPoint_thenNone() throws IOException {
		assertThat(INTAKE_SOURCES).isDirectory();
		assertThat(floatingPointLines(INTAKE_SOURCES)).isEmpty();
	}
}
