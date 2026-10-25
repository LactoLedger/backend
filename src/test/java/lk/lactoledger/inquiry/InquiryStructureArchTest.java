package lk.lactoledger.inquiry;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.notification.NotificationService;
import lk.lactoledger.portal.PortalScopeGuard;

import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Repository;
import org.springframework.web.bind.annotation.RestController;

/**
 * Structure of the Inquiry module (REQ-FUNC-PORTAL.6 to .9, ADR-0014 D22, ADR-0005 G3): no dependency on the portal or the
 * notification module (the portal depends on inquiry, never the reverse), controllers reach no repository, the write
 * repository belongs to InquiryService alone, and every public service method takes the CallerScope first. Each rule is a
 * function, shown to fail on fixtures.
 */
class InquiryStructureArchTest {

	private static final String INQUIRY = "lk.lactoledger.inquiry";

	// ---- fixtures: abstract and nested; the project-wide rules skip them ---------------------------------

	abstract static class PortalUserFixture {
		PortalScopeGuard guard;
	}

	abstract static class NotificationUserFixture {
		NotificationService notifications;
	}

	abstract static class CleanFixture {
		String text;
	}

	/** Stands in for InquiryWriteRepository, which the fixtures here may name by this class instead. */
	@Repository
	abstract static class WriteRepositoryStandIn {
	}

	abstract static class WriteRepositoryUserFixture {
		WriteRepositoryStandIn repository;
	}

	@Retention(RetentionPolicy.RUNTIME)
	@interface FixtureController {
	}

	@FixtureController
	abstract static class RepositoryControllerFixture {
		private WriteRepositoryStandIn repository;
	}

	@FixtureController
	abstract static class CleanControllerFixture {
		String text;
	}

	abstract static class ScopeFirstFixture {
		public abstract String read(CallerScope scope, String id);
	}

	abstract static class ScopeLastFixture {
		public abstract String read(String id, CallerScope scope);
	}

	// ---- rules --------------------------------------------------------------------------------------------

	/** Classes in the package prefix that depend directly on a class whose name starts with one of the prefixes. */
	static List<String> dependingOnAny(JavaClasses classes, String packagePrefix, List<String> targetPrefixes) {
		return classes.stream().filter(c -> c.getPackageName().startsWith(packagePrefix))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> targetPrefixes.stream().anyMatch(t -> d.getTargetClass().getName().startsWith(t))))
				.map(JavaClass::getName).toList();
	}

	/** Controllers (marked) in the package prefix with a direct dependency on a @Repository class. */
	static List<String> controllersUsingRepositories(JavaClasses classes, String packagePrefix,
			Class<? extends Annotation> marker) {
		return classes.stream().filter(c -> c.getPackageName().startsWith(packagePrefix))
				.filter(c -> c.isAnnotatedWith(marker))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().isAnnotatedWith(Repository.class)))
				.map(JavaClass::getName).toList();
	}

	/** Classes other than the allowed one that depend directly on the target class. */
	static List<String> usersExcept(JavaClasses classes, String targetName, String allowedSimpleName) {
		return classes.stream().filter(c -> !c.getSimpleName().equals(allowedSimpleName))
				.filter(c -> !c.getName().equals(targetName))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getName().equals(targetName)))
				.map(JavaClass::getName).toList();
	}

	/** Public methods of the named class whose first parameter is not a CallerScope. */
	static List<String> methodsWithoutLeadingScope(JavaClasses classes, String simpleName) {
		return classes.stream().filter(c -> c.getSimpleName().equals(simpleName)).flatMap(c -> c.getMethods().stream())
				.filter(m -> m.getModifiers().contains(JavaModifier.PUBLIC)
						&& !m.getModifiers().contains(JavaModifier.SYNTHETIC))
				.filter(m -> m.getRawParameterTypes().isEmpty()
						|| !m.getRawParameterTypes().get(0).isAssignableTo(CallerScope.class))
				.map(m -> m.getOwner().getSimpleName() + "." + m.getName()).toList();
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
	void reqFuncPortal7_givenFixtures_whenRulesApplied_thenOnlyOffendersReported() {
		JavaClasses fixtures = new ClassFileImporter().importClasses(PortalUserFixture.class,
				NotificationUserFixture.class, CleanFixture.class, WriteRepositoryStandIn.class,
				WriteRepositoryUserFixture.class, RepositoryControllerFixture.class, CleanControllerFixture.class,
				ScopeFirstFixture.class, ScopeLastFixture.class);

		assertThat(dependingOnAny(fixtures, INQUIRY, List.of("lk.lactoledger.portal.")))
				.containsExactly(PortalUserFixture.class.getName());
		assertThat(dependingOnAny(fixtures, INQUIRY, List.of("lk.lactoledger.notification.")))
				.containsExactly(NotificationUserFixture.class.getName());
		assertThat(dependingOnAny(fixtures, "some.other.package", List.of("lk.lactoledger.portal."))).isEmpty();

		assertThat(controllersUsingRepositories(fixtures, INQUIRY, FixtureController.class))
				.containsExactly(RepositoryControllerFixture.class.getName());

		String stand = WriteRepositoryStandIn.class.getName();
		assertThat(usersExcept(fixtures, stand, "SomeoneElse"))
				.containsExactlyInAnyOrder(WriteRepositoryUserFixture.class.getName(),
						RepositoryControllerFixture.class.getName());
		assertThat(usersExcept(fixtures, stand, "WriteRepositoryUserFixture"))
				.containsExactly(RepositoryControllerFixture.class.getName());

		assertThat(methodsWithoutLeadingScope(fixtures, "ScopeFirstFixture")).isEmpty();
		assertThat(methodsWithoutLeadingScope(fixtures, "ScopeLastFixture")).containsExactly("ScopeLastFixture.read");
	}

	// ---- the rules hold for the project -------------------------------------------------------------------

	// Given every class in lk.lactoledger.inquiry
	// When looking for the portal and notification modules
	// Then nothing depends on them (no cycle with the portal, ADR-0014 D22; the SMS goes through the event)
	@Test
	void reqFuncPortal9_givenInquiryPackage_whenLookingForPortalOrNotification_thenNoDependency() {
		JavaClasses main = main();

		assertThat(main.contain(InquiryService.class)).isTrue();
		assertThat(dependingOnAny(main, INQUIRY, List.of("lk.lactoledger.portal.", "lk.lactoledger.notification.")))
				.isEmpty();
	}

	// Given the controllers of the inquiry package
	// When their dependencies are checked
	// Then none is a @Repository: they go through the services
	@Test
	void reqFuncPortal7_givenInquiryControllers_whenCheckingDependencies_thenNoRepository() {
		JavaClasses main = main();

		assertThat(main.contain(InquiryController.class)).isTrue();
		assertThat(controllersUsingRepositories(main, INQUIRY, RestController.class)).isEmpty();
	}

	// Given every class
	// When looking for users of InquiryWriteRepository
	// Then only InquiryService
	@Test
	void reqFuncPortal8_givenMainClasses_whenLookingForWriteRepositoryUsers_thenOnlyInquiryService() {
		JavaClasses main = main();

		assertThat(main.contain(InquiryWriteRepository.class)).isTrue();
		assertThat(usersExcept(main, InquiryWriteRepository.class.getName(), "InquiryService")).isEmpty();
	}

	// Given InquiryService
	// When its public methods are checked
	// Then each takes a CallerScope first (ADR-0005 G3)
	@Test
	void reqFuncPortal8_givenInquiryService_whenCheckingPublicMethods_thenCallerScopeFirst() {
		JavaClasses main = main();

		assertThat(methodsWithoutLeadingScope(main, "InquiryService")).isEmpty();
		assertThat(methodsWithoutLeadingScope(main, "InquiryWriteRepository")).isEmpty();
	}
}
