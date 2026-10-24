package lk.lactoledger.notification;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Notify.lk settings (SRS 4.4). Fails fast at startup; the messages never contain a value.
 * ASSUMPTION A3: the timeout values in application.yml are not specified by the SRS.
 */
@ConfigurationProperties("lactoledger.notify")
public record NotifyProperties(String userId, String apiKey, String senderId, String baseUrl, int connectTimeoutMillis,
		int readTimeoutMillis) {

	private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");

	public NotifyProperties {
		if (userId == null || userId.isBlank()) {
			throw new IllegalStateException("lactoledger.notify.user-id (NOTIFY_LK_USER_ID) must be set");
		}
		if (apiKey == null || apiKey.isBlank()) {
			throw new IllegalStateException("lactoledger.notify.api-key (NOTIFY_LK_API_KEY) must be set");
		}
		if (senderId == null || senderId.isBlank()) {
			throw new IllegalStateException("lactoledger.notify.sender-id (NOTIFY_LK_SENDER_ID) must be set");
		}
		if (!isAllowedUrl(baseUrl)) {
			throw new IllegalStateException(
					"lactoledger.notify.base-url must be an absolute https URL with a host (http only for a loopback host)");
		}
		if (connectTimeoutMillis <= 0) {
			throw new IllegalStateException("lactoledger.notify.connect-timeout-millis must be positive");
		}
		if (readTimeoutMillis <= 0) {
			throw new IllegalStateException("lactoledger.notify.read-timeout-millis must be positive");
		}
	}

	/**
	 * Constraint 4 (TLS 1.2+): the gateway URL must be https, because the form body carries the API key. The one
	 * exception is a loopback host, so local wire tests can use http.
	 */
	private static boolean isAllowedUrl(String value) {
		if (value == null || value.isBlank()) {
			return false;
		}
		try {
			URI uri = new URI(value.strip());
			String scheme = uri.getScheme();
			String host = uri.getHost();
			return uri.isAbsolute() && host != null && ("https".equalsIgnoreCase(scheme)
					|| "http".equalsIgnoreCase(scheme) && LOOPBACK_HOSTS.contains(host.toLowerCase()));
		}
		catch (URISyntaxException e) {
			return false;
		}
	}

	/** Never prints the user id, API key or sender id. */
	@Override
	public String toString() {
		return "NotifyProperties[userId=<redacted>, apiKey=<redacted>, senderId=<redacted>, baseUrl=" + baseUrl
				+ ", connectTimeoutMillis=" + connectTimeoutMillis + ", readTimeoutMillis=" + readTimeoutMillis + "]";
	}
}
