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
 * Placeholder for Epic 5 (REQ-FUNC-FARMCC.2, TC-BB-FARMCC-02): no Milk Intake Record without consent. Every @Service or
 * @RestController class in lk.lactoledger.intake must depend on FarmerCCService, whose requireRegisteredFarmer is the
 * consent gate. The intake package is empty today, so the rule passes; it fails on a fixture that skips the gate.
 */
class IntakeConsentGateArchTest {

	// ---- fixtures: nested, so the project-wide rule skips them --------------------------------------------

	@Service
	abstract static class GatedServiceFixture {
		private FarmerCCService farmers;
	}

	@RestController
	abstract static class UngatedControllerFixture {
	}

	// ---- rule ---------------------------------------------------------------------------------------------

	/** Intake services and controllers (in the package pattern) with no dependency on FarmerCCService. */
	static List<String> ungatedIntakeClasses(JavaClasses classes, String packagePattern) {
		return classes.stream().filter(c -> c.getPackageName().matches(packagePattern))
				.filter(c -> c.isAnnotatedWith(Service.class) || c.isAnnotatedWith(RestController.class))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.noneMatch(d -> d.getTargetClass().isEquivalentTo(FarmerCCService.class)))
				.map(JavaClass::getName).toList();
	}

	private static JavaClasses project() {
		return new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("lk.lactoledger");
	}

	// Given a gated service and an ungated controller (fixtures in this package)
	// When the rule is applied
	// Then only the ungated controller is reported
	@Test
	void reqFuncFarmcc2_givenFixtures_whenRuleApplied_thenOnlyUngatedClassReported() {
		JavaClasses fixtures = new ClassFileImporter().importClasses(GatedServiceFixture.class,
				UngatedControllerFixture.class);
		assertThat(ungatedIntakeClasses(fixtures, "lk\\.lactoledger\\.intake"))
				.containsExactly(UngatedControllerFixture.class.getName());
	}

	// Given every class in lk.lactoledger.intake (empty today)
	// When checking for the consent gate
	// Then every intake service and controller depends on FarmerCCService (Epic 5 must keep this true)
	@Test
	void reqFuncFarmcc2_givenIntakePackage_whenCheckingGate_thenEveryClassDependsOnFarmerCCService() {
		JavaClasses classes = project();
		assertThat(classes.contain("lk.lactoledger.farmer.FarmerCCService")).isTrue();
		assertThat(ungatedIntakeClasses(classes, "lk\\.lactoledger\\.intake.*")).isEmpty();
	}
}
