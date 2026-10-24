package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import lk.lactoledger.inquiry.InquiryReplySubmittedEvent;
import lk.lactoledger.inquiry.InquiryRepository;
import lk.lactoledger.ledger.LedgerService;
import lk.lactoledger.pricing.PricingEngine;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Structure of the notification package (SRS 4.4, ADR-0007 I3, TBD-09 and TBD-14 isolated behind one seam each):
 * callers use the SmsGatewayClient interface only, the service goes through the dispatch policy, nothing outside the
 * package touches the receipt repository, the package never touches the Ledger or Pricing, and money never touches
 * floating point. Each rule is a function, shown to fail on fixtures.
 */
class NotificationPackageRulesTest {

	private static final Path NOTIFICATION_SOURCES = Path.of("src", "main", "java", "lk", "lactoledger",
			"notification");
	private static final Pattern FLOATING_POINT = Pattern.compile("\\b(float|double|Float|Double)\\b");

	// ---- fixtures -----------------------------------------------------------------------------------------

	abstract static class OutsiderFixture {
		NotifyLkSmsGatewayClient client;
	}

	abstract static class InterfaceUserFixture {
		SmsGatewayClient client;
	}

	abstract static class LedgerUserFixture {
		LedgerService ledger;
	}

	abstract static class PricingUserFixture {
		PricingEngine pricing;
	}

	abstract static class InquiryRepositoryUserFixture {
		InquiryRepository repository;
	}

	abstract static class InquiryEventUserFixture {
		InquiryReplySubmittedEvent event;
	}

	// ---- rules --------------------------------------------------------------------------------------------

	/** Classes outside the allowed package prefix that depend directly on the target class. */
	static List<String> usersOutside(JavaClasses classes, String targetName, String allowedPackagePrefix) {
		return classes.stream().filter(c -> !c.getPackageName().startsWith(allowedPackagePrefix))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> d.getTargetClass().getName().equals(targetName)))
				.map(JavaClass::getName).toList();
	}

	/** Classes with the given simple name that depend directly on any of the forbidden classes. */
	static List<String> dependingOn(JavaClasses classes, String simpleName, List<String> forbiddenNames) {
		return classes.stream().filter(c -> c.getSimpleName().equals(simpleName))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.anyMatch(d -> forbiddenNames.contains(d.getTargetClass().getName())))
				.map(JavaClass::getName).toList();
	}

	/** Classes in the package prefix that depend on a class whose package starts with a forbidden prefix. */
	static List<String> dependingOnPackages(JavaClasses classes, String packagePrefix, List<String> forbiddenPrefixes) {
		return classes.stream().filter(c -> c.getPackageName().startsWith(packagePrefix))
				.filter(c -> c.getDirectDependenciesFromSelf().stream().anyMatch(d -> forbiddenPrefixes.stream()
						.anyMatch(p -> d.getTargetClass().getPackageName().startsWith(p))))
				.map(JavaClass::getName).toList();
	}

	/** Classes in the package prefix that depend on a class of the inquiry package other than the allowed one. */
	static List<String> inquiryDependenciesExcept(JavaClasses classes, String packagePrefix, String allowedSimpleName) {
		return classes.stream().filter(c -> c.getPackageName().startsWith(packagePrefix))
				.filter(c -> c.getDirectDependenciesFromSelf().stream()
						.map(d -> d.getTargetClass())
						.anyMatch(t -> t.getPackageName().equals("lk.lactoledger.inquiry")
								&& !t.getSimpleName().equals(allowedSimpleName)))
				.map(JavaClass::getName).toList();
	}

	static List<String> floatingPointLines(Path root) throws IOException {
		try (Stream<Path> files = Files.walk(root)) {
			return files.filter(f -> f.toString().endsWith(".java")).flatMap(f -> lines(f).stream())
					.filter(l -> !isComment(l.trim()))
					.filter(l -> FLOATING_POINT.matcher(withoutTrailingComment(l)).find()).toList();
		}
	}

	private static String withoutTrailingComment(String line) {
		int comment = line.indexOf("//");
		return comment < 0 ? line : line.substring(0, comment);
	}

	private static List<String> lines(Path file) {
		try {
			return Files.readAllLines(file);
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private static boolean isComment(String trimmed) {
		return trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*");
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
	void reqFuncSms3_givenFixtures_whenRulesApplied_thenOnlyOffendersReported(@TempDir Path dir) throws IOException {
		JavaClasses fixtures = new ClassFileImporter().importClasses(OutsiderFixture.class, InterfaceUserFixture.class,
				LedgerUserFixture.class, PricingUserFixture.class, InquiryRepositoryUserFixture.class,
				InquiryEventUserFixture.class);

		assertThat(usersOutside(fixtures, NotifyLkSmsGatewayClient.class.getName(), "some.other"))
				.containsExactly(OutsiderFixture.class.getName());
		assertThat(usersOutside(fixtures, NotifyLkSmsGatewayClient.class.getName(), "lk.lactoledger.notification"))
				.isEmpty();
		assertThat(dependingOn(fixtures, "OutsiderFixture",
				List.of(SmsGatewayClient.class.getName(), NotifyLkSmsGatewayClient.class.getName())))
				.containsExactly(OutsiderFixture.class.getName());
		assertThat(dependingOn(fixtures, "InterfaceUserFixture",
				List.of(SmsGatewayClient.class.getName(), NotifyLkSmsGatewayClient.class.getName())))
				.containsExactly(InterfaceUserFixture.class.getName());
		assertThat(dependingOn(fixtures, "InterfaceUserFixture", List.of("nothing.Here"))).isEmpty();
		assertThat(dependingOnPackages(fixtures, "lk.lactoledger.notification",
				List.of("lk.lactoledger.ledger", "lk.lactoledger.pricing")))
				.containsExactlyInAnyOrder(LedgerUserFixture.class.getName(), PricingUserFixture.class.getName());

		assertThat(dependingOnPackages(fixtures, "lk.lactoledger.notification", List.of("lk.lactoledger.notification")))
				.containsExactlyInAnyOrder(OutsiderFixture.class.getName(), InterfaceUserFixture.class.getName());
		assertThat(inquiryDependenciesExcept(fixtures, "lk.lactoledger.notification", "InquiryReplySubmittedEvent"))
				.containsExactly(InquiryRepositoryUserFixture.class.getName());
		assertThat(inquiryDependenciesExcept(fixtures, "lk.lactoledger.notification", "InquiryRepository"))
				.containsExactly(InquiryEventUserFixture.class.getName());

		Files.writeString(dir.resolve("Bad.java"), "double x = 1.0;\n// double in a comment\nprivate float y;\n");
		Files.writeString(dir.resolve("Good.java"), "BigDecimal money = BigDecimal.ZERO; // not a float\n");
		assertThat(floatingPointLines(dir)).containsExactlyInAnyOrder("double x = 1.0;", "private float y;");
	}

	// ---- the rules hold for the project -------------------------------------------------------------------

	// Given every main class
	// When looking for users of NotifyLkSmsGatewayClient outside lk.lactoledger.notification
	// Then there are none
	@Test
	void reqFuncSms3_givenMainClasses_whenLookingForGatewayClassUsers_thenNoneOutsideNotification() {
		JavaClasses main = main();

		assertThat(main.contain(NotifyLkSmsGatewayClient.class)).isTrue();
		assertThat(usersOutside(main, NotifyLkSmsGatewayClient.class.getName(), "lk.lactoledger.notification"))
				.isEmpty();
	}

	// Given NotificationService
	// When looking at its dependencies
	// Then it uses the dispatch policy and never SmsGatewayClient or NotifyLkSmsGatewayClient (TBD-09 seam)
	@Test
	void reqFuncSms7_givenNotificationService_whenLookingAtDependencies_thenPolicyOnly() {
		JavaClasses main = main();

		assertThat(main.contain(NotificationService.class)).isTrue();
		assertThat(dependingOn(main, "NotificationService",
				List.of(SmsGatewayClient.class.getName(), NotifyLkSmsGatewayClient.class.getName()))).isEmpty();
	}

	// Given every class in lk.lactoledger.notification
	// When looking for dependencies on the ledger or pricing packages
	// Then there are none: the balance comes from the event (REQ-FUNC-SMS.1)
	@Test
	void reqFuncSms1_givenNotificationPackage_whenLookingForLedgerOrPricing_thenNone() {
		assertThat(dependingOnPackages(main(), "lk.lactoledger.notification",
				List.of("lk.lactoledger.ledger", "lk.lactoledger.pricing"))).isEmpty();
	}

	// Given every main class
	// When looking for users of SmsReceiptRepository outside lk.lactoledger.notification
	// Then there are none
	@Test
	void reqFuncSms1_givenMainClasses_whenLookingForReceiptRepositoryUsers_thenNoneOutsideNotification() {
		JavaClasses main = main();

		assertThat(main.contain(SmsReceiptRepository.class)).isTrue();
		assertThat(usersOutside(main, SmsReceiptRepository.class.getName(), "lk.lactoledger.notification")).isEmpty();
	}

	// Given every class in lk.lactoledger.inquiry
	// When looking for dependencies on the notification package
	// Then there are none: events flow one way (REQ-FUNC-SMS.6)
	@Test
	void reqFuncSms6_givenInquiryPackage_whenLookingForNotificationDependencies_thenNone() {
		JavaClasses main = main();

		assertThat(main.contain(InquiryReplySubmittedEvent.class)).isTrue();
		assertThat(dependingOnPackages(main, "lk.lactoledger.inquiry", List.of("lk.lactoledger.notification")))
				.isEmpty();
	}

	// Given every class in lk.lactoledger.notification
	// When looking for dependencies on the inquiry package
	// Then the only one is InquiryReplySubmittedEvent
	@Test
	void reqFuncSms4_givenNotificationPackage_whenLookingForInquiryDependencies_thenOnlyTheEvent() {
		assertThat(inquiryDependenciesExcept(main(), "lk.lactoledger.notification", "InquiryReplySubmittedEvent"))
				.isEmpty();
	}

	// Given the sources of the notification package
	// When scanning for float and double
	// Then money never touches floating point (Invariant 1)
	@Test
	void invariant1_givenNotificationSources_whenScanningForFloatingPoint_thenNone() throws IOException {
		assertThat(NOTIFICATION_SOURCES).isDirectory();
		assertThat(floatingPointLines(NOTIFICATION_SOURCES)).isEmpty();
	}
}
