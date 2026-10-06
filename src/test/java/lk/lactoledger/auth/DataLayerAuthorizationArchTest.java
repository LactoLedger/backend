package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.web.bind.annotation.RestController;

/**
 * ADR-0005 G3, G4, G7: data-layer RBAC is structural. Repositories take a CallerScope, services carry a role
 * annotation, and Aggregator Management never owns a write route. Each rule is a function, shown to fail on fixtures.
 */
class DataLayerAuthorizationArchTest {

	/** The four pre-authentication repositories: they run before any caller exists. */
	static final Set<String> UNSCOPED_REPOSITORIES = Set.of("StaffLoginRepository", "AggregatorLoginRepository",
			"PortalLoginRepository", "PortalSessionRepository");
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

	@RestController
	abstract static class AggregatorReadFixture {
		@GetMapping("/fixture")
		@RequiresAggregatorManagement
		abstract String read();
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

	/** Routes mapped to POST, PUT, PATCH or DELETE that carry @RequiresAggregatorManagement. */
	static List<String> aggregatorWriteRoutes(JavaClasses classes, Set<String> exempt) {
		return classes.stream().filter(c -> !exempt.contains(c.getSimpleName()))
				.flatMap(c -> c.getMethods().stream())
				.filter(m -> m.isAnnotatedWith(PostMapping.class) || m.isAnnotatedWith(PutMapping.class)
						|| m.isAnnotatedWith(PatchMapping.class) || m.isAnnotatedWith(DeleteMapping.class))
				.filter(m -> m.isAnnotatedWith(RequiresAggregatorManagement.class)
						|| m.getOwner().isAnnotatedWith(RequiresAggregatorManagement.class))
				.map(m -> m.getOwner().getSimpleName() + "." + m.getName()).toList();
	}

	private static JavaClasses project() {
		return new ClassFileImporter().importPackages("lk.lactoledger").that(
				DescribedPredicate.describe("not an arch fixture",
						(JavaClass c) -> !c.getName().startsWith(DataLayerAuthorizationArchTest.class.getName() + "$")));
	}

	private static JavaClasses fixtures() {
		return new ClassFileImporter().importClasses(ScopedRepositoryFixture.class, UnscopedRepositoryFixture.class,
				GuardedServiceFixture.class, UnguardedServiceFixture.class, AggregatorWriteFixture.class,
				AggregatorReadFixture.class);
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
		assertThat(aggregatorWriteRoutes(fixtures, Set.of())).containsExactly("AggregatorWriteFixture.write");
		assertThat(aggregatorWriteRoutes(fixtures, Set.of("AggregatorWriteFixture"))).isEmpty();
	}

	// ---- the rules hold for the project -------------------------------------------------------------------

	// Given every @Repository class
	// When their public methods are checked
	// Then each takes a CallerScope, except the four pre-authentication repositories (Invariant 6)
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
}
