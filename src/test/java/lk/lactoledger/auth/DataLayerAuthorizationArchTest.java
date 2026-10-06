package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * ADR-0005 G3, G4, G7: data-layer RBAC is structural. Repositories take a CallerScope, services carry a role
 * annotation, and Aggregator Management never owns a write route. Each rule is a function, shown to fail on fixtures.
 */
class DataLayerAuthorizationArchTest {

	/** The four pre-authentication repositories: they run before any caller exists. */
	static final Set<String> UNSCOPED_REPOSITORIES = Set.of("StaffLoginRepository", "AggregatorLoginRepository",
			"PortalLoginRepository", "PortalSessionRepository", "BootstrapCenterRepository", "BootstrapAdminRepository");
	/**
	 * Two more pre-authentication repositories: the first-Admin bootstrap runs at startup, before any caller exists
	 * (ADR-0006 addendum 3, an exception to ADR-0005 G3). Only FirstAdminBootstrap may depend on them.
	 */
	static final Set<String> BOOTSTRAP_REPOSITORIES = Set.of("BootstrapCenterRepository", "BootstrapAdminRepository");
	static final Set<String> BOOTSTRAP_USERS = Set.of("FirstAdminBootstrap");
	static final Set<String> UNGUARDED_SERVICES = Set.of("AuthService");
	/** Public routes that mutate state without any role (login). */
	static final Set<String> AGGREGATOR_WRITE_EXEMPT = Set.of("AuthController");

	// ---- fixtures: abstract, so component scanning never registers them -----------------------------------

	@Repository
	abstract static class ScopedRepositoryFixture {
		public abstract String find(CallerScope scope, String id);
	}

	@Repository
	abstract static class UnscopedRepositoryFixture {
		public abstract String find(String id);
	}

	@Service
	abstract static class GuardedServiceFixture {
		@RequiresIndividualRecordAccess
		public abstract String read();
	}

	@Service
	abstract static class UnguardedServiceFixture {
		public abstract String read();
	}

	@RestController
	abstract static class AggregatorWriteFixture {
		@PostMapping("/fixture")
		@RequiresAggregatorManagement
		abstract String write();

		@GetMapping("/fixture")
		@RequiresAggregatorManagement
		abstract String read();
	}

	/** Write verb declared through @RequestMapping(method = ...), inside an array that also holds a read verb. */
	@RestController
	abstract static class RequestMappingWriteFixture {
		@RequestMapping(path = "/fixture", method = { RequestMethod.GET, RequestMethod.DELETE })
		@RequiresAggregatorManagement
		abstract String write();
	}

	/** Write verb inherited from a class-level @RequestMapping; the method itself only says GET. */
	@RestController
	@RequestMapping(method = RequestMethod.PUT)
	@RequiresAggregatorManagement
	abstract static class ClassLevelWriteFixture {
		@GetMapping("/fixture")
		abstract String read();
	}

	/** A read-only @RequestMapping route owned by Aggregator Management must pass. */
	@RestController
	abstract static class RequestMappingReadFixture {
		@RequestMapping(path = "/fixture", method = RequestMethod.GET)
		@RequiresAggregatorManagement
		abstract String read();
	}

	@RestController
	abstract static class RepositoryUsingControllerFixture {
		private ScopedRepositoryFixture repository;

		@GetMapping("/fixture")
		@RequiresFarmer
		String read() {
			return repository.find(null, "x");
		}
	}

	@RestController
	abstract static class ServiceOnlyControllerFixture {
		private GuardedServiceFixture service;

		@GetMapping("/fixture")
		@RequiresFarmer
		String read() {
			return service.read();
		}
	}

	@RestController
	abstract static class AggregatorReadFixture {
		@GetMapping("/fixture")
		@RequiresAggregatorManagement
		abstract String read();
	}

	/** Stands in for the bootstrap repositories in the fixture test below. */
	@Repository
	abstract static class BootstrapCenterRepository {
	}

	@org.springframework.stereotype.Component
	abstract static class OtherBootstrapUserFixture {
		private BootstrapCenterRepository repository;
	}

	@org.springframework.stereotype.Component
	abstract static class FirstAdminBootstrap {
		private BootstrapCenterRepository repository;
	}

	// ---- rules --------------------------------------------------------------------------------------------

	private static boolean isPublicMethod(JavaMethod m) {
		return m.getModifiers().contains(JavaModifier.PUBLIC) && !m.getModifiers().contains(JavaModifier.SYNTHETIC);
	}

	/** Public methods of @Repository classes (except the exempt ones) that take no CallerScope. */
	static List<String> unscopedRepositoryMethods(JavaClasses classes, Set<String> exempt) {
		return classes.stream().filter(c -> c.isAnnotatedWith(Repository.class))
				.filter(c -> !exempt.contains(c.getSimpleName()))
				.flatMap(c -> c.getMethods().stream()).filter(DataLayerAuthorizationArchTest::isPublicMethod)
				.filter(m -> m.getRawParameterTypes().stream().noneMatch(t -> t.isAssignableTo(CallerScope.class)))
				.map(m -> m.getOwner().getSimpleName() + "." + m.getName()).toList();
	}

	/** Public methods of @Service classes (except the exempt ones) without @PreAuthorize, direct or meta. */
	static List<String> unguardedServiceMethods(JavaClasses classes, Set<String> exempt) {
		return classes.stream().filter(c -> c.isAnnotatedWith(Service.class))
				.filter(c -> !exempt.contains(c.getSimpleName()))
				.flatMap(c -> c.getMethods().stream()).filter(DataLayerAuthorizationArchTest::isPublicMethod)
				.filter(m -> !m.isMetaAnnotatedWith(PreAuthorize.class))
				.map(m -> m.getOwner().getSimpleName() + "." + m.getName()).toList();
	}

	private static final Set<RequestMethod> WRITE_VERBS = EnumSet.of(RequestMethod.POST, RequestMethod.PUT,
			RequestMethod.PATCH, RequestMethod.DELETE);

	private static boolean hasWriteShortcut(JavaMethod m) {
		return m.isAnnotatedWith(PostMapping.class) || m.isAnnotatedWith(PutMapping.class)
				|| m.isAnnotatedWith(PatchMapping.class) || m.isAnnotatedWith(DeleteMapping.class);
	}

	/** True when a @RequestMapping on the method or on its class lists POST, PUT, PATCH or DELETE (in any array). */
	private static boolean hasWriteRequestMapping(JavaMethod m) {
		boolean onMethod = m.isAnnotatedWith(RequestMapping.class)
				&& declaresWriteVerb(m.getAnnotationOfType(RequestMapping.class).method());
		boolean onClass = m.getOwner().isAnnotatedWith(RequestMapping.class)
				&& declaresWriteVerb(m.getOwner().getAnnotationOfType(RequestMapping.class).method());
		return onMethod || onClass;
	}

	private static boolean declaresWriteVerb(RequestMethod[] verbs) {
		return java.util.Arrays.stream(verbs).anyMatch(WRITE_VERBS::contains);
	}

	/**
	 * Routes that can handle POST, PUT, PATCH or DELETE (through the shortcut annotations, through
	 * {@code @RequestMapping(method = ...)} on the method, or inherited from the class) and are reserved for
	 * Aggregator Management.
	 */
	static List<String> aggregatorWriteRoutes(JavaClasses classes, Set<String> exempt) {
		return classes.stream().filter(c -> !exempt.contains(c.getSimpleName()))
				.flatMap(c -> c.getMethods().stream())
				.filter(m -> m.isMetaAnnotatedWith(RequestMapping.class))
				.filter(m -> hasWriteShortcut(m) || hasWriteRequestMapping(m))
				.filter(m -> m.isAnnotatedWith(RequiresAggregatorManagement.class)
						|| m.getOwner().isAnnotatedWith(RequiresAggregatorManagement.class))
				.map(m -> m.getOwner().getSimpleName() + "." + m.getName()).toList();
	}

	/** Controllers (@RestController, test-only ones included) that depend directly on a @Repository class. */
	static List<String> controllersUsingRepositories(JavaClasses classes) {
		return classes.stream().filter(c -> c.isAnnotatedWith(RestController.class))
				.flatMap(c -> c.getDirectDependenciesFromSelf().stream())
				.filter(d -> d.getTargetClass().isAnnotatedWith(Repository.class))
				.map(d -> d.getOriginClass().getSimpleName() + " -> " + d.getTargetClass().getSimpleName())
				.distinct().toList();
	}

	/** Classes (anonymous classes count as their outer class) outside the allowed ones that depend on a bootstrap repository. */
	static List<String> bootstrapRepositoryUsers(JavaClasses classes, Set<String> repositories, Set<String> allowed) {
		return classes.stream().filter(c -> !repositories.contains(topLevelName(c)))
				.filter(c -> !allowed.contains(topLevelName(c)))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> repositories.contains(topLevelName(d.getTargetClass()))))
				.map(JavaClass::getName).toList();
	}

	private static String topLevelName(JavaClass c) {
		// Anonymous classes (Outer$1) count as their outer class; a named nested class keeps its own name.
		String name = c.getName().replaceAll("(" + java.util.regex.Pattern.quote("$") + "\\d+)+$", "");
		return name.substring(Math.max(name.lastIndexOf('.'), name.lastIndexOf('$')) + 1);
	}

	private static JavaClasses project() {
		return new ClassFileImporter().importPackages("lk.lactoledger").that(
				DescribedPredicate.describe("not an arch fixture",
						(JavaClass c) -> !c.getName().startsWith(DataLayerAuthorizationArchTest.class.getName() + "$")));
	}

	private static JavaClasses fixtures() {
		return new ClassFileImporter().importClasses(ScopedRepositoryFixture.class, UnscopedRepositoryFixture.class,
				GuardedServiceFixture.class, UnguardedServiceFixture.class, AggregatorWriteFixture.class,
				AggregatorReadFixture.class, RequestMappingWriteFixture.class, ClassLevelWriteFixture.class,
				RequestMappingReadFixture.class, RepositoryUsingControllerFixture.class,
				ServiceOnlyControllerFixture.class);
	}

	// ---- the rules can fail -------------------------------------------------------------------------------

	// Given fixture classes that break and satisfy each rule
	// When the rules are applied
	// Then only the breaking fixtures are reported, and the exemption lists silence them
	@Test
	void reqFuncAuth3_givenFixtures_whenRulesApplied_thenOnlyBreakingFixturesReported() {
		JavaClasses fixtures = fixtures();
		assertThat(unscopedRepositoryMethods(fixtures, Set.of())).containsExactly("UnscopedRepositoryFixture.find");
		assertThat(unscopedRepositoryMethods(fixtures, Set.of("UnscopedRepositoryFixture"))).isEmpty();
		assertThat(unguardedServiceMethods(fixtures, Set.of())).containsExactly("UnguardedServiceFixture.read");
		assertThat(unguardedServiceMethods(fixtures, Set.of("UnguardedServiceFixture"))).isEmpty();
		assertThat(aggregatorWriteRoutes(fixtures, Set.of())).containsExactlyInAnyOrder("AggregatorWriteFixture.write",
				"RequestMappingWriteFixture.write", "ClassLevelWriteFixture.read");
		assertThat(aggregatorWriteRoutes(fixtures, Set.of("AggregatorWriteFixture", "RequestMappingWriteFixture",
				"ClassLevelWriteFixture"))).isEmpty();
		assertThat(controllersUsingRepositories(fixtures))
				.containsExactly("RepositoryUsingControllerFixture -> ScopedRepositoryFixture");
	}

	// Given fixtures: one class that is allowed to use a bootstrap repository and one that is not
	// When the rule is applied
	// Then only the other class is reported, and allowing it silences the rule
	@Test
	void reqFuncAuth3_givenBootstrapFixtures_whenRuleApplied_thenOnlyNonAllowedUserReported() {
		JavaClasses fixtures = new ClassFileImporter().importClasses(OtherBootstrapUserFixture.class,
				FirstAdminBootstrap.class, BootstrapCenterRepository.class);
		Set<String> repositories = Set.of("BootstrapCenterRepository");
		assertThat(bootstrapRepositoryUsers(fixtures, repositories, Set.of("FirstAdminBootstrap")))
				.containsExactly(OtherBootstrapUserFixture.class.getName());
		assertThat(bootstrapRepositoryUsers(fixtures, repositories,
				Set.of("FirstAdminBootstrap", "OtherBootstrapUserFixture"))).isEmpty();
	}

	// ---- the rules hold for the project -------------------------------------------------------------------

	// Given every production class
	// When looking for dependencies on the two bootstrap repositories
	// Then only FirstAdminBootstrap has them (ADR-0006 addendum 3)
	@Test
	void reqFuncAuth3_givenAllClasses_whenLookingForBootstrapRepositoryUsers_thenOnlyFirstAdminBootstrap() {
		// Production code only: tests may use the repositories to prepare and check data.
		JavaClasses classes = new ClassFileImporter()
				.withImportOption(com.tngtech.archunit.core.importer.ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("lk.lactoledger");
		assertThat(classes.contain("lk.lactoledger.collectioncenter.FirstAdminBootstrap")).isTrue();
		assertThat(bootstrapRepositoryUsers(classes, BOOTSTRAP_REPOSITORIES, BOOTSTRAP_USERS)).isEmpty();
	}

	// Given every @Repository class
	// When their public methods are checked
	// Then each takes a CallerScope, except the six pre-authentication repositories (Invariant 6)
	@Test
	void reqFuncAuth3_givenAllRepositories_whenCheckingPublicMethods_thenEachTakesCallerScope() {
		JavaClasses classes = project();
		assertThat(classes.contain("lk.lactoledger.inquiry.InquiryRepository")).isTrue();
		assertThat(unscopedRepositoryMethods(classes, UNSCOPED_REPOSITORIES)).isEmpty();
	}

	// Given every @Service class
	// When their public methods are checked
	// Then each carries @PreAuthorize (direct or meta), except AuthService (login happens before any role exists)
	@Test
	void reqFuncAuth6_givenAllServices_whenCheckingPublicMethods_thenEachCarriesPreAuthorize() {
		JavaClasses classes = project();
		assertThat(classes.contain("lk.lactoledger.inquiry.InquiryQueryService")).isTrue();
		assertThat(unguardedServiceMethods(classes, UNGUARDED_SERVICES)).isEmpty();
	}

	// Given every route
	// When looking for write routes owned by Aggregator Management
	// Then there is none (REQ-FUNC-AUTH.4: read-only)
	@Test
	void reqFuncAuth4_givenAllRoutes_whenLookingForAggregatorWrites_thenNone() {
		assertThat(aggregatorWriteRoutes(project(), AGGREGATOR_WRITE_EXEMPT)).isEmpty();
	}

	// Given every @RestController, test-only ones included
	// When their direct dependencies are checked
	// Then none is a @Repository: controllers go through services, where @PreAuthorize and CallerScope apply
	@Test
	void reqFuncAuth6_givenAllControllers_whenCheckingDependencies_thenNoneUsesARepositoryDirectly() {
		JavaClasses classes = project();
		assertThat(classes.contain("lk.lactoledger.inquiry.InquiryProbeController")).isTrue();
		assertThat(controllersUsingRepositories(classes)).isEmpty();
	}
}
