package lk.lactoledger.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Notify.lk settings (SRS 4.4). Fails fast at startup; the messages never contain a value.
 * ASSUMPTION A3: the timeout values in application.yml are not specified by the SRS.
 */
@ConfigurationProperties("lactoledger.notify")
public record NotifyProperties(String userId, String apiKey, String senderId, String baseUrl, int connectTimeoutMillis,
		int readTimeoutMillis) {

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
		if (baseUrl == null || baseUrl.isBlank()) {
			throw new IllegalStateException("lactoledger.notify.base-url must be set");
		}
		if (connectTimeoutMillis <= 0) {
			throw new IllegalStateException("lactoledger.notify.connect-timeout-millis must be positive");
		}
		if (readTimeoutMillis <= 0) {
			throw new IllegalStateException("lactoledger.notify.read-timeout-millis must be positive");
		}
	}

	/** Never prints the user id, API key or sender id. */
	@Override
	public String toString() {
		return "NotifyProperties[userId=<redacted>, apiKey=<redacted>, senderId=<redacted>, baseUrl=" + baseUrl
				+ ", connectTimeoutMillis=" + connectTimeoutMillis + ", readTimeoutMillis=" + readTimeoutMillis + "]";
	}
}
