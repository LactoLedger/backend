package lk.lactoledger.pricing;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * REQ-FUNC-PRICE.4: application.yml and .env.example name exactly the same PRICING_* variables, none with a default.
 *
 * Traceability (SRS Appendix F): TC-BB-PRICE-04, TC-WB-PRICE-04.
 */
class PricingEnvContractTest {

	private static final Pattern YML_VARIABLE = Pattern.compile("\\$\\{(PRICING_[A-Z0-9_]+)(:[^}]*)?}");
	private static final Pattern ENV_LINE = Pattern.compile("^(PRICING_[A-Z0-9_]+)=(.*)$", Pattern.MULTILINE);

	static Set<String> ymlNames(String text) {
		Set<String> names = new TreeSet<>();
		Matcher m = YML_VARIABLE.matcher(text);
		while (m.find()) {
			names.add(m.group(1));
		}
		return names;
	}

	static Set<String> ymlNamesWithDefault(String text) {
		Set<String> names = new TreeSet<>();
		Matcher m = YML_VARIABLE.matcher(text);
		while (m.find()) {
			if (m.group(2) != null) {
				names.add(m.group(1));
			}
		}
		return names;
	}

	static Set<String> envNames(String text) {
		Set<String> names = new TreeSet<>();
		Matcher m = ENV_LINE.matcher(text);
		while (m.find()) {
			names.add(m.group(1));
		}
		return names;
	}

	static List<String> emptyEnvValues(String text) {
		Matcher m = ENV_LINE.matcher(text);
		List<String> empty = new ArrayList<>();
		while (m.find()) {
			if (m.group(2).isBlank()) {
				empty.add(m.group(1));
			}
		}
		return empty;
	}

	// Given sample yml and env text
	// When the scans run
	// Then names, defaults and empty values are found (so the rule can fail)
	@Test
	void reqFuncPrice4_givenSampleText_whenScanned_thenFindingsReported() {
		String yml = "a: ${PRICING_A}\nb: ${PRICING_B:5}\nc: ${OTHER}";
		String env = "PRICING_A=1\nPRICING_B=\n# PRICING_C=3\nPRICING_D=4";
		assertThat(ymlNames(yml)).containsExactly("PRICING_A", "PRICING_B");
		assertThat(ymlNamesWithDefault(yml)).containsExactly("PRICING_B");
		assertThat(envNames(env)).containsExactly("PRICING_A", "PRICING_B", "PRICING_D");
		assertThat(emptyEnvValues(env)).containsExactly("PRICING_B");
	}

	// Given application.yml and .env.example
	// When their PRICING_* names are compared
	// Then they are identical, 17 in number, none is empty and none has a default
	@Test
	void reqFuncPrice4_givenYmlAndEnvExample_whenCompared_thenSameNamesNoDefaultsNoneEmpty() throws IOException {
		String yml = Files.readString(Path.of("src", "main", "resources", "application.yml"));
		String env = Files.readString(Path.of(".env.example"));
		assertThat(ymlNames(yml)).hasSize(17).isEqualTo(envNames(env));
		assertThat(ymlNamesWithDefault(yml)).isEmpty();
		assertThat(emptyEnvValues(env)).isEmpty();
	}
}
