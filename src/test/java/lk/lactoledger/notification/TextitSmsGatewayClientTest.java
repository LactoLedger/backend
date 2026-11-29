package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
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
import org.springframework.web.client.RestClient;

/** The textit.biz client against a mock server (REQ-FUNC-SMS.7). Traceability (SRS Appendix F): TC-BB-SMS-07. */
class TextitSmsGatewayClientTest {

	private static final String URL = "https://textit.test/";
	private static final String KEY = "k-1-secret";

	private MockRestServiceServer server;
	private TextitSmsGatewayClient client;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder();
		server = MockRestServiceServer.bindTo(builder).build();
		client = new TextitSmsGatewayClient(builder.build(), new TextitProperties(KEY, URL, 1500, 3000));
	}

	// Given the gateway answers 200
	// When a message is sent
	// Then it is a success and the request has the exact headers and a JSON body with only "to" and "text"
	@Test
	void reqFuncSms7_given200_whenSend_thenSuccessWithExactHeadersAndJsonBody() {
		server.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
				.andExpect(header("Content-Type", "application/json")).andExpect(header("Accept", "*/*"))
				.andExpect(header("X-API-VERSION", "v1")).andExpect(header("Authorization", "Basic " + KEY))
				.andExpect(content().json("{\"to\":\"94771234567\",\"text\":\"Hello \\\"q\\\" & welcome\"}", true))
				.andExpect(jsonPath("$.ref").doesNotExist()).andExpect(jsonPath("$.schd").doesNotExist())
				.andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));

		SmsDispatchResult result = client.send("077 123-4567", "Hello \"q\" & welcome");

		assertThat(result.isSuccess()).isTrue();
		server.verify();
	}

	// Given 200 with an empty body, then 200 with a non-JSON body
	// When a message is sent
	// Then both are successes (the body is not parsed)
	@Test
	void reqFuncSms7_given200WithEmptyOrNonJsonBody_whenSend_thenSuccess() {
		server.expect(requestTo(URL)).andRespond(withSuccess());
		SmsDispatchResult empty = client.send("0771234567", "Hi");
		server.reset();
		server.expect(requestTo(URL)).andRespond(withSuccess("<html>sent</html>", MediaType.TEXT_HTML));
		SmsDispatchResult nonJson = client.send("0771234567", "Hi");

		assertThat(empty.isSuccess()).isTrue();
		assertThat(nonJson.isSuccess()).isTrue();
	}

	// Given 201 or 204 (not exactly 200)
	// When a message is sent
	// Then each is a failure (ASSUMPTION, TBD-14)
	@Test
	void reqFuncSms7_given201Or204_whenSend_thenFailure() {
		server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.CREATED).body("{}"));
		SmsDispatchResult created = client.send("0771234567", "Hi");
		server.reset();
		server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NO_CONTENT));
		SmsDispatchResult noContent = client.send("0771234567", "Hi");

		assertThat(created.isSuccess()).isFalse();
		assertThat(created.detail()).isEqualTo("gateway status 201");
		assertThat(noContent.isSuccess()).isFalse();
		assertThat(noContent.detail()).isEqualTo("gateway status 204");
	}

	// Given the gateway answers 400, 401, 402, 403, 429, 500, 502 or 503, with a body that echoes the key
	// When a message is sent
	// Then each is a failure whose detail is the fixed status text and never contains the key or the body
	@Test
	void reqFuncSms7_givenErrorStatuses_whenSend_thenFailureWithFixedDetail() {
		for (HttpStatus status : new HttpStatus[] { HttpStatus.BAD_REQUEST, HttpStatus.UNAUTHORIZED,
				HttpStatus.PAYMENT_REQUIRED, HttpStatus.FORBIDDEN, HttpStatus.TOO_MANY_REQUESTS,
				HttpStatus.INTERNAL_SERVER_ERROR, HttpStatus.BAD_GATEWAY, HttpStatus.SERVICE_UNAVAILABLE }) {
			server.reset();
			server.expect(requestTo(URL)).andRespond(withStatus(status).body("echo " + KEY));

			SmsDispatchResult result = client.send("0771234567", "Hi");

			assertThat(result.isSuccess()).isFalse();
			assertThat(result.detail()).isEqualTo("gateway status " + status.value()).doesNotContain(KEY);
		}
	}

	// Given a 200 whose body says {"status":"error"}
	// When a message is sent
	// Then it is still a success: pins the TBD-14 assumption that only the HTTP status decides and the body is not parsed
	@Test
	void reqFuncSms7_given200WithErrorStatusBody_whenSend_thenStillSuccess() {
		server.expect(requestTo(URL)).andRespond(withSuccess("{\"status\":\"error\"}", MediaType.APPLICATION_JSON));

		assertThat(client.send("0771234567", "Hi").isSuccess()).isTrue();
		server.verify();
	}

	// Given the connection fails
	// When a message is sent
	// Then the result is a failure with a fixed detail and nothing is thrown (REQ-FUNC-SMS.7)
	@Test
	void reqFuncSms7_givenConnectionFailure_whenSend_thenFailureWithFixedDetail() {
		server.expect(requestTo(URL)).andRespond(request -> {
			throw new IOException("connect to secret-host failed " + KEY);
		});

		SmsDispatchResult result = client.send("0771234567", "Hi");

		assertThat(result.isSuccess()).isFalse();
		assertThat(result.detail()).isEqualTo("gateway unreachable").doesNotContain(KEY);
	}

	// Given an invalid number, a blank or null message, or a 622 character message
	// When a message is sent
	// Then the result is a failure with a fixed detail and the server saw no request
	@Test
	void reqFuncSms7_givenInvalidInput_whenSend_thenFailureAndNoRequest() {
		assertThat(client.send("12345", "Hi").detail()).isEqualTo("invalid mobile number");
		assertThat(client.send(null, "Hi").isSuccess()).isFalse();
		assertThat(client.send("0771234567", "  ").detail()).isEqualTo("invalid message");
		assertThat(client.send("0771234567", null).isSuccess()).isFalse();
		assertThat(client.send("0771234567", "a".repeat(622)).detail()).isEqualTo("invalid message");

		server.verify();
	}

	// Given a 621 character message
	// When a message is sent
	// Then it is accepted (our own limit)
	@Test
	void reqFuncSms7_given621CharacterMessage_whenSend_thenSent() {
		server.expect(requestTo(URL)).andRespond(withSuccess());

		assertThat(client.send("0771234567", "a".repeat(621)).isSuccess()).isTrue();
		server.verify();
	}

	// Given the connect and read timeouts of the properties
	// When the deadline of the whole call is read
	// Then it is exactly connect + read (REQ-NF-PERF-1.1, ADR-0009 D3)
	@Test
	void reqNfPerf11_givenTimeouts_whenDeadlineRead_thenConnectPlusRead() {
		assertThat(client.deadlineMillis()).isEqualTo(1500 + 3000);
	}

	// Given a Sinhala message
	// When sent
	// Then it goes out as plain JSON with the text intact and no unicode flag (TBD-26)
	@Test
	void reqFuncSms4_givenSinhalaMessage_whenSend_thenTextIntactNoFlag() {
		String sinhala = "සුභ දවසක්";
		server.expect(requestTo(URL)).andExpect(jsonPath("$.text").value(sinhala))
				.andExpect(jsonPath("$.type").doesNotExist()).andRespond(withSuccess());

		assertThat(client.send("0771234567", sinhala).isSuccess()).isTrue();
		server.verify();
	}
}
