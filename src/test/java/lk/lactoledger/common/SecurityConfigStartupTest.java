package lk.lactoledger.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Startup rules of the CORS and HSTS settings (ADR-0015 D22, D23, REQ-NF-SEC-3.5): an empty or wildcard CORS_ORIGIN and a
 * negative HSTS max-age stop the application before it serves anything; the application never trusts X-Forwarded
 * headers. Plain JUnit, no Spring context.
 * Traceability (SRS Appendix F): TC-SEC-05, REQ-FUNC-PDPA.5.
 */
class SecurityConfigStartupTest {

	private final SecurityConfig config = new SecurityConfig();

	// Given CORS_ORIGIN values that are empty, blank, only commas, or contain a wildcard
	// When the CORS source is built
	// Then startup fails with a message that names the variable
	@Test
	void reqNfSec35_givenEmptyOrWildcardOrigins_whenBuildingCorsSource_thenStartupFails() {
		for (String origins : new String[] { "", "   ", " , ,", "*", "http://localhost:5173,*", " * " }) {
			assertThatThrownBy(() -> config.corsConfigurationSource(origins)).as("[" + origins + "]")
					.isInstanceOf(IllegalStateException.class).hasMessageContaining("CORS_ORIGIN");
		}
	}

	// Given two explicit origins with spaces around them
	// When the CORS source is built
	// Then both are allowed exactly, credentials stay off, and an unlisted origin is not allowed
	@Test
	void reqNfSec35_givenTwoExplicitOrigins_whenBuildingCorsSource_thenExactlyThoseAreAllowed() {
		CorsConfigurationSource source = config
				.corsConfigurationSource(" http://localhost:5173 ,https://portal.example.test");

		CorsConfiguration cors = source.getCorsConfiguration(new MockHttpServletRequest("GET", "/api/v1/health"));
		assertThat(cors.getAllowedOrigins()).containsExactly("http://localhost:5173", "https://portal.example.test");
		assertThat(cors.checkOrigin("https://evil.example.test")).isNull();
		assertThat(cors.getAllowCredentials()).isFalse();
	}

	// Given HSTS max-age values
	// When they are checked
	// Then a negative value fails startup and zero and positive values pass
	@Test
	void reqFuncPdpa5_givenNegativeHstsMaxAge_whenChecked_thenStartupFails() {
		assertThatThrownBy(() -> SecurityConfig.checkedHstsMaxAge(-1)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("HSTS_MAX_AGE_SECONDS");
		assertThat(SecurityConfig.checkedHstsMaxAge(0)).isZero();
		assertThat(SecurityConfig.checkedHstsMaxAge(SecurityConfig.DEFAULT_HSTS_MAX_AGE_SECONDS))
				.isEqualTo(2_592_000L);
	}

	// Given the shipped application.yml
	// When it is read as text
	// Then it does not turn on forward-headers handling, so X-Forwarded headers are never trusted (D23), and the HSTS
	//      default in the file equals the constant in the code
	@Test
	void reqFuncPdpa5_givenApplicationYml_whenRead_thenNoForwardHeadersStrategyAndHstsDefaultMatches()
			throws Exception {
		String yml = Files.readString(Path.of("src", "main", "resources", "application.yml"));
		assertThat(yml).doesNotContain("forward-headers-strategy").doesNotContain("FORWARD_HEADERS");
		assertThat(yml).contains("hsts-max-age-seconds: ${HSTS_MAX_AGE_SECONDS:"
				+ SecurityConfig.DEFAULT_HSTS_MAX_AGE_SECONDS + "}");
	}
}
