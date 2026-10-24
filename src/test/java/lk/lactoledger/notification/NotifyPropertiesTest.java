package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** Fail-fast Notify.lk settings (SRS 4.4; same style as JwtProperties). */
class NotifyPropertiesTest {

	private static final String USER = "user-secret-value";
	private static final String KEY = "key-secret-value";
	private static final String SENDER = "sender-secret-value";

	// Given a blank user id, API key or sender id
	// When the properties are built
	// Then startup fails naming the property and never the value
	@Test
	void reqFuncSms1_givenBlankCredential_whenBuilt_thenIllegalStateWithoutValues() {
		assertThatThrownBy(() -> new NotifyProperties("  ", KEY, SENDER, "https://x.test", 1, 1))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("NOTIFY_LK_USER_ID")
				.hasMessageNotContaining(KEY).hasMessageNotContaining(SENDER);
		assertThatThrownBy(() -> new NotifyProperties(USER, "", SENDER, "https://x.test", 1, 1))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("NOTIFY_LK_API_KEY")
				.hasMessageNotContaining(USER).hasMessageNotContaining(SENDER);
		assertThatThrownBy(() -> new NotifyProperties(USER, KEY, null, "https://x.test", 1, 1))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("NOTIFY_LK_SENDER_ID")
				.hasMessageNotContaining(USER).hasMessageNotContaining(KEY);
	}

	// Given a zero or negative timeout
	// When the properties are built
	// Then startup fails
	@Test
	void reqFuncSms1_givenNonPositiveTimeout_whenBuilt_thenIllegalState() {
		assertThatThrownBy(() -> new NotifyProperties(USER, KEY, SENDER, "https://x.test", 0, 1))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("connect-timeout-millis")
				.hasMessageNotContaining(USER).hasMessageNotContaining(KEY);
		assertThatThrownBy(() -> new NotifyProperties(USER, KEY, SENDER, "https://x.test", 1, -5))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("read-timeout-millis")
				.hasMessageNotContaining("-5");
	}

	// Given valid properties
	// When printed
	// Then the user id, API key and sender id are redacted
	@Test
	void reqFuncSms1_givenValidProperties_whenToString_thenCredentialsRedacted() {
		String text = new NotifyProperties(USER, KEY, SENDER, "https://x.test", 1, 1).toString();

		assertThat(text).doesNotContain(USER).doesNotContain(KEY).doesNotContain(SENDER).contains("<redacted>");
	}

	private static NotifyProperties withUrl(String url) {
		return new NotifyProperties(USER, KEY, SENDER, url, 1, 1);
	}

	// Given an https URL, and http on a loopback host
	// When the properties are built
	// Then both are accepted (Constraint 4; loopback http is for local wire tests)
	@Test
	void reqFuncSms1_givenHttpsOrLoopbackHttp_whenBuilt_thenAccepted() {
		assertThat(withUrl("https://app.notify.lk/api/v1/send").baseUrl()).isEqualTo("https://app.notify.lk/api/v1/send");
		assertThat(withUrl("http://127.0.0.1:1234/x").baseUrl()).isEqualTo("http://127.0.0.1:1234/x");
		assertThat(withUrl("http://localhost:8080/x").baseUrl()).isNotBlank();
		assertThat(withUrl("http://[::1]:8080/x").baseUrl()).isNotBlank();
	}

	// Given http to a public host, no scheme, no host, garbage, or another scheme
	// When the properties are built
	// Then startup fails naming the property and never the value
	@Test
	void reqFuncSms1_givenUnsafeOrMalformedUrl_whenBuilt_thenIllegalStateWithoutValue() {
		for (String bad : new String[] { "http://app.notify.lk/api", "app.notify.lk/api", "https://", "not a url",
				"ftp://127.0.0.1/x", "http://127.0.0.1.evil.example/x" }) {
			assertThatThrownBy(() -> withUrl(bad)).as("rejected url").isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("lactoledger.notify.base-url").hasMessageNotContaining(bad);
		}
	}
}
