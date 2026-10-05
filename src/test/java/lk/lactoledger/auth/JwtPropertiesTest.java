package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.diagnostics.FailureAnalyzer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.support.SpringFactoriesLoader;

class JwtPropertiesTest {

	private static final String SHORT_SECRET = "fake-31-byte-secret-xxxxxxxxxxx";
	private static final String OK_SECRET = "fake-test-secret-of-exactly-32-b";

	// Given a secret of exactly 32 bytes
	// When JwtProperties is built
	// Then it is accepted, and toString does not print the secret (REQ-FUNC-AUTH.1)
	@Test
	void reqFuncAuth1_givenThirtyTwoByteSecret_whenBuilt_thenAcceptedAndToStringRedacted() {
		assertThat(OK_SECRET.getBytes(StandardCharsets.UTF_8)).hasSize(32);
		JwtProperties properties = new JwtProperties(OK_SECRET, 60);
		assertThat(properties.toString()).doesNotContain(OK_SECRET).contains("60");
	}

	// Given a secret shorter than 32 bytes
	// When JwtProperties is built
	// Then it is rejected and the error text does not contain the secret
	@Test
	void reqFuncAuth1_givenShortSecret_whenBuilt_thenRejectedWithoutPrintingSecret() {
		assertThat(SHORT_SECRET.getBytes(StandardCharsets.UTF_8)).hasSize(31);
		assertThatThrownBy(() -> new JwtProperties(SHORT_SECRET, 60)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("at least 32 bytes").hasMessageNotContaining(SHORT_SECRET);
	}

	// Given multi-byte secrets
	// When JwtProperties is built
	// Then the UTF-8 byte length decides: 16 two-byte characters (32 bytes) pass, 15 (30 bytes) fail
	@Test
	void reqFuncAuth1_givenMultiByteSecret_whenBuilt_thenByteLengthDecides() {
		String twoByte = "é";
		assertThat(new JwtProperties(twoByte.repeat(16), 60).expiryMinutes()).isEqualTo(60);
		assertThatThrownBy(() -> new JwtProperties(twoByte.repeat(15), 60)).isInstanceOf(IllegalStateException.class);
	}

	// Given a null, empty or blank secret
	// When JwtProperties is built
	// Then it is rejected
	@Test
	void reqFuncAuth1_givenMissingOrBlankSecret_whenBuilt_thenRejected() {
		assertThatThrownBy(() -> new JwtProperties(null, 60)).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> new JwtProperties("", 60)).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> new JwtProperties(" ".repeat(40), 60)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("must be set");
	}

	// Given a zero or negative expiry
	// When JwtProperties is built
	// Then it is rejected (TBD-06: the value itself stays a placeholder, but it must be positive)
	@Test
	void reqFuncAuth1_givenNonPositiveExpiry_whenBuilt_thenRejected() {
		assertThatThrownBy(() -> new JwtProperties(OK_SECRET, 0)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("positive").hasMessageNotContaining(OK_SECRET);
		assertThatThrownBy(() -> new JwtProperties(OK_SECRET, -5)).isInstanceOf(IllegalStateException.class);
	}

	// Given the real Spring binding with a too-short secret
	// When the context starts
	// Then startup fails, and neither the exception chain nor Boot's failure analysis prints the secret
	@Test
	void reqFuncAuth1_givenShortSecretInSpringBinding_whenContextStarts_thenFailsWithoutPrintingSecret() {
		new ApplicationContextRunner().withUserConfiguration(AuthConfig.class)
				.withPropertyValues("lactoledger.jwt.secret=" + SHORT_SECRET, "lactoledger.jwt.expiry-minutes=60")
				.run(context -> {
					Throwable failure = context.getStartupFailure();
					assertThat(failure).isNotNull();
					StringBuilder text = new StringBuilder();
					for (Throwable t = failure; t != null; t = t.getCause()) {
						text.append(t).append('\n');
					}
					// Run every FailureAnalyzer Boot registers, as SpringApplication does when startup fails.
					for (FailureAnalyzer analyzer : SpringFactoriesLoader.forDefaultResourceLocation()
							.load(FailureAnalyzer.class, SpringFactoriesLoader.FailureHandler.handleMessage((name, e) -> { }))) {
						FailureAnalysis analysis = analyzer.analyze(failure);
						if (analysis != null) {
							text.append(analysis.getDescription()).append(analysis.getAction());
						}
					}
					assertThat(text.toString()).contains("at least 32 bytes").doesNotContain(SHORT_SECRET);
				});
	}
}
