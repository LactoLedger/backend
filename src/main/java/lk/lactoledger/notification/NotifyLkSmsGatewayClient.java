package lk.lactoledger.notification;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Notify.lk REST client (SRS 4.4, REQ-FUNC-SMS.1 to SMS.7). One attempt per call. Logs nothing: the number, message,
 * balance and API key must stay out of logs (ADR-0007 I8). Logging is the caller's job.
 */
public class NotifyLkSmsGatewayClient implements SmsGatewayClient {

	/** SRS 4.4: the gateway accepts at most 621 characters. */
	static final int MAX_MESSAGE_LENGTH = 621;

	/** Success bodies are tiny and the failure detail is cut to 500 characters anyway. */
	static final int MAX_RESPONSE_BYTES = 2048;

	static final String UNREACHABLE = "gateway unreachable";
	static final String INVALID_NUMBER = "invalid mobile number";
	static final String INVALID_MESSAGE = "invalid message";

	private final RestClient restClient;
	private final NotifyProperties properties;
	private final JsonMapper jsonMapper = JsonMapper.builder().build();

	public NotifyLkSmsGatewayClient(RestClient restClient, NotifyProperties properties) {
		this.restClient = restClient;
		this.properties = properties;
	}

	@Override
	public SmsDispatchResult send(String mobileNumber, String message) {
		Optional<String> to = NotifyLkMobileNumbers.normalize(mobileNumber);
		if (to.isEmpty()) {
			return SmsDispatchResult.failure(INVALID_NUMBER);
		}
		if (message == null || message.isBlank() || message.length() > MAX_MESSAGE_LENGTH) {
			return SmsDispatchResult.failure(INVALID_MESSAGE);
		}

		// ASSUMPTION A1: SRS 4.4 allows GET or POST but does not say how POST is encoded. A form body is used so the
		// api_key never appears in a URL or an access log. "type" is sent only for non-ASCII text (A3 below).
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("user_id", properties.userId());
		form.add("api_key", properties.apiKey());
		form.add("sender_id", properties.senderId());
		form.add("to", to.get());
		form.add("message", message);
		// ASSUMPTION A3: SRS 4.4 lists type=unicode for Sinhala/Tamil. Notify.lk may count and price Unicode messages
		// per shorter segment; this is not verified (TBD-26). The 621 character limit is unchanged.
		if (!isAscii(message)) {
			form.add("type", "unicode");
		}

		// TBD-09: retry/backoff/dead-letter belongs to the caller (Stage 2 SmsDispatchPolicy); this client makes
		// exactly one attempt.
		try {
			return restClient.post().uri(properties.baseUrl()).contentType(MediaType.APPLICATION_FORM_URLENCODED)
					.body(form).exchange((request, response) -> toResult(response.getStatusCode().is2xxSuccessful(),
							response.getBody()));
		}
		catch (RuntimeException e) {
			// Covers RestClientException (connection, timeout, I/O while reading). Never e.getMessage(): it can carry
			// the URL or host details.
			return SmsDispatchResult.failure(UNREACHABLE);
		}
	}

	/** Reads at most {@value #MAX_RESPONSE_BYTES} bytes; a larger body is a failure, never a success. */
	private SmsDispatchResult toResult(boolean statusOk, InputStream stream) throws IOException {
		byte[] bytes = stream.readNBytes(MAX_RESPONSE_BYTES + 1);
		boolean tooLarge = bytes.length > MAX_RESPONSE_BYTES;
		String body = new String(bytes, 0, Math.min(bytes.length, MAX_RESPONSE_BYTES), StandardCharsets.UTF_8);
		return statusOk && !tooLarge && isSuccessBody(body) ? SmsDispatchResult.success()
				: SmsDispatchResult.failure(body);
	}

	private static boolean isAscii(String message) {
		return message.chars().allMatch(c -> c <= 0x7F);
	}

	/**
	 * TBD-14: the failure response shape and error codes are not published; this class deliberately assumes no
	 * failure schema. Only the documented success body is recognised, everything else is a failure.
	 */
	private boolean isSuccessBody(String body) {
		if (body.isBlank()) {
			return false;
		}
		try {
			JsonNode status = jsonMapper.readTree(body).path("status");
			return status.isString() && "success".equals(status.asString());
		}
		catch (JacksonException e) {
			return false;
		}
	}
}
