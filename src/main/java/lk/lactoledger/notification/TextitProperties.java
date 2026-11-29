package lk.lactoledger.notification;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * textit.biz settings (TBD-14). Fails fast at startup; the messages never contain a value.
 * ASSUMPTION: the timeout values in application.yml are not specified by the SRS.
 */
@ConfigurationProperties("lactoledger.textit")
public record TextitProperties(String apiKey, String baseUrl, int connectTimeoutMillis, int readTimeoutMillis) {

	private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");

	public TextitProperties {
		if (apiKey == null || apiKey.isBlank()) {
			throw new IllegalStateException("lactoledger.textit.api-key (TEXTIT_API_KEY) must be set");
		}
		if (!isAllowedUrl(baseUrl)) {
			throw new IllegalStateException(
					"lactoledger.textit.base-url must be an absolute https URL with a host (http only for a loopback host)");
		}
		requirePositive(connectTimeoutMillis, "connect-timeout-millis");
		requirePositive(readTimeoutMillis, "read-timeout-millis");
	}

	private static void requirePositive(int value, String property) {
		if (value <= 0) {
			throw new IllegalStateException("lactoledger.textit." + property + " must be positive");
		}
	}

	/**
	 * Constraint 4 (TLS 1.2+): the gateway URL must be https, because the Authorization header carries the API key. The
	 * one exception is a loopback host, so local wire tests can use http.
	 */
	private static boolean isAllowedUrl(String value) {
		if (value == null || value.isBlank()) {
			return false;
		}
		try {
			return isAllowed(new URI(value.strip()));
		}
		catch (URISyntaxException e) {
			return false;
		}
	}

	private static boolean isAllowed(URI uri) {
		String host = uri.getHost();
		return uri.isAbsolute() && host != null && isHttpsOrLoopbackHttp(uri.getScheme(), host);
	}

	private static boolean isHttpsOrLoopbackHttp(String scheme, String host) {
		return "https".equalsIgnoreCase(scheme)
				|| "http".equalsIgnoreCase(scheme) && LOOPBACK_HOSTS.contains(host.toLowerCase());
	}

	/** Never prints the API key. */
	@Override
	public String toString() {
		return "TextitProperties[apiKey=<redacted>, baseUrl=" + baseUrl + ", connectTimeoutMillis="
				+ connectTimeoutMillis + ", readTimeoutMillis=" + readTimeoutMillis + "]";
	}
}
