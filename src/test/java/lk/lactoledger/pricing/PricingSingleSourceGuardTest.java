package lk.lactoledger.pricing;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Invariant 2 / REQ-FUNC-PRICE.4: pricing logic lives in exactly one module. A text scan of every main source file
 * outside lk/lactoledger/pricing: no code line (comments excluded) may contain the Rule 1 and Rule 2b constants as
 * numeric literals (0.25, 0.22, 0.72) or mention a PRICING_ variable. Plain JUnit.
 * Traceability (SRS Appendix F): TC-WB-PRICE-04.
 */
class PricingSingleSourceGuardTest {

	private static final Path MAIN = Path.of("src", "main", "java");
	private static final Path PRICING_PACKAGE = Path.of("lk", "lactoledger", "pricing");
	private static final List<String> FORBIDDEN = List.of("0.25", "0.22", "0.72", "PRICING_");

	/** Code lines (not comment lines) containing a Rule 1/2b literal as a whole number, or PRICING_. */
	static List<String> offendingLines(List<String> lines) {
		return lines.stream().filter(l -> !isComment(l.trim())).filter(PricingSingleSourceGuardTest::offends)
				.toList();
	}

	private static boolean offends(String line) {
		return FORBIDDEN.stream().anyMatch(token -> mentions(line, token));
	}

	/** A numeric literal must not be part of a longer number (so 10.255 or 0.2500 differ from 0.25 only when longer). */
	private static boolean mentions(String line, String token) {
		int from = 0;
		while (true) {
			int at = line.indexOf(token, from);
			if (at < 0) {
				return false;
			}
			boolean numeric = Character.isDigit(token.charAt(0));
			boolean before = at > 0 && (Character.isDigit(line.charAt(at - 1)) || line.charAt(at - 1) == '.');
			int end = at + token.length();
			boolean after = end < line.length() && Character.isDigit(line.charAt(end));
			if (!numeric || !(before || after)) {
				return true;
			}
			from = at + 1;
		}
	}

	private static boolean isComment(String trimmed) {
		return trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*");
	}

	// Given sample lines with the constants, a PRICING_ variable, similar numbers and comments
	// When the rule is applied
	// Then only the offending code lines are reported (so the rule can fail)
	@Test
	void invariant2_givenSampleLines_whenRuleApplied_thenOnlyOffendersReported() {
		List<String> sample = List.of("BigDecimal a = new BigDecimal(\"0.25\");", "double b = 0.22 * fat;",
				"x = lr * 0.72;", "String v = System.getenv(\"PRICING_BASE_RATE_PER_LITER\");", "int n = 10.255;",
				"BigDecimal ok = new BigDecimal(\"90.25\");", "BigDecimal near = new BigDecimal(\"0.250\");",
				" * NF = 0.25 x LR + 0.22 x Fat + 0.72", "// PRICING_ comes from the environment",
				"/* 0.72 */", "int fine = 25;");
		assertThat(offendingLines(sample)).containsExactly(sample.get(0), sample.get(1), sample.get(2),
				sample.get(3));
	}

	// Given every main source file outside the pricing package
	// When scanning for the Rule 1 and 2b constants and PRICING_ variables
	// Then no code line contains them
	@Test
	void invariant2_givenSourcesOutsidePricingPackage_whenScanning_thenPricingLogicHasOneHome() throws IOException {
		List<Path> sources;
		try (Stream<Path> files = Files.walk(MAIN)) {
			sources = files.filter(p -> p.toString().endsWith(".java"))
					.filter(p -> !MAIN.relativize(p).startsWith(PRICING_PACKAGE)).toList();
		}
		assertThat(sources).as("scanned files").extracting(p -> p.getFileName().toString())
				.contains("IntakeService.java", "LedgerService.java");
		for (Path source : sources) {
			assertThat(offendingLines(Files.readAllLines(source))).as(source.toString()).isEmpty();
		}
	}
}
