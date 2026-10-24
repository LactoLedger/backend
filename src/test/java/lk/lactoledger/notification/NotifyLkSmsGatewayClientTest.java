package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * The Notify.lk client against a mock server (SRS 4.4, REQ-FUNC-SMS.7). Traceability (SRS Appendix F): TC-BB-SMS-07.
 */
class NotifyLkSmsGatewayClientTest {

	private static final String URL = "https://notify.test/api/v1/send";
	private static final String SUCCESS_BODY = "{\"status\":\"success\",\"data\":\"Sent\"}";

	private MockRestServiceServer server;
	private NotifyLkSmsGatewayClient client;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder();
		server = MockRestServiceServer.bindTo(builder).build();
		NotifyProperties properties = new NotifyProperties("u-1", "k-1", "s-1", URL, 1500, 3000);
		client = new NotifyLkSmsGatewayClient(builder.build(), properties);
	}

	// Given the gateway answers with the documented success body
	// When a message is sent
	// Then the result is a success and the request is a form POST with the five fields and no type
	@Test
	void reqFuncSms7_givenDocumentedSuccessBody_whenSend_thenSuccessAndFormRequest() {
		MultiValueMap<String, String> expected = new LinkedMultiValueMap<>();
		expected.add("user_id", "u-1");
		expected.add("api_key", "k-1");
		expected.add("sender_id", "s-1");
		expected.add("to", "94771234567");
		expected.add("message", "Hello & welcome");
		server.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
				.andExpect(content().contentType(MediaType.APPLICATION_FORM_URLENCODED))
				.andExpect(content().formData(expected))
				.andRespond(withSuccess(SUCCESS_BODY, MediaType.APPLICATION_JSON));

		SmsDispatchResult result = client.send("077 123-4567", "Hello & welcome");

		assertThat(result.isSuccess()).isTrue();
		server.verify();
	}

	// Given a 2xx answer whose status is not "success"
	// When a message is sent
	// Then the result is a failure carrying the raw body
	@Test
	void reqFuncSms7_givenStatusError_whenSend_thenFailureWithRawBody() {
		String body = "{\"status\":\"error\",\"message\":\"bad\"}";
		server.expect(requestTo(URL)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

		SmsDispatchResult result = client.send("0771234567", "Hi");

		assertThat(result.isSuccess()).isFalse();
		assertThat(result.detail()).isEqualTo(body);
	}

	// Given the gateway answers 400 or 500 with a body
	// When a message is sent
	// Then the result is a failure and nothing is thrown
	@Test
	void reqFuncSms7_givenHttpErrorStatuses_whenSend_thenFailureWithoutException() {
		server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST).body("{\"status\":\"error\"}"));
		SmsDispatchResult bad = client.send("0771234567", "Hi");
		server.reset();
		server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body("oops"));
		SmsDispatchResult broken = client.send("0771234567", "Hi");

		assertThat(bad.isSuccess()).isFalse();
		assertThat(bad.detail()).isEqualTo("{\"status\":\"error\"}");
		assertThat(broken.isSuccess()).isFalse();
		assertThat(broken.detail()).isEqualTo("oops");
	}

	// Given the gateway answers 200 with a body that is not JSON, or with no body, or a success body with a 500
	// When a message is sent
	// Then each is a failure
	@Test
	void reqFuncSms7_givenNonJsonEmptyOrMismatchedBody_whenSend_thenFailure() {
		server.expect(requestTo(URL)).andRespond(withSuccess("<html>hi</html>", MediaType.TEXT_HTML));
		SmsDispatchResult nonJson = client.send("0771234567", "Hi");
		server.reset();
		server.expect(requestTo(URL)).andRespond(withSuccess());
		SmsDispatchResult empty = client.send("0771234567", "Hi");
		server.reset();
		server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body(SUCCESS_BODY));
		SmsDispatchResult serverError = client.send("0771234567", "Hi");

		assertThat(nonJson.isSuccess()).isFalse();
		assertThat(empty.isSuccess()).isFalse();
		assertThat(serverError.isSuccess()).isFalse();
	}

	// Given the connection fails
	// When a message is sent
	// Then the result is a failure with a fixed detail and nothing is thrown (REQ-FUNC-SMS.7)
	@Test
	void reqFuncSms7_givenConnectionFailure_whenSend_thenFailureWithFixedDetail() {
		server.expect(requestTo(URL)).andRespond(request -> {
			throw new IOException("connect to secret-host failed");
		});

		SmsDispatchResult result = client.send("0771234567", "Hi");

		assertThat(result.isSuccess()).isFalse();
		assertThat(result.detail()).isEqualTo("gateway unreachable");
	}

	// Given an invalid number, a blank or null message, or a 622 character message
	// When a message is sent
	// Then the result is a failure and the server saw no request
	@Test
	void reqFuncSms7_givenInvalidInput_whenSend_thenFailureAndNoRequest() {
		assertThat(client.send("12345", "Hi").isSuccess()).isFalse();
		assertThat(client.send(null, "Hi").isSuccess()).isFalse();
		assertThat(client.send("0771234567", "  ").isSuccess()).isFalse();
		assertThat(client.send("0771234567", null).isSuccess()).isFalse();
		assertThat(client.send("0771234567", "a".repeat(622)).isSuccess()).isFalse();

		server.verify();
	}

	// Given a 621 character message
	// When a message is sent
	// Then it is accepted (SRS 4.4 limit)
	@Test
	void reqFuncSms7_given621CharacterMessage_whenSend_thenSent() {
		server.expect(requestTo(URL)).andRespond(withSuccess(SUCCESS_BODY, MediaType.APPLICATION_JSON));

		assertThat(client.send("0771234567", "a".repeat(621)).isSuccess()).isTrue();
		server.verify();
	}

	// Given the connect and read timeouts of the properties
	// When the deadline of the whole call is read
	// Then it is exactly connect + read (REQ-NF-PERF-1.1, ADR-0009 D3: 4.5 s with the production values)
	@Test
	void reqNfPerf11_givenTimeouts_whenDeadlineRead_thenConnectPlusRead() {
		assertThat(client.deadlineMillis()).isEqualTo(1500 + 3000);
	}

	// Given a Sinhala message (escaped, so the source stays ASCII)
	// When sent
	// Then the form carries type=unicode (SRS 4.4, ASSUMPTION A3)
	@Test
	void reqFuncSms4_givenSinhalaMessage_whenSend_thenTypeUnicodeSent() {
		String sinhala = "සුභ දවසක්";
		MultiValueMap<String, String> expected = new LinkedMultiValueMap<>();
		expected.add("user_id", "u-1");
		expected.add("api_key", "k-1");
		expected.add("sender_id", "s-1");
		expected.add("to", "94771234567");
		expected.add("message", sinhala);
		expected.add("type", "unicode");
		server.expect(requestTo(URL)).andExpect(content().formData(expected))
				.andRespond(withSuccess(SUCCESS_BODY, MediaType.APPLICATION_JSON));

		assertThat(client.send("0771234567", sinhala).isSuccess()).isTrue();
		server.verify();
	}
}
