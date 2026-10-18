package lk.lactoledger.intake;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import lk.lactoledger.farmer.FarmerCCService;

import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RestController;

/**
 * REQ-FUNC-FARMCC.2, TC-BB-FARMCC-02: no Milk Intake Record without consent. The gate is FarmerCCService's
 * requireRegisteredFarmer, called by the layer that writes (ADR-0007 I2). Rule: every @Service in lk.lactoledger.intake
 * depends on FarmerCCService; every @RestController there depends on FarmerCCService OR on an intake @Service that
 * does. Shown to fail on fixtures that skip the gate, directly or through a service.
 */
class IntakeConsentGateArchTest {

	// ---- fixtures: nested, so the project-wide rule skips them --------------------------------------------

	@Service
	abstract static class GatedServiceFixture {
		private FarmerCCService farmers;
	}

	@Service
	abstract static class UngatedServiceFixture {
	}

	@RestController
	abstract static class ControllerOfGatedServiceFixture {
		private GatedServiceFixture service;
	}

	@RestController
	abstract static class ControllerOfUngatedServiceFixture {
		private UngatedServiceFixture service;
	}

	@RestController
	abstract static class ControllerWithNothingFixture {
	}

	@RestController
	abstract static class ControllerWithGateFixture {
		private FarmerCCService farmers;
	}

	// ---- rule ---------------------------------------------------------------------------------------------

	private static boolean dependsOn(JavaClass c, java.util.function.Predicate<JavaClass> target) {
		return c.getDirectDependenciesFromSelf().stream().anyMatch(d -> target.test(d.getTargetClass()));
	}

	/**
	 * Intake services with no dependency on FarmerCCService, and intake controllers that depend neither on
	 * FarmerCCService nor on a gated intake service (in the package pattern).
	 */
	static List<String> ungatedIntakeClasses(JavaClasses classes, String packagePattern) {
		List<JavaClass> inPackage = classes.stream().filter(c -> c.getPackageName().matches(packagePattern)).toList();
		List<JavaClass> gatedServices = inPackage.stream().filter(c -> c.isAnnotatedWith(Service.class))
				.filter(c -> dependsOn(c, t -> t.isEquivalentTo(FarmerCCService.class))).toList();
		List<String> ungatedServices = inPackage.stream().filter(c -> c.isAnnotatedWith(Service.class))
				.filter(c -> !gatedServices.contains(c)).map(JavaClass::getName).toList();
		List<String> ungatedControllers = inPackage.stream().filter(c -> c.isAnnotatedWith(RestController.class))
				.filter(c -> !dependsOn(c, t -> t.isEquivalentTo(FarmerCCService.class) || gatedServices.contains(t)))
				.map(JavaClass::getName).toList();
		return java.util.stream.Stream.concat(ungatedServices.stream(), ungatedControllers.stream()).toList();
	}

	private static JavaClasses project() {
		return new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("lk.lactoledger");
	}

	// Given gated and ungated services and controllers (fixtures in this package)
	// When the rule is applied
	// Then only the ungated service and the controllers that reach no gate are reported
	@Test
	void reqFuncFarmcc2_givenFixtures_whenRuleApplied_thenOnlyUngatedClassesReported() {
		JavaClasses fixtures = new ClassFileImporter().importClasses(GatedServiceFixture.class,
				UngatedServiceFixture.class, ControllerOfGatedServiceFixture.class,
				ControllerOfUngatedServiceFixture.class, ControllerWithNothingFixture.class,
				ControllerWithGateFixture.class);
		assertThat(ungatedIntakeClasses(fixtures, "lk\\.lactoledger\\.intake")).containsExactlyInAnyOrder(
				UngatedServiceFixture.class.getName(), ControllerOfUngatedServiceFixture.class.getName(),
				ControllerWithNothingFixture.class.getName());
	}

	// Given every class in lk.lactoledger.intake
	// When checking for the consent gate
	// Then every service depends on FarmerCCService and every controller reaches it directly or through its service
	@Test
	void reqFuncFarmcc2_givenIntakePackage_whenCheckingGate_thenEveryClassReachesFarmerCCService() {
		JavaClasses classes = project();
		assertThat(classes.contain("lk.lactoledger.farmer.FarmerCCService")).isTrue();
		assertThat(classes.contain("lk.lactoledger.intake.IntakeService")).isTrue();
		assertThat(ungatedIntakeClasses(classes, "lk\\.lactoledger\\.intake.*")).isEmpty();
	}
}
