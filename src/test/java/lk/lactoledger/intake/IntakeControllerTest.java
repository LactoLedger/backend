package lk.lactoledger.intake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.auth.AuthConfig;
import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.GlobalExceptionHandler;
import lk.lactoledger.common.SecurityConfig;
import lk.lactoledger.common.security.CurrentCaller;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.farmer.FarmerNotRegisteredException;
import lk.lactoledger.pricing.IntakeValidationException;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The HTTP contract of POST /api/v1/intakes with a mocked IntakeService (SRS 4.3.4, ADR-0007 I4, I5, ADR-0019). Fake ids and
 * amounts only. Traceability (SRS Appendix F): TC-BB-PRICE-06, TC-BB-PRICE-07.
 */
@WebMvcTest(IntakeController.class)
@Import({ SecurityConfig.class, AuthConfig.class, GlobalExceptionHandler.class, CurrentCaller.class })
@TestPropertySource(properties = { "lactoledger.cors.allowed-origins=http://localhost:5173",
		"lactoledger.jwt.secret=fake-intake-controller-test-secret-32-bytes!", "lactoledger.jwt.expiry-minutes=60",
		"lactoledger.bank-account.encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
		"lactoledger.pii.encryption-key=MDEyMzQ1Njc4OUFCQ0RFRkdISUpLTE1OT1BRUlNUVVY=",
		"lactoledger.pii.blind-index-key=VlVUU1JRUE9OTUxLSklIR0ZFRENCQTk4NzY1NDMyMTA=" })
class IntakeControllerTest {

	private static final String MEASUREMENT_ERROR = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or missing intake measurement\",\"meta\":null}";
	private static final String KEY = "9b2f7c1e-4d3a-4e8b-a1c6-0f5d2e7b3a49";
	private static final String VALID = "{\"farmerId\":\"farmer-1\",\"collectionCenterId\":\"center-1\","
			+ "\"volumeLiters\":10,\"lr\":30,\"fatPercent\":4.0}";

	@Autowired
	private MockMvc mockMvc;
	@MockitoBean
	private IntakeService service;

	private static JwtAuthentication caller(Role role) {
		return switch (role) {
			case FARMER -> new JwtAuthentication(new AuthenticatedPrincipal("f1", role, null, "farmer-1"));
			case AGGREGATOR_MANAGEMENT -> new JwtAuthentication(new AuthenticatedPrincipal("a1", role, null, null));
			default -> new JwtAuthentication(new AuthenticatedPrincipal("s1", role, "center-1", null));
		};
	}

	private MvcResult send(String body, Role role, int expected) throws Exception {
		return mockMvc.perform(post("/api/v1/intakes").header("Idempotency-Key", KEY).contentType("application/json").content(body)
				.with(authentication(caller(role)))).andExpect(status().is(expected)).andReturn();
	}

	private static IntakeResponse created() {
		return new IntakeResponse("intake-1", "farmer-1", "center-1", new BigDecimal("10.00"),
				new BigDecimal("30.00"), new BigDecimal("4.00"), new BigDecimal("9.10"), new BigDecimal("9.1000"),
				new BigDecimal("1020.60"), Instant.parse("2026-10-18T04:30:15Z"));
	}

	// Given a valid request from a Collection Center Staff caller
	// When it is posted
	// Then 201 with the envelope, the ten fields, decimals as JSON numbers at column scale, and the scope from the token
	@Test
	void reqFuncPrice6_givenValidRequest_whenPosted_then201WithExactFieldsAndNumericDecimals() throws Exception {
		when(service.record(any(), any(), any())).thenReturn(new IntakeResult(created(), false));

		String json = send(VALID, Role.COLLECTION_CENTER_STAFF, 201).getResponse().getContentAsString();

		assertThat(json).contains("\"volumeLiters\":10.00", "\"lr\":30.00", "\"fatPercent\":4.00", "\"snf\":9.10",
				"\"nf\":9.1000", "\"payoutAmount\":1020.60", "\"intakeTimestamp\":\"2026-10-18T04:30:15Z\"");
		assertThat(json).doesNotContain("\"volumeLiters\":\"", "\"payoutAmount\":\"", "\"nf\":\"", "E+", "E-");
		assertThat((Boolean) JsonPath.read(json, "$.success")).isTrue();
		assertThat((Object) JsonPath.read(json, "$.error")).isNull();
		assertThat((java.util.Map<String, Object>) JsonPath.read(json, "$.data")).containsOnlyKeys("intakeId",
				"farmerId", "collectionCenterId", "volumeLiters", "lr", "fatPercent", "snf", "nf", "payoutAmount",
				"intakeTimestamp");
		ArgumentCaptor<IntakeRequest> request = ArgumentCaptor.forClass(IntakeRequest.class);
		verify(service).record(org.mockito.ArgumentMatchers.eq(new CenterScope("center-1")),
				org.mockito.ArgumentMatchers.eq(new IdempotencyKey(KEY)), request.capture());
		assertThat(request.getValue()).isEqualTo(new IntakeRequest("farmer-1", "center-1", new BigDecimal("10"),
				new BigDecimal("30"), new BigDecimal("4.0")));
	}

	// Given a body that also carries nf, snf, payoutAmount, a timestamp and unknown fields
	// When it is posted
	// Then they are ignored and never reach the service (INV-01)
	@Test
	void invariant1_givenClientSuppliedComputedFields_whenPosted_thenIgnoredAndNeverReachService() throws Exception {
		when(service.record(any(), any(), any())).thenReturn(new IntakeResult(created(), false));
		String body = "{\"farmerId\":\"farmer-1\",\"collectionCenterId\":\"center-1\",\"volumeLiters\":10,"
				+ "\"lr\":30,\"fatPercent\":4.0,\"nf\":1,\"snf\":2,\"payoutAmount\":999999,"
				+ "\"intakeTimestamp\":\"2020-01-01T00:00:00\",\"surprise\":true}";

		send(body, Role.COLLECTION_CENTER_ADMIN, 201);

		ArgumentCaptor<IntakeRequest> request = ArgumentCaptor.forClass(IntakeRequest.class);
		verify(service).record(any(), any(), request.capture());
		assertThat(request.getValue()).isEqualTo(new IntakeRequest("farmer-1", "center-1", new BigDecimal("10"),
				new BigDecimal("30"), new BigDecimal("4.0")));
		assertThat(IntakeRequest.class.getRecordComponents()).extracting("name").containsExactly("farmerId",
				"collectionCenterId", "volumeLiters", "lr", "fatPercent");
	}

	// Given a non-numeric value, a missing body, or malformed JSON
	// When it is posted
	// Then 400 with the exact measurement message in the four-field envelope, and the service is not called
	@Test
	void reqFuncPrice7_givenUnreadableBody_whenPosted_then400MeasurementMessage() throws Exception {
		String[] bodies = { VALID.replace("\"volumeLiters\":10", "\"volumeLiters\":\"abc\""),
				VALID.replace("\"lr\":30", "\"lr\":true"), "{not json", "" };
		for (String body : bodies) {
			String json = send(body, Role.COLLECTION_CENTER_STAFF, 400).getResponse().getContentAsString();
			assertThat(json).isEqualTo(MEASUREMENT_ERROR);
		}
		verifyNoInteractions(service);
	}

	// Given the service rejects the measurement, the Farmer, or the center
	// When it is posted
	// Then the status and the exact four-field body come from the global handler
	@Test
	void reqFuncPrice7_givenServiceRejects_whenPosted_thenStatusAndExactBody() throws Exception {
		when(service.record(any(), any(), any())).thenThrow(new IntakeValidationException());
		assertThat(send(VALID, Role.COLLECTION_CENTER_STAFF, 400).getResponse().getContentAsString())
				.isEqualTo(MEASUREMENT_ERROR);

		org.mockito.Mockito.reset(service);
		when(service.record(any(), any(), any())).thenThrow(new FarmerNotRegisteredException());
		assertThat(send(VALID, Role.COLLECTION_CENTER_STAFF, 404).getResponse().getContentAsString()).isEqualTo(
				"{\"success\":false,\"data\":null,\"error\":\"Farmer not found or registration incomplete\","
						+ "\"meta\":null}");

		org.mockito.Mockito.reset(service);
		when(service.record(any(), any(), any())).thenThrow(new AccessDeniedException("center"));
		assertThat(send(VALID, Role.COLLECTION_CENTER_STAFF, 403).getResponse().getContentAsString()).contains(
				"\"success\":false", "\"data\":null", "\"meta\":null");
	}

	// Given no token, a Farmer token, or an Aggregator Management token
	// When it is posted
	// Then 401 or 403 from the security layer, and the service is not called
	@Test
	void reqFuncAuth6_givenNoTokenOrWrongRole_whenPosted_then401Or403AndServiceNotCalled() throws Exception {
		mockMvc.perform(post("/api/v1/intakes").contentType("application/json").content(VALID))
				.andExpect(status().isUnauthorized());
		send(VALID, Role.FARMER, 403);
		send(VALID, Role.AGGREGATOR_MANAGEMENT, 403);
		verifyNoInteractions(service);
	}

	private static final String KEY_REQUIRED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Idempotency-Key header is required\",\"meta\":null}";
	private static final String INVALID_REQUEST = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\","
			+ "\"meta\":null}";

	private MvcResult sendWith(String keyHeader, int expected) throws Exception {
		var request = post("/api/v1/intakes").contentType("application/json").content(VALID)
				.with(authentication(caller(Role.COLLECTION_CENTER_STAFF)));
		return mockMvc.perform(keyHeader == null ? request : request.header("Idempotency-Key", keyHeader))
				.andExpect(status().is(expected)).andReturn();
	}

	// Given no Idempotency-Key header
	// When it is posted
	// Then 400 with the exact fixed text, and the service is not called (REQ-NF-RELY-5.2)
	@Test
	void reqNfRely52_givenMissingKey_whenPosted_then400KeyRequiredAndServiceNotCalled() throws Exception {
		assertThat(sendWith(null, 400).getResponse().getContentAsString()).isEqualTo(KEY_REQUIRED);
		verifyNoInteractions(service);
	}

	// Given an Idempotency-Key that is blank, not a UUID, too long, or has a stray character
	// When it is posted
	// Then 400 "Invalid request" (the value is never echoed), and the service is not called
	@Test
	void reqNfRely52_givenMalformedKey_whenPosted_then400InvalidRequestAndServiceNotCalled() throws Exception {
		String[] malformed = { "", " ", "key-1", "9b2f7c1e4d3a4e8ba1c60f5d2e7b3a49", KEY + "0", KEY.substring(1),
				"9b2f7c1e-4d3a-4e8b-a1c6-0f5d2e7b3a4g", " " + KEY, KEY + " " };
		for (String key : malformed) {
			assertThat(sendWith(key, 400).getResponse().getContentAsString()).as("[" + key + "]")
					.isEqualTo(INVALID_REQUEST);
		}
		verifyNoInteractions(service);
	}

	// Given a valid key in capital letters
	// When it is posted
	// Then the service gets the lower-case key, so one key is one key
	@Test
	void reqNfRely52_givenUpperCaseKey_whenPosted_thenServiceGetsLowerCaseKey() throws Exception {
		when(service.record(any(), any(), any())).thenReturn(new IntakeResult(created(), false));

		sendWith(KEY.toUpperCase(), 201);

		verify(service).record(any(), org.mockito.ArgumentMatchers.eq(new IdempotencyKey(KEY)), any());
	}

	// Given the service says the Intake is a replay
	// When it is posted
	// Then 200 (not 201) with the original record in the same envelope and fields
	@Test
	void reqNfRely52_givenReplay_whenPosted_then200WithOriginalRecord() throws Exception {
		when(service.record(any(), any(), any())).thenReturn(new IntakeResult(created(), true));

		String json = sendWith(KEY, 200).getResponse().getContentAsString();

		assertThat((Boolean) JsonPath.read(json, "$.success")).isTrue();
		assertThat((String) JsonPath.read(json, "$.data.intakeId")).isEqualTo("intake-1");
		assertThat(json).contains("\"payoutAmount\":1020.60", "\"intakeTimestamp\":\"2026-10-18T04:30:15Z\"");
	}

	// Given the service says the key was used with a different request
	// When it is posted
	// Then 409 with the exact fixed text in the four-field envelope
	@Test
	void reqNfRely52_givenKeyConflict_whenPosted_then409ExactBody() throws Exception {
		when(service.record(any(), any(), any())).thenThrow(new IdempotencyKeyConflictException());

		assertThat(sendWith(KEY, 409).getResponse().getContentAsString()).isEqualTo("{\"success\":false,"
				+ "\"data\":null,\"error\":\"Idempotency-Key was already used with a different request\","
				+ "\"meta\":null}");
	}

	// Given an X-Recorded-At header (TBD-25 is open)
	// When it is posted
	// Then it causes no error and no effect: it is still ignored
	@Test
	void reqNfRely52_givenRecordedAtHeader_whenPosted_thenStillIgnoredWithoutError() throws Exception {
		when(service.record(any(), any(), any())).thenReturn(new IntakeResult(created(), false));

		mockMvc.perform(post("/api/v1/intakes").contentType("application/json").content(VALID)
				.header("Idempotency-Key", KEY).header("X-Recorded-At", "2020-01-01T00:00:00Z")
				.with(authentication(caller(Role.COLLECTION_CENTER_STAFF)))).andExpect(status().isCreated());
	}
}
