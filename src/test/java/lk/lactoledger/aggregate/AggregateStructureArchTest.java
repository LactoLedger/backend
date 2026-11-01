package lk.lactoledger.aggregate;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresAggregatorManagement;
import lk.lactoledger.auth.RequiresFarmer;

import org.junit.jupiter.api.Test;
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
 * Structure of the aggregate package (REQ-FUNC-AUTH.4, Invariant 9, ADR-0016 D1, D5): GET routes only, every route and
 * service method is Aggregator-only, repositories take a CallerScope, no response or row type has a component named
 * after a Farmer, Intake, Disbursement or Staff, and nothing outside the package reaches its repository. Each rule is a
 * function and is shown to fail on fixtures. The fixtures carry marker annotations instead of @RestController,
 * @Service or @Repository, so the project-wide arch tests (which import test classes too) never see them.
 */
class AggregateStructureArchTest {

	private static final String AGGREGATE = "lk.lactoledger.aggregate";
	private static final List<String> FORBIDDEN_FRAGMENTS = List.of("farmer", "intake", "disbursement", "staff");

	@Retention(RetentionPolicy.RUNTIME)
	@interface FixtureController {
	}

	@Retention(RetentionPolicy.RUNTIME)
	@interface FixtureService {
	}

	@Retention(RetentionPolicy.RUNTIME)
	@interface FixtureRepository {
	}

	// ---- fixtures -----------------------------------------------------------------------------------------

	@FixtureController
	abstract static class GetOnlyControllerFixture {
		@GetMapping("/a")
		@RequiresAggregatorManagement
		abstract String read();

		@RequestMapping(path = "/b", method = RequestMethod.GET)
		@RequiresAggregatorManagement
		abstract String readToo();
	}

	@FixtureController
	abstract static class PostControllerFixture {
		@PostMapping("/a")
		abstract String write();
	}

	@FixtureController
	abstract static class PutPatchDeleteControllerFixture {
		@PutMapping("/a")
		abstract String put();

		@PatchMapping("/b")
		abstract String patch();

		@DeleteMapping("/c")
		abstract String delete();
	}

	@FixtureController
	abstract static class AnyVerbControllerFixture {
		@RequestMapping("/a")
		abstract String any();
	}

	@FixtureController
	abstract static class MixedVerbControllerFixture {
		@RequestMapping(path = "/a", method = { RequestMethod.GET, RequestMethod.POST })
		abstract String mixed();
	}

	@FixtureController
	@RequestMapping(method = RequestMethod.PUT)
	abstract static class ClassLevelPutControllerFixture {
		@GetMapping("/a")
		abstract String read();
	}

	@FixtureController
	abstract static class FarmerRoleControllerFixture {
		@GetMapping("/a")
		@RequiresFarmer
		abstract String read();
	}

	@FixtureController
	abstract static class UnguardedControllerFixture {
		@GetMapping("/a")
		abstract String read();
	}

	@FixtureService
	abstract static class GuardedServiceFixture {
		@RequiresAggregatorManagement
		public abstract String read();
	}

	@FixtureService
	abstract static class UnguardedServiceFixture {
		public abstract String read();
	}

	@FixtureRepository
	abstract static class ScopedRepositoryFixture {
		public abstract String find(CallerScope scope, String id);
	}

	@FixtureRepository
	abstract static class UnscopedRepositoryFixture {
		public abstract String find(String id);
	}

	record CleanRecordFixture(String collectionCenterId, String name) {
	}

	record FarmerRecordFixture(String farmerId) {
	}

	record IntakeRecordFixture(long intakeCount) {
	}

	record DisbursementRecordFixture(String DisbursementRef) {
	}

	record StaffRecordFixture(String staffName) {
	}

	abstract static class NotARecordFixture {
		String farmerNote;
	}

	abstract static class RepositoryUserFixture {
		UnscopedRepositoryFixture repository;
	}

	abstract static class CleanUserFixture {
		String text;
	}

	// ---- rules --------------------------------------------------------------------------------------------

	private static boolean isPublic(JavaMethod m) {
		return m.getModifiers().contains(JavaModifier.PUBLIC) && !m.getModifiers().contains(JavaModifier.SYNTHETIC);
	}

	private static boolean inPackage(JavaClass c, String prefix) {
		return c.getPackageName().equals(prefix) || c.getPackageName().startsWith(prefix + ".");
	}

	private static String label(JavaMethod m) {
		return m.getOwner().getSimpleName() + "." + m.getName();
	}

	/** Mapped methods that can handle anything but GET: a write shortcut, or a RequestMapping on the method or class that lists another verb or none. */
	static List<String> nonGetEndpoints(JavaClasses classes, String pkg, Class<? extends Annotation> controllerMarker) {
		return controllers(classes, pkg, controllerMarker).flatMap(c -> c.getMethods().stream())
				.filter(m -> m.isMetaAnnotatedWith(RequestMapping.class)).filter(AggregateStructureArchTest::canHandleNonGet)
				.map(AggregateStructureArchTest::label).toList();
	}

	private static boolean canHandleNonGet(JavaMethod m) {
		boolean shortcut = m.isAnnotatedWith(PostMapping.class) || m.isAnnotatedWith(PutMapping.class)
				|| m.isAnnotatedWith(PatchMapping.class) || m.isAnnotatedWith(DeleteMapping.class);
		boolean onMethod = m.isAnnotatedWith(RequestMapping.class) && notOnlyGet(
				m.getAnnotationOfType(RequestMapping.class).method(), true);
		boolean onClass = m.getOwner().isAnnotatedWith(RequestMapping.class)
				&& notOnlyGet(m.getOwner().getAnnotationOfType(RequestMapping.class).method(), false);
		return shortcut || onMethod || onClass;
	}

	/** True when the verbs include something other than GET; an empty list means any verb on a method, no restriction on a class. */
	private static boolean notOnlyGet(RequestMethod[] verbs, boolean emptyMeansAny) {
		if (verbs.length == 0) {
			return emptyMeansAny;
		}
		return Arrays.stream(verbs).anyMatch(v -> v != RequestMethod.GET);
	}

	/** Mapped methods without @RequiresAggregatorManagement on the method itself. */
	static List<String> endpointsWithoutAggregatorRole(JavaClasses classes, String pkg,
			Class<? extends Annotation> controllerMarker) {
		return controllers(classes, pkg, controllerMarker).flatMap(c -> c.getMethods().stream())
				.filter(m -> m.isMetaAnnotatedWith(RequestMapping.class))
				.filter(m -> !m.isAnnotatedWith(RequiresAggregatorManagement.class)).map(AggregateStructureArchTest::label)
				.toList();
	}

	/** Public service methods without @RequiresAggregatorManagement. */
	static List<String> serviceMethodsWithoutAggregatorRole(JavaClasses classes, String pkg,
			Class<? extends Annotation> serviceMarker) {
		return marked(classes, pkg, serviceMarker).flatMap(c -> c.getMethods().stream())
				.filter(AggregateStructureArchTest::isPublic)
				.filter(m -> !m.isAnnotatedWith(RequiresAggregatorManagement.class)).map(AggregateStructureArchTest::label)
				.toList();
	}

	/** Public repository methods that take no CallerScope. */
	static List<String> repositoryMethodsWithoutScope(JavaClasses classes, String pkg,
			Class<? extends Annotation> repositoryMarker) {
		return marked(classes, pkg, repositoryMarker).flatMap(c -> c.getMethods().stream())
				.filter(AggregateStructureArchTest::isPublic)
				.filter(m -> m.getRawParameterTypes().stream().noneMatch(t -> t.isAssignableTo(CallerScope.class)))
				.map(AggregateStructureArchTest::label).toList();
	}

	/** Record components whose name contains farmer, intake, disbursement or staff (any case), in the package. */
	static List<String> forbiddenRecordComponents(JavaClasses classes, String pkg) {
		return classes.stream().filter(c -> inPackage(c, pkg)).filter(AggregateStructureArchTest::isRecord)
				.flatMap(c -> c.getFields().stream().filter(f -> !f.getModifiers().contains(JavaModifier.STATIC))
						.filter(f -> mentionsForbidden(f.getName())).map(f -> c.getSimpleName() + "." + f.getName()))
				.toList();
	}

	private static boolean isRecord(JavaClass c) {
		return c.getRawSuperclass().map(s -> s.isEquivalentTo(Record.class)).orElse(false);
	}

	private static boolean mentionsForbidden(String name) {
		String lower = name.toLowerCase(Locale.ROOT);
		return FORBIDDEN_FRAGMENTS.stream().anyMatch(lower::contains);
	}

	/** Classes outside the package with a direct dependency on the named class. */
	static List<String> dependingOnFromOutside(JavaClasses classes, String pkg, String targetName) {
		return classes.stream().filter(c -> !inPackage(c, pkg))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getName().equals(targetName)))
				.map(JavaClass::getName).toList();
	}

	private static java.util.stream.Stream<JavaClass> controllers(JavaClasses classes, String pkg,
			Class<? extends Annotation> marker) {
		return marked(classes, pkg, marker);
	}

	private static java.util.stream.Stream<JavaClass> marked(JavaClasses classes, String pkg,
			Class<? extends Annotation> marker) {
		return classes.stream().filter(c -> inPackage(c, pkg)).filter(c -> c.isAnnotatedWith(marker));
	}

	private static JavaClasses main() {
		return new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("lk.lactoledger");
	}

	private static JavaClasses fixtures(Class<?>... types) {
		return new ClassFileImporter().importClasses(types);
	}

	// ---- the rules can fail -------------------------------------------------------------------------------

	// Given controller fixtures with every kind of non-GET mapping, and GET-only ones
	// When the GET-only rule is applied
	// Then only the writers (shortcut, any-verb, mixed, class-level PUT) are reported
	@Test
	void reqFuncAuth4_givenControllerFixtures_whenGetOnlyRuleApplied_thenOnlyNonGetReported() {
		JavaClasses classes = fixtures(GetOnlyControllerFixture.class, PostControllerFixture.class,
				PutPatchDeleteControllerFixture.class, AnyVerbControllerFixture.class, MixedVerbControllerFixture.class,
				ClassLevelPutControllerFixture.class);

		assertThat(nonGetEndpoints(classes, AGGREGATE, FixtureController.class)).containsExactlyInAnyOrder(
				"PostControllerFixture.write", "PutPatchDeleteControllerFixture.put",
				"PutPatchDeleteControllerFixture.patch", "PutPatchDeleteControllerFixture.delete",
				"AnyVerbControllerFixture.any", "MixedVerbControllerFixture.mixed",
				"ClassLevelPutControllerFixture.read");
		assertThat(nonGetEndpoints(classes, "some.other.package", FixtureController.class)).isEmpty();
	}

	// Given controller fixtures guarded by Aggregator, by Farmer, and not at all
	// When the role rule is applied
	// Then the Farmer-guarded and unguarded routes are reported
	@Test
	void reqFuncAuth4_givenControllerFixtures_whenRoleRuleApplied_thenOnlyNonAggregatorReported() {
		JavaClasses classes = fixtures(GetOnlyControllerFixture.class, FarmerRoleControllerFixture.class,
				UnguardedControllerFixture.class);

		assertThat(endpointsWithoutAggregatorRole(classes, AGGREGATE, FixtureController.class))
				.containsExactlyInAnyOrder("FarmerRoleControllerFixture.read", "UnguardedControllerFixture.read");
	}

	// Given service and repository fixtures
	// When the service and repository rules are applied
	// Then the unguarded service method and the unscoped repository method are reported
	@Test
	void reqFuncAuth4_givenServiceAndRepositoryFixtures_whenRulesApplied_thenOnlyOffendersReported() {
		JavaClasses classes = fixtures(GuardedServiceFixture.class, UnguardedServiceFixture.class,
				ScopedRepositoryFixture.class, UnscopedRepositoryFixture.class);

		assertThat(serviceMethodsWithoutAggregatorRole(classes, AGGREGATE, FixtureService.class))
				.containsExactly("UnguardedServiceFixture.read");
		assertThat(repositoryMethodsWithoutScope(classes, AGGREGATE, FixtureRepository.class))
				.containsExactly("UnscopedRepositoryFixture.find");
	}

	// Given record fixtures, one clean and four with forbidden component names, and a non-record with one
	// When the component-name rule is applied
	// Then the four records are reported (any case) and the clean record and the non-record are not
	@Test
	void reqFuncAuth4_givenRecordFixtures_whenComponentNameRuleApplied_thenOnlyForbiddenReported() {
		JavaClasses classes = fixtures(CleanRecordFixture.class, FarmerRecordFixture.class, IntakeRecordFixture.class,
				DisbursementRecordFixture.class, StaffRecordFixture.class, NotARecordFixture.class);

		assertThat(forbiddenRecordComponents(classes, AGGREGATE)).containsExactlyInAnyOrder(
				"FarmerRecordFixture.farmerId", "IntakeRecordFixture.intakeCount",
				"DisbursementRecordFixture.DisbursementRef", "StaffRecordFixture.staffName");
	}

	// Given a fixture that uses a repository and one that does not
	// When the outside-dependency rule is applied for the repository
	// Then only the user is reported, and not when the user is treated as inside the package
	@Test
	void reqFuncAuth4_givenDependencyFixtures_whenOutsideRuleApplied_thenOnlyUserReported() {
		JavaClasses classes = fixtures(RepositoryUserFixture.class, CleanUserFixture.class,
				UnscopedRepositoryFixture.class);
		String target = UnscopedRepositoryFixture.class.getName();

		assertThat(dependingOnFromOutside(classes, "some.other.package", target)).containsExactly(
				RepositoryUserFixture.class.getName());
		assertThat(dependingOnFromOutside(classes, AGGREGATE, target)).isEmpty();
	}

	// ---- the rules hold for the project -------------------------------------------------------------------

	// Given every controller in lk.lactoledger.aggregate
	// When the mappings are checked
	// Then there are mapped routes, all GET, all Aggregator-only
	@Test
	void reqFuncAuth4_givenAggregateControllers_whenCheckingMappings_thenGetOnlyAndAggregatorOnly() {
		JavaClasses main = main();

		assertThat(main.contain(AggregateReportController.class)).isTrue();
		assertThat(main.get(AggregateReportController.class).getMethods().stream()
				.filter(m -> m.isMetaAnnotatedWith(RequestMapping.class)).count()).isEqualTo(3);
		assertThat(nonGetEndpoints(main, AGGREGATE, RestController.class)).isEmpty();
		assertThat(endpointsWithoutAggregatorRole(main, AGGREGATE, RestController.class)).isEmpty();
	}

	// Given the aggregate service and repository
	// When their public methods are checked
	// Then every service method carries the Aggregator role and every repository method takes a CallerScope
	@Test
	void reqFuncAuth4_givenAggregateServiceAndRepository_whenCheckingMethods_thenGuardedAndScoped() {
		JavaClasses main = main();

		assertThat(main.contain(AggregateReportService.class)).isTrue();
		assertThat(main.contain(AggregateReportRepository.class)).isTrue();
		assertThat(serviceMethodsWithoutAggregatorRole(main, AGGREGATE, Service.class)).isEmpty();
		assertThat(repositoryMethodsWithoutScope(main, AGGREGATE, Repository.class)).isEmpty();
	}

	// Given every record in lk.lactoledger.aggregate
	// When their components are listed
	// Then none is named after a Farmer, Intake, Disbursement or Staff
	@Test
	void reqFuncAuth4_inv09_givenAggregateRecords_whenListingComponents_thenNoRecordLevelNames() {
		JavaClasses main = main();

		assertThat(main.get(CenterVolumeQualityRow.class).getFields()).isNotEmpty();
		assertThat(forbiddenRecordComponents(main, AGGREGATE)).isEmpty();
	}

	// Given every class outside lk.lactoledger.aggregate
	// When looking for the aggregate repository
	// Then nothing depends on it
	@Test
	void reqFuncAuth4_givenProject_whenLookingForAggregateRepositoryUsers_thenNoneOutsidePackage() {
		assertThat(dependingOnFromOutside(main(), AGGREGATE, AggregateReportRepository.class.getName())).isEmpty();
	}
}
