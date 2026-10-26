package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import lk.lactoledger.common.GlobalExceptionHandler;
import lk.lactoledger.common.SecurityConfig;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Request shape and error mapping of the login routes, with a mocked AuthService (no database). */
@WebMvcTest(AuthController.class)
@Import({ SecurityConfig.class, AuthConfig.class, GlobalExceptionHandler.class })
@TestPropertySource(properties = { "lactoledger.cors.allowed-origins=http://localhost:5173",
		"lactoledger.jwt.secret=fake-auth-controller-test-secret-32-bytes!", "lactoledger.jwt.expiry-minutes=60",
		"lactoledger.bank-account.encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
		"lactoledger.pii.encryption-key=MDEyMzQ1Njc4OUFCQ0RFRkdISUpLTE1OT1BRUlNUVVY=",
		"lactoledger.pii.blind-index-key=VlVUU1JRUE9OTUxLSklIR0ZFRENCQTk4NzY1NDMyMTA=" })
class AuthControllerValidationTest {

	private static final String INVALID_REQUEST = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\","
			+ "\"meta\":null}";
	private static final LoginResponse OK = new LoginResponse("t", "Bearer", "2026-10-06T10:00:00Z",
			"COLLECTION_CENTER_STAFF");

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JwtTokenProvider tokens;
	@MockitoBean
	private AuthService service;

	private static String staffBody(String username, String password) {
		return "{\"username\":" + quote(username) + ",\"password\":" + quote(password) + "}";
	}

	private static String quote(String value) {
		return value == null ? "null" : "\"" + value + "\"";
	}

	private static MockHttpServletRequestBuilder login(String path, String json) {
		return post(path).contentType("application/json").content(json);
	}

	private String body(MockHttpServletRequestBuilder request, int expected) throws Exception {
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	// Given invalid staff login bodies
	// When posted
	// Then each is the exact generic 400 and the input is never echoed (ADR-0004, F2)
	@Test
	void reqFuncAuth1_givenInvalidStaffBodies_whenPosted_then400GenericAndNoEcho() throws Exception {
		String[][] cases = { { "x".repeat(51), "pw" }, { "a b", "pw" }, { "", "pw" }, { null, "pw" },
				{ "sam", "" }, { "sam", "   " }, { "sam", null }, { "sam", "p".repeat(73) },
				{ "sam", "€".repeat(25) } };
		for (String[] c : cases) {
			String response = body(login("/api/v1/auth/staff/login", staffBody(c[0], c[1])), 400);
			assertThat(response).isEqualTo(INVALID_REQUEST);
		}
		assertThat(body(login("/api/v1/auth/aggregator/login", staffBody("a b", "pw")), 400)).isEqualTo(INVALID_REQUEST);
	}

	// Given invalid portal login bodies
	// When posted
	// Then each is the exact generic 400
	@Test
	void reqFuncAuth2_givenInvalidPortalBodies_whenPosted_then400Generic() throws Exception {
		for (String mobile : new String[] { "1".repeat(21), "07 11", "", "\t" }) {
			String json = "{\"mobileNumber\":" + quote(mobile) + ",\"password\":\"pw\"}";
			assertThat(body(login("/api/v1/auth/portal/login", json), 400)).isEqualTo(INVALID_REQUEST);
		}
		assertThat(body(login("/api/v1/auth/portal/login", "{\"password\":\"pw\"}"), 400)).isEqualTo(INVALID_REQUEST);
	}

	// Given boundary-valid bodies: 50-char username, 72-byte password in ASCII and in multi-byte characters
	// When posted
	// Then they reach the service and return 200 with the exact envelope
	@Test
	void reqFuncAuth1_givenBoundaryValidBodies_whenPosted_thenServiceCalledAndExactEnvelope() throws Exception {
		when(service.authenticateStaff(anyString(), anyString())).thenReturn(OK);
		String expected = "{\"success\":true,\"data\":{\"token\":\"t\",\"tokenType\":\"Bearer\","
				+ "\"expiresAt\":\"2026-10-06T10:00:00Z\",\"role\":\"COLLECTION_CENTER_STAFF\"},\"error\":null,"
				+ "\"meta\":null}";
		assertThat(body(login("/api/v1/auth/staff/login", staffBody("u".repeat(50), "p".repeat(72))), 200))
				.isEqualTo(expected);
		assertThat(body(login("/api/v1/auth/staff/login", staffBody("sam", "€".repeat(24))), 200))
				.isEqualTo(expected);
	}

	// Given a failed login
	// When the service throws InvalidCredentialsException
	// Then 401 with the family's exact message, never the token message (ADR-0004, F4, F5)
	@Test
	void reqFuncAuth1_givenFailedLogin_whenServiceRejects_then401WithCredentialsMessage() throws Exception {
		when(service.authenticateStaff(anyString(), anyString())).thenThrow(InvalidCredentialsException.forUsername());
		when(service.authenticateFarmerPortal(anyString(), anyString()))
				.thenThrow(InvalidCredentialsException.forMobileNumber());
		assertThat(body(login("/api/v1/auth/staff/login", staffBody("sam", "pw")), 401)).isEqualTo(
				"{\"success\":false,\"data\":null,\"error\":\"Invalid username or password\",\"meta\":null}");
		assertThat(body(login("/api/v1/auth/portal/login", "{\"mobileNumber\":\"0711\",\"password\":\"pw\"}"), 401))
				.isEqualTo("{\"success\":false,\"data\":null,\"error\":\"Invalid mobile number or password\","
						+ "\"meta\":null}");
	}

	// Given a stale or garbage Authorization header
	// When a login is posted
	// Then the login is not blocked
	@Test
	void reqNfSec33_givenGarbageAuthorizationHeader_whenLoginPosted_thenNotBlocked() throws Exception {
		when(service.authenticateStaff(anyString(), anyString())).thenReturn(OK);
		body(login("/api/v1/auth/staff/login", staffBody("sam", "pw")).header("Authorization", "Bearer garbage"), 200);
		body(login("/api/v1/auth/staff/login", staffBody("sam", "pw")).header("Authorization", "Basic !!"), 200);
	}

	// Given the login route
	// When the content type is wrong, the JSON is malformed, or the method is GET
	// Then 415, 400, and 401 anonymous / 405 authenticated, all in the generic envelope
	@Test
	void reqNfRely53_givenWrongContentTypeMalformedJsonOrGet_whenLogin_thenGenericEnvelopes() throws Exception {
		assertThat(body(post("/api/v1/auth/staff/login").contentType("text/plain").content("x"), 415)).isEqualTo(
				"{\"success\":false,\"data\":null,\"error\":\"Unsupported media type\",\"meta\":null}");
		assertThat(body(login("/api/v1/auth/staff/login", "{not json"), 400)).isEqualTo(INVALID_REQUEST);
		body(get("/api/v1/auth/staff/login"), 401);
		String token = tokens.issue(new AuthenticatedPrincipal("s1", Role.COLLECTION_CENTER_STAFF, "c1", null));
		assertThat(body(get("/api/v1/auth/staff/login").header("Authorization", "Bearer " + token), 405)).isEqualTo(
				"{\"success\":false,\"data\":null,\"error\":\"Method not allowed\",\"meta\":null}");
	}
}
