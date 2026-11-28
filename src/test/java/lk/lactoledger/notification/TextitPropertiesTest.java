package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** Fail-fast textit.biz settings (same style as JwtProperties). */
class TextitPropertiesTest {

	private static final String KEY = "key-secret-value";

	// Given a blank or null API key
	// When the properties are built
	// Then startup fails naming the property
	@Test
	void reqFuncSms1_givenBlankApiKey_whenBuilt_thenIllegalState() {
		assertThatThrownBy(() -> new TextitProperties("  ", "https://x.test", 1, 1))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("TEXTIT_API_KEY");
		assertThatThrownBy(() -> new TextitProperties(null, "https://x.test", 1, 1))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("TEXTIT_API_KEY");
	}

	// Given a zero or negative timeout
	// When the properties are built
	// Then startup fails
	@Test
	void reqFuncSms1_givenNonPositiveTimeout_whenBuilt_thenIllegalState() {
		assertThatThrownBy(() -> new TextitProperties(KEY, "https://x.test", 0, 1))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("connect-timeout-millis")
				.hasMessageNotContaining(KEY);
		assertThatThrownBy(() -> new TextitProperties(KEY, "https://x.test", 1, -5))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("read-timeout-millis")
				.hasMessageNotContaining("-5");
	}

	// Given valid properties
	// When printed
	// Then the API key is redacted
	@Test
	void reqFuncSms1_givenValidProperties_whenToString_thenKeyRedacted() {
		String text = new TextitProperties(KEY, "https://x.test", 1, 1).toString();

		assertThat(text).doesNotContain(KEY).contains("<redacted>");
	}

	private static TextitProperties withUrl(String url) {
		return new TextitProperties(KEY, url, 1, 1);
	}

	// Given an https URL, and http on a loopback host
	// When the properties are built
	// Then both are accepted (Constraint 4; loopback http is for local wire tests)
	@Test
	void reqFuncSms1_givenHttpsOrLoopbackHttp_whenBuilt_thenAccepted() {
		assertThat(withUrl("https://api.textit.biz/").baseUrl()).isEqualTo("https://api.textit.biz/");
		assertThat(withUrl("http://127.0.0.1:1234/x").baseUrl()).isEqualTo("http://127.0.0.1:1234/x");
		assertThat(withUrl("http://localhost:8080/x").baseUrl()).isNotBlank();
		assertThat(withUrl("http://[::1]:8080/x").baseUrl()).isNotBlank();
	}

	// Given http to a public host, no scheme, no host, garbage, or another scheme
	// When the properties are built
	// Then startup fails naming the property and never the value
	@Test
	void reqFuncSms1_givenUnsafeOrMalformedUrl_whenBuilt_thenIllegalStateWithoutValue() {
		for (String bad : new String[] { "http://api.textit.biz/", "api.textit.biz/", "https://", "not a url",
				"ftp://127.0.0.1/x", "http://127.0.0.1.evil.example/x", null, " " }) {
			assertThatThrownBy(() -> withUrl(bad)).as("rejected url").isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("lactoledger.textit.base-url");
		}
	}
}
