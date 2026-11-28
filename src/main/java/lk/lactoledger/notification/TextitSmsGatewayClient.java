package lk.lactoledger.notification;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.json.JsonMapper;

/**
 * textit.biz REST client (TBD-14, REQ-FUNC-SMS.1 to SMS.7). One attempt per call. Logs nothing: the number, message,
 * balance and API key must stay out of logs (ADR-0007 I8). Logging is the caller's job.
 */
public class TextitSmsGatewayClient implements SmsGatewayClient, AutoCloseable {

	/** ASSUMPTION: our own limit (the SRS 4.4 figure came from the old gateway; textit documents none). */
	static final int MAX_MESSAGE_LENGTH = 621;

	/** A success body is never read for content, so a small bound is enough. */
	static final int MAX_RESPONSE_BYTES = 2048;

	static final String UNREACHABLE = "gateway unreachable";
	static final String INVALID_NUMBER = "invalid mobile number";
	static final String INVALID_MESSAGE = "invalid message";
	static final String TOO_LARGE = "gateway response too large";
	static final String STATUS_PREFIX = "gateway status ";

	private final RestClient restClient;
	private final TextitProperties properties;
	private final JsonMapper jsonMapper = JsonMapper.builder().build();
	private final ScheduledThreadPoolExecutor watchdog = newWatchdog();

	public TextitSmsGatewayClient(RestClient restClient, TextitProperties properties) {
		this.restClient = restClient;
		this.properties = properties;
	}

	/**
	 * One shared daemon thread per client that closes a stalled response at the deadline. It holds no thread while
	 * idle (the core thread times out) and is shut down with the bean.
	 */
	private static ScheduledThreadPoolExecutor newWatchdog() {
		ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, runnable -> {
			Thread thread = new Thread(runnable, "sms-deadline");
			thread.setDaemon(true);
			return thread;
		});
		executor.setKeepAliveTime(1, TimeUnit.SECONDS);
		executor.allowCoreThreadTimeOut(true);
		executor.setRemoveOnCancelPolicy(true);
		return executor;
	}

	/**
	 * The hard limit for the WHOLE call: connect + read (4.5 s with the production values, REQ-NF-PERF-1.1, ADR-0009
	 * D3). The JDK request timeout alone bounds only the wait for the response headers.
	 */
	long deadlineMillis() {
		return (long) properties.connectTimeoutMillis() + properties.readTimeoutMillis();
	}

	@Override
	public void close() {
		watchdog.shutdownNow();
	}

	@Override
	public SmsDispatchResult send(String mobileNumber, String message) {
		Optional<String> to = SmsMobileNumbers.normalize(mobileNumber);
		if (to.isEmpty()) {
			return SmsDispatchResult.failure(INVALID_NUMBER);
		}
		if (!isValidMessage(message)) {
			return SmsDispatchResult.failure(INVALID_MESSAGE);
		}
		// TBD-09: retry/backoff/dead-letter belongs to the caller (SmsDispatchPolicy); this client makes exactly one
		// attempt. Only "to" and "text" are sent: no ref and no schd.
		return post(requestBody(to.get(), message));
	}

	private static boolean isValidMessage(String message) {
		return message != null && !message.isBlank() && message.length() <= MAX_MESSAGE_LENGTH;
	}

	/**
	 * Built with Jackson, never by string concatenation. TBD-26: textit documents no unicode flag, so Sinhala and Tamil
	 * text goes out as normal UTF-8 JSON; segment counting and price for such text are unverified.
	 */
	private byte[] requestBody(String to, String message) {
		return jsonMapper.writeValueAsBytes(jsonMapper.createObjectNode().put("to", to).put("text", message));
	}

	private SmsDispatchResult post(byte[] body) {
		Deadline deadline = new Deadline();
		ScheduledFuture<?> timer = null;
		try {
			timer = watchdog.schedule(deadline::expire, deadlineMillis(), TimeUnit.MILLISECONDS);
			return restClient.post().uri(properties.baseUrl()).contentType(MediaType.APPLICATION_JSON)
					.header("Accept", "*/*").header("X-API-VERSION", "v1")
					.header("Authorization", "Basic " + properties.apiKey()).body(body).exchange((request, response) -> {
						deadline.attach(response);
						SmsDispatchResult result = toResult(response.getStatusCode().value(), response.getBody());
						return deadline.isExpired() ? SmsDispatchResult.failure(UNREACHABLE) : result;
					});
		}
		catch (RuntimeException e) {
			// Covers RestClientException (connection, timeout, I/O while reading, a stream closed at the deadline).
			// Never e.getMessage(): it can carry the URL or host details.
			return SmsDispatchResult.failure(UNREACHABLE);
		}
		finally {
			if (timer != null) {
				timer.cancel(false);
			}
		}
	}

	/** Closes the response when the deadline passes, so a read blocked on a stalled body fails. */
	private static final class Deadline {

		private final AtomicReference<ClientHttpResponse> response = new AtomicReference<>();
		private volatile boolean expired;

		void attach(ClientHttpResponse attached) {
			response.set(attached);
			if (expired) {
				attached.close();
			}
		}

		void expire() {
			expired = true;
			ClientHttpResponse attached = response.get();
			if (attached != null) {
				attached.close();
			}
		}

		boolean isExpired() {
			return expired;
		}
	}

	/**
	 * ASSUMPTION (TBD-14): success is HTTP status exactly 200, read within the deadline and the size bound. The body is
	 * not parsed. Everything else is a failure. The detail is a fixed text with the status code, never the body, so a
	 * gateway echo can never put the key or the number into a log.
	 */
	private SmsDispatchResult toResult(int status, InputStream stream) throws IOException {
		byte[] bytes = stream.readNBytes(MAX_RESPONSE_BYTES + 1);
		if (bytes.length > MAX_RESPONSE_BYTES) {
			return SmsDispatchResult.failure(TOO_LARGE);
		}
		return status == 200 ? SmsDispatchResult.success() : SmsDispatchResult.failure(STATUS_PREFIX + status);
	}
}
