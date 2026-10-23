package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import org.junit.jupiter.api.Test;

/**
 * Callers use the SmsGatewayClient interface only (SRS 4.4, TBD-09, TBD-14 isolated behind one seam). The rule is a
 * function, shown to fail on a fixture.
 */
class NotificationPackageRulesTest {

	// ---- fixtures -----------------------------------------------------------------------------------------

	abstract static class OutsiderFixture {
		NotifyLkSmsGatewayClient client;
	}

	abstract static class InterfaceUserFixture {
		SmsGatewayClient client;
	}

	// ---- rules --------------------------------------------------------------------------------------------

	/** Classes outside the allowed package prefix that depend directly on the Notify.lk client class. */
	static List<String> clientUsersOutside(JavaClasses classes, String allowedPackagePrefix) {
		return classes.stream().filter(c -> !c.getPackageName().startsWith(allowedPackagePrefix))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getName().equals(NotifyLkSmsGatewayClient.class.getName())))
				.map(JavaClass::getName).toList();
	}

	// Given a fixture using the client class and one using the interface, treated as outside the package
	// When the rule is applied
	// Then only the first is reported
	@Test
	void reqFuncSms3_givenFixtures_whenRuleApplied_thenOnlyClassUserReported() {
		JavaClasses fixtures = new ClassFileImporter().importClasses(OutsiderFixture.class, InterfaceUserFixture.class);

		assertThat(clientUsersOutside(fixtures, "some.other")).containsExactly(OutsiderFixture.class.getName());
	}

	// Given every main class
	// When looking for users of NotifyLkSmsGatewayClient outside lk.lactoledger.notification
	// Then there are none
	@Test
	void reqFuncSms3_givenMainClasses_whenLookingForGatewayClassUsers_thenNoneOutsideNotification() {
		JavaClasses main = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("lk.lactoledger");

		assertThat(main.contain(NotifyLkSmsGatewayClient.class)).isTrue();
		assertThat(clientUsersOutside(main, "lk.lactoledger.notification")).isEmpty();
	}
}
