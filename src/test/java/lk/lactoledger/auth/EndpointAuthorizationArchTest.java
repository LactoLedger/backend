package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import java.util.List;
import java.util.Set;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REQ-FUNC-AUTH.6: every endpoint method must say who may call it (ADR-0003, E5), because the chain only requires
 * "authenticated". The rule is a function so it can be shown to fail on a deliberately unguarded controller.
 */
class EndpointAuthorizationArchTest {

	/** Controllers that are open to everyone or to every role by design. */
	static final Set<String> WHITELIST = Set.of("HealthController", "AuthController");

	/** Abstract, so component scanning never registers them; skipped by the real rule. */
	@RestController
	abstract static class UnguardedFixture {
		@GetMapping("/fixture")
		abstract String open();
	}

	@RestController
	abstract static class GuardedFixture {
		@GetMapping("/fixture")
		@RequiresFarmer
		abstract String closed();
	}

	@RestController
	abstract static class PermitAllFixture {
		@GetMapping("/fixture")
		@PreAuthorize("permitAll()")
		abstract String open();
	}

	@RestController
	@RequiresFarmer
	abstract static class ClassGuardedFixture {
		@GetMapping("/fixture")
		abstract String closed();
	}

	/**
	 * Endpoint methods (any Spring mapping annotation) that are not guarded outside the whitelist. A method is
	 * guarded by @PreAuthorize or a @Requires... annotation on the method or its class, and a direct @PreAuthorize
	 * whose value is permitAll() does not count.
	 */
	static List<String> unguardedEndpoints(JavaClasses classes, Set<String> whitelist) {
		return classes.stream().filter(c -> c.isAnnotatedWith(RestController.class))
				.filter(c -> !whitelist.contains(c.getSimpleName()))
				.flatMap(c -> c.getMethods().stream())
				.filter(m -> m.isMetaAnnotatedWith(RequestMapping.class))
				.filter(m -> !isGuarded(m))
				.map(m -> m.getOwner().getSimpleName() + "." + m.getName()).toList();
	}

	private static boolean isGuarded(JavaMethod method) {
		boolean present = method.isMetaAnnotatedWith(PreAuthorize.class)
				|| method.getOwner().isMetaAnnotatedWith(PreAuthorize.class);
		return present && !directValue(method).contains("permitAll");
	}

	/** Expression of a direct @PreAuthorize on the method, else on its class, else empty. */
	private static String directValue(JavaMethod method) {
		if (method.isAnnotatedWith(PreAuthorize.class)) {
			return String.valueOf(method.getAnnotationOfType(PreAuthorize.class).value());
		}
		if (method.getOwner().isAnnotatedWith(PreAuthorize.class)) {
			return String.valueOf(method.getOwner().getAnnotationOfType(PreAuthorize.class).value());
		}
		return "";
	}

	private static JavaClasses project() {
		return new ClassFileImporter().importPackages("lk.lactoledger").that(
				com.tngtech.archunit.base.DescribedPredicate.describe("not an arch fixture",
						(JavaClass c) -> !c.getName().startsWith(EndpointAuthorizationArchTest.class.getName() + "$")));
	}

	// Given controllers that are unguarded, guarded, permitAll-guarded and class-guarded
	// When the rule is applied
	// Then the unguarded and permitAll ones are reported, the others are not, and the whitelist silences them
	@Test
	void reqFuncAuth6_givenFixtureControllers_whenRuleApplied_thenOnlyUnguardedAndPermitAllAreReported() {
		JavaClasses fixtures = new ClassFileImporter().importClasses(UnguardedFixture.class, GuardedFixture.class,
				PermitAllFixture.class, ClassGuardedFixture.class);
		assertThat(unguardedEndpoints(fixtures, Set.of())).containsExactlyInAnyOrder("UnguardedFixture.open",
				"PermitAllFixture.open");
		assertThat(unguardedEndpoints(fixtures, Set.of("UnguardedFixture", "PermitAllFixture"))).isEmpty();
	}

	// Given every @RestController under lk.lactoledger (main and test)
	// When their mapped methods are checked
	// Then each carries @PreAuthorize (directly or through a @Requires... annotation), except whitelisted classes
	@Test
	void reqFuncAuth6_givenAllControllers_whenCheckingMappedMethods_thenEachIsAuthorizedOrWhitelisted() {
		JavaClasses classes = project();
		assertThat(classes.contain("lk.lactoledger.common.HealthController")).isTrue();
		assertThat(classes.contain("lk.lactoledger.common.security.ProbeController")).isTrue();
		assertThat(unguardedEndpoints(classes, WHITELIST)).isEmpty();
	}

	// Given the main sources
	// When looking for uses of SecurityContextHolder
	// Then only lk.lactoledger.common.security touches it directly (callers use the typed principal instead)
	@Test
	void reqFuncAuth6_givenMainSources_whenLookingForSecurityContextHolder_thenOnlyCommonSecurityUsesIt() {
		JavaClasses main = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("lk.lactoledger");
		noClasses().that().resideOutsideOfPackage("lk.lactoledger.common.security..").should()
				.dependOnClassesThat().areAssignableTo(SecurityContextHolder.class).check(main);
	}
}
