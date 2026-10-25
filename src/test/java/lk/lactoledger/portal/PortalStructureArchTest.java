package lk.lactoledger.portal;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import lk.lactoledger.auth.CallerScope;

import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Repository;
import org.springframework.web.bind.annotation.RestController;

/**
 * Structure of the Farmer Portal (ADR-0014, REQ-FUNC-PORTAL.1, .2, .10, ADR-0005 G3, ADR-0009): every service method
 * takes the CallerScope first, nothing in the portal touches the package-private receipt repository, and no portal
 * controller touches a repository. Each rule is a function, shown to fail on fixtures.
 */
class PortalStructureArchTest {

	private static final String PORTAL = "lk.lactoledger.portal";
	private static final String RECEIPT_REPOSITORY = "lk.lactoledger.notification.SmsReceiptRepository";

	// ---- fixtures: abstract and nested, so the project-wide rules skip them -------------------------------

	abstract static class ScopeFirstServiceFixture {
		public abstract String read(CallerScope scope, int page);
	}

	abstract static class ScopeSecondServiceFixture {
		public abstract String read(int page, CallerScope scope);
	}

	abstract static class NoParameterServiceFixture {
		public abstract String read();
	}

	/** Stands in for the package-private receipt repository, which a fixture cannot name. */
	@Repository
	abstract static class SmsReceiptRepository {
	}

	@Repository
	abstract static class ScopedRepositoryFixture {
	}

	abstract static class ReceiptRepositoryUserFixture {
		SmsReceiptRepository repository;
	}

	abstract static class CleanUserFixture {
		String text;
	}

	/**
	 * Marks the controller fixtures. They carry this instead of @RestController, so the project-wide controller rules of
	 * the other arch tests (which import test classes too) never see them.
	 */
	@Retention(RetentionPolicy.RUNTIME)
	@interface FixtureController {
	}

	@FixtureController
	abstract static class RepositoryControllerFixture {
		private ScopedRepositoryFixture repository;
	}

	@FixtureController
	abstract static class CleanControllerFixture {
		String text;
	}

	// ---- rules --------------------------------------------------------------------------------------------

	/** Public methods of the named class whose first parameter is not a CallerScope (a method with none is included). */
	static List<String> methodsWithoutLeadingScope(JavaClasses classes, String simpleName) {
		return classes.stream().filter(c -> c.getSimpleName().equals(simpleName))
				.flatMap(c -> c.getMethods().stream()).filter(PortalStructureArchTest::isPublic)
				.filter(m -> m.getRawParameterTypes().isEmpty()
						|| !m.getRawParameterTypes().get(0).isAssignableTo(CallerScope.class))
				.map(m -> m.getOwner().getSimpleName() + "." + m.getName()).toList();
	}

	/** Classes in the package prefix with a direct dependency on the named class. */
	static List<String> dependingOn(JavaClasses classes, String packagePrefix, String targetName) {
		return classes.stream().filter(c -> c.getPackageName().startsWith(packagePrefix))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getName().equals(targetName)))
				.map(JavaClass::getName).toList();
	}

	/** Classes marked as controllers in the package prefix with a direct dependency on a @Repository class. */
	static List<String> controllersUsingRepositories(JavaClasses classes, String packagePrefix,
			Class<? extends Annotation> controllerMarker) {
		return classes.stream().filter(c -> c.getPackageName().startsWith(packagePrefix))
				.filter(c -> c.isAnnotatedWith(controllerMarker))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().isAnnotatedWith(Repository.class)))
				.map(JavaClass::getName).toList();
	}

	private static boolean isPublic(JavaMethod m) {
		return m.getModifiers().contains(JavaModifier.PUBLIC) && !m.getModifiers().contains(JavaModifier.SYNTHETIC);
	}

	private static JavaClasses main() {
		return new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("lk.lactoledger");
	}

	// ---- the rules can fail -------------------------------------------------------------------------------

	// Given fixtures that break and satisfy each rule
	// When the rules are applied
	// Then only the breaking fixtures are reported
	@Test
	void reqFuncPortal10_givenFixtures_whenRulesApplied_thenOnlyOffendersReported() {
		JavaClasses fixtures = new ClassFileImporter().importClasses(ScopeFirstServiceFixture.class,
				ScopeSecondServiceFixture.class, NoParameterServiceFixture.class, SmsReceiptRepository.class,
				ScopedRepositoryFixture.class, ReceiptRepositoryUserFixture.class, CleanUserFixture.class,
				RepositoryControllerFixture.class, CleanControllerFixture.class);

		assertThat(methodsWithoutLeadingScope(fixtures, "ScopeFirstServiceFixture")).isEmpty();
		assertThat(methodsWithoutLeadingScope(fixtures, "ScopeSecondServiceFixture"))
				.containsExactly("ScopeSecondServiceFixture.read");
		assertThat(methodsWithoutLeadingScope(fixtures, "NoParameterServiceFixture"))
				.containsExactly("NoParameterServiceFixture.read");

		String stand = SmsReceiptRepository.class.getName();
		assertThat(dependingOn(fixtures, "lk.lactoledger.portal", stand))
				.containsExactly(ReceiptRepositoryUserFixture.class.getName());
		assertThat(dependingOn(fixtures, "some.other.package", stand)).isEmpty();

		assertThat(controllersUsingRepositories(fixtures, "lk.lactoledger.portal", FixtureController.class))
				.containsExactly(RepositoryControllerFixture.class.getName());
		assertThat(controllersUsingRepositories(fixtures, "some.other.package", FixtureController.class)).isEmpty();
	}

	// ---- the rules hold for the project -------------------------------------------------------------------

	// Given FarmerPortalService
	// When its public methods are checked
	// Then each takes a CallerScope as its first parameter (ADR-0005 G3)
	@Test
	void reqFuncPortal10_givenFarmerPortalService_whenCheckingPublicMethods_thenCallerScopeFirst() {
		JavaClasses main = main();

		assertThat(main.contain(FarmerPortalService.class)).isTrue();
		assertThat(methodsWithoutLeadingScope(main, "FarmerPortalService")).isEmpty();
	}

	// Given every class in lk.lactoledger.portal
	// When looking for the package-private receipt repository
	// Then nothing depends on it: receipts are read through SmsReceiptHistoryRepository (ADR-0014 D3)
	@Test
	void reqFuncPortal2_givenPortalPackage_whenLookingForSmsReceiptRepository_thenNoDependency() {
		JavaClasses main = main();

		assertThat(main.stream().anyMatch(c -> c.getName().equals(RECEIPT_REPOSITORY))).isTrue();
		assertThat(dependingOn(main, PORTAL, RECEIPT_REPOSITORY)).isEmpty();
	}

	// Given every controller in lk.lactoledger.portal
	// When their dependencies are checked
	// Then none is a @Repository: controllers go through the service
	@Test
	void reqFuncPortal10_givenPortalControllers_whenCheckingDependencies_thenNoRepository() {
		JavaClasses main = main();

		assertThat(main.contain(PortalController.class)).isTrue();
		assertThat(controllersUsingRepositories(main, PORTAL, RestController.class)).isEmpty();
	}
}
