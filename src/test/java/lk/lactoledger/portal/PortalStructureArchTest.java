package lk.lactoledger.portal;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;
import java.util.Set;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.disbursement.FarmerDisbursementTrendRepository;
import lk.lactoledger.intake.FarmerIntakeTrendRepository;
import lk.lactoledger.notification.SmsReceiptHistoryRepository;
import lk.lactoledger.farmer.FarmerRepository;

import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Repository;
import org.springframework.web.bind.annotation.RestController;

/**
 * Structure of the Farmer Portal (ADR-0014, REQ-FUNC-PORTAL.1, .2, .10, ADR-0005 G3, ADR-0009): every service method
 * takes the CallerScope first, nothing in the portal touches the package-private receipt repository, and no portal
 * controller touches a repository. For the dashboard (REQ-FUNC-PORTAL.4, .5, Invariant 9) the service reaches only the
 * five named repositories and the assembler, and the portal never uses a Center or Aggregate scope, the Intake or
 * Disbursement write repositories, or anything in the Ledger. Each rule is a function, shown to fail on fixtures.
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

	/** Named like repositories (the rule goes by name) but not annotated, so the project-wide rules skip them. */
	abstract static class AllowedFixtureRepository {
	}

	abstract static class ExtraFixtureRepository {
	}

	abstract static class StorageUserFixture {
		AllowedFixtureRepository allowed;
		ExtraFixtureRepository extra;
	}

	abstract static class AllowedOnlyUserFixture {
		AllowedFixtureRepository allowed;
	}

	abstract static class CenterScopeUserFixture {
		CenterScope scope;
	}

	abstract static class AggregateScopeUserFixture {
		AggregateScope scope;
	}

	abstract static class LedgerUserFixture {
		lk.lactoledger.ledger.LedgerService ledger;
	}

	// ---- rules --------------------------------------------------------------------------------------------

	/** Repository and assembler classes the named class depends on directly, other than the allowed simple names. */
	static List<String> unexpectedStorageDependencies(JavaClasses classes, String simpleName, Set<String> allowed) {
		return classes.stream().filter(c -> c.getSimpleName().equals(simpleName))
				.flatMap(c -> c.getDirectDependenciesFromSelf().stream())
				.map(d -> d.getTargetClass().getSimpleName())
				.filter(n -> n.endsWith("Repository") || n.endsWith("Assembler")).filter(n -> !allowed.contains(n))
				.distinct().toList();
	}

	/** Classes in the package prefix with a direct dependency on any class whose name starts with the target prefix. */
	static List<String> dependingOnPackage(JavaClasses classes, String packagePrefix, String targetPrefix) {
		return classes.stream().filter(c -> c.getPackageName().startsWith(packagePrefix))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getName().startsWith(targetPrefix)))
				.map(JavaClass::getName).toList();
	}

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

	// ---- Invariant 9: the dashboard cannot reach other Farmers' data ---------------------------------------

	// Given fixtures that break and satisfy the dashboard rules
	// When the rules are applied
	// Then only the breaking fixtures are reported
	@Test
	void reqFuncPortal5_tcWbPortal01_givenFixtures_whenDashboardRulesApplied_thenOnlyOffendersReported() {
		JavaClasses fixtures = new ClassFileImporter().importClasses(AllowedFixtureRepository.class,
				ExtraFixtureRepository.class, StorageUserFixture.class, AllowedOnlyUserFixture.class,
				CenterScopeUserFixture.class, AggregateScopeUserFixture.class, LedgerUserFixture.class,
				CleanUserFixture.class);

		assertThat(unexpectedStorageDependencies(fixtures, "StorageUserFixture", Set.of("AllowedFixtureRepository")))
				.containsExactly("ExtraFixtureRepository");
		assertThat(unexpectedStorageDependencies(fixtures, "AllowedOnlyUserFixture", Set.of("AllowedFixtureRepository")))
				.isEmpty();
		assertThat(dependingOn(fixtures, "lk.lactoledger.portal", CenterScope.class.getName()))
				.containsExactly(CenterScopeUserFixture.class.getName());
		assertThat(dependingOn(fixtures, "lk.lactoledger.portal", AggregateScope.class.getName()))
				.containsExactly(AggregateScopeUserFixture.class.getName());
		assertThat(dependingOnPackage(fixtures, "lk.lactoledger.portal", "lk.lactoledger.ledger."))
				.containsExactly(LedgerUserFixture.class.getName());
		assertThat(dependingOnPackage(fixtures, "some.other.package", "lk.lactoledger.ledger.")).isEmpty();
	}

	// Given FarmerPortalService
	// When its direct dependencies on repositories and assemblers are listed
	// Then they are only the receipt history, Farmer, the two trend repositories and the DashboardAssembler
	@Test
	void reqFuncPortal5_tcWbPortal01_givenFarmerPortalService_whenListingStorageDependencies_thenOnlyTheAllowedFive() {
		JavaClasses main = main();
		Set<String> allowed = Set.of(SmsReceiptHistoryRepository.class.getSimpleName(),
				FarmerRepository.class.getSimpleName(), FarmerIntakeTrendRepository.class.getSimpleName(),
				FarmerDisbursementTrendRepository.class.getSimpleName(), DashboardAssembler.class.getSimpleName());

		assertThat(unexpectedStorageDependencies(main, "FarmerPortalService", allowed)).isEmpty();
	}

	// Given every class in lk.lactoledger.portal
	// When looking for Center or Aggregate scopes, the Intake and Disbursement write repositories and the Ledger
	// Then nothing depends on any of them
	@Test
	void reqFuncPortal5_tcWbPortal01_givenPortalPackage_whenLookingForWiderScopesWritersAndLedger_thenNone() {
		JavaClasses main = main();

		assertThat(main.stream().anyMatch(c -> c.getName().equals("lk.lactoledger.intake.IntakeRepository"))).isTrue();
		assertThat(main.stream().anyMatch(c -> c.getName().equals("lk.lactoledger.disbursement.DisbursementRepository")))
				.isTrue();
		assertThat(dependingOn(main, PORTAL, CenterScope.class.getName())).isEmpty();
		assertThat(dependingOn(main, PORTAL, AggregateScope.class.getName())).isEmpty();
		assertThat(dependingOn(main, PORTAL, "lk.lactoledger.intake.IntakeRepository")).isEmpty();
		assertThat(dependingOn(main, PORTAL, "lk.lactoledger.disbursement.DisbursementRepository")).isEmpty();
		assertThat(dependingOnPackage(main, PORTAL, "lk.lactoledger.ledger.")).isEmpty();
	}
}
