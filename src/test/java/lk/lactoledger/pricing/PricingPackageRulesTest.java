package lk.lactoledger.pricing;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;

import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Invariant 1 / REQ-FUNC-PRICE.1 and the Non-Functional Note: the pricing package uses no floating point, randomness
 * or clock, and keeps clear of the web, JDBC and sibling business packages (REQ-NF-RELY-5.4). Plain JUnit, no Spring.
 *
 * Traceability (SRS Appendix F): TC-BB-PRICE-01, TC-WB-PRICE-01, TC-RELY-04.
 */
class PricingPackageRulesTest {

	private static final Path PRICING_PACKAGE = Path.of("src", "main", "java", "lk", "lactoledger", "pricing");

	/** Whole-word tokens, plus the two clock calls and Math.random as literal text. */
	private static final Pattern FORBIDDEN = Pattern
			.compile("\\b(float|double|Float|Double|Random)\\b|Math\\.random|Instant\\.now|LocalDateTime\\.now");

	/** Lines of code (not comment lines, not trailing // comments) that use a forbidden token. */
	static List<String> offendingLines(List<String> lines) {
		return lines.stream().filter(l -> !isComment(l.trim())).map(PricingPackageRulesTest::withoutTrailingComment)
				.filter(l -> FORBIDDEN.matcher(l).find()).toList();
	}

	private static boolean isComment(String trimmed) {
		return trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*");
	}

	private static String withoutTrailingComment(String line) {
		int at = line.indexOf("//");
		return at < 0 ? line : line.substring(0, at);
	}

	// Given sample lines that use each forbidden token, and lines that only mention one in a comment or a longer word
	// When the rule is applied
	// Then the code lines are reported and the others are not (so the rule can fail)
	@Test
	void reqNfPrice_invariant1_givenSampleLines_whenRuleApplied_thenOnlyCodeUsesAreReported() {
		List<String> bad = List.of("double x = 1.0;", "float y;", "Float z = null;", "Double w;",
				"new java.util.Random()", "Math.random()", "Instant.now()", "LocalDateTime.now()",
				"BigDecimal.valueOf(1) + (double) 2");
		List<String> fine = List.of(" * a double-axis tier table", "// float is forbidden", "/* Random */",
				"int doubled = 2;", "String s = \"randomized\";", "int x = 1; // double check");
		assertThat(offendingLines(bad)).containsExactlyElementsOf(bad);
		assertThat(offendingLines(fine)).isEmpty();
	}

	// Given every source file of the pricing package
	// When scanning for floating point, randomness and clock reads
	// Then none is used
	@Test
	void reqNfPrice_invariant1_givenPricingSources_whenScanning_thenNoFloatRandomOrClock() throws IOException {
		List<Path> sources;
		try (Stream<Path> files = Files.list(PRICING_PACKAGE)) {
			sources = files.filter(p -> p.toString().endsWith(".java")).toList();
		}
		assertThat(sources).as("scanned files").extracting(p -> p.getFileName().toString())
				.contains("PricingEngine.java", "TierTable.java", "IntakeValidation.java");
		for (Path source : sources) {
			assertThat(offendingLines(Files.readAllLines(source))).as(source.getFileName().toString()).isEmpty();
		}
	}

	private static final JavaClasses PRICING_CLASSES = new ClassFileImporter()
			.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
			.importPackages("lk.lactoledger.pricing");

	// Given the compiled pricing package
	// When its dependencies are checked
	// Then nothing reaches Spring MVC, Spring JDBC, the servlet API or the farmer, ledger, intake and collection
	// center packages
	@Test
	void reqNfRely54_givenPricingClasses_whenDependenciesChecked_thenLayersStayClean() {
		assertThat(PRICING_CLASSES.size()).as("imported classes").isGreaterThan(5);
		ArchRule rule = noClasses().that().resideInAPackage("lk.lactoledger.pricing..").should()
				.dependOnClassesThat().resideInAnyPackage("org.springframework.web..", "org.springframework.jdbc..",
						"jakarta.servlet..", "lk.lactoledger.farmer..", "lk.lactoledger.ledger..",
						"lk.lactoledger.intake..", "lk.lactoledger.collectioncenter..");
		rule.check(PRICING_CLASSES);
	}
}
