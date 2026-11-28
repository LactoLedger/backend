package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import lk.lactoledger.auth.AuthConfig;
import lk.lactoledger.auth.AuthController;
import lk.lactoledger.auth.AuthService;
import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.JwtTokenProvider;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.GlobalExceptionHandler;
import lk.lactoledger.common.HealthController;
import lk.lactoledger.common.SecurityConfig;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * REQ-NF-SEC-3.5 and the CORS Policy row of SRS §4.3.1 through the real filter chain, and the transport headers of
 * ADR-0015 D22, D23. "Counter == 0" and "no interaction with AuthService" prove no controller or service ran for a
 * rejected Origin. Two origins are listed, so both are shown to work.
 * Traceability (SRS Appendix F): TC-SEC-05, REQ-FUNC-PDPA.5, REQ-NF-SEC-3.2 (application side only, see D24).
 */
@WebMvcTest({ ProbeController.class, HealthController.class, AuthController.class })
@Import({ SecurityConfig.class, AuthConfig.class, GlobalExceptionHandler.class, ProbeCounter.class,
		ProbeService.class })
@TestPropertySource(properties = {
		"lactoledger.cors.allowed-origins=http://localhost:5173, https://portal.example.test",
		"lactoledger.jwt.secret=" + JwtTestTokens.SECRET, "lactoledger.jwt.expiry-minutes=60",
		"lactoledger.security.hsts-max-age-seconds=7200",
		"lactoledger.bank-account.encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
		"lactoledger.pii.encryption-key=MDEyMzQ1Njc4OUFCQ0RFRkdISUpLTE1OT1BRUlNUVVY=",
		"lactoledger.pii.blind-index-key=VlVUU1JRUE9OTUxLSklIR0ZFRENCQTk4NzY1NDMyMTA=" })
class CorsAndSecurityHeadersTest {

	private static final String LISTED = "http://localhost:5173";
	private static final String SECOND_LISTED = "https://portal.example.test";
	private static final String UNLISTED = "https://evil.example.test";
	private static final String CORS_REJECTION_BODY = "Invalid CORS request";
	private static final AuthenticatedPrincipal STAFF = new AuthenticatedPrincipal("staff-1",
			Role.COLLECTION_CENTER_STAFF, "center-1", null);

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private ProbeCounter counter;
	@Autowired
	private JwtTokenProvider provider;
	@MockitoBean
	private AuthService authService;

	@BeforeEach
	void reset() {
		counter.reset();
	}

	private MockHttpServletRequestBuilder protectedRoute() {
		return get("/api/v1/test-probe/staff").header("Authorization", "Bearer " + provider.issue(STAFF));
	}

	private static MockHttpServletRequestBuilder login() {
		return post("/api/v1/auth/staff/login").contentType("application/json")
				.content("{\"username\":\"sam\",\"password\":\"fake-pass\"}");
	}

	private MvcResult run(MockHttpServletRequestBuilder request, int expected) throws Exception {
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn();
	}

	// ---- CORS ---------------------------------------------------------------------------------------------

	// Given an Origin that is not listed and a VALID token
	// When a protected route is requested
	// Then 403 before any controller runs, no Access-Control-Allow-Origin, and the body is Spring's own text
	//      (D22: not the standard envelope; the SRS asks for the 403 only)
	@Test
	void reqNfSec35_givenUnlistedOriginAndValidToken_whenProtectedRoute_then403BeforeController() throws Exception {
		MvcResult result = run(protectedRoute().header("Origin", UNLISTED), 403);

		assertThat(result.getResponse().getHeader("Access-Control-Allow-Origin")).isNull();
		assertThat(result.getResponse().getContentAsString()).isEqualTo(CORS_REJECTION_BODY);
		assertThat(counter.hits()).as("controller or service ran").isZero();
	}

	// Given an Origin that is not listed
	// When the public login route is posted
	// Then 403, no AuthService call, no Access-Control-Allow-Origin
	@Test
	void reqNfSec35_givenUnlistedOrigin_whenLoginPosted_then403AndAuthServiceNotCalled() throws Exception {
		MvcResult result = run(login().header("Origin", UNLISTED), 403);

		assertThat(result.getResponse().getHeader("Access-Control-Allow-Origin")).isNull();
		assertThat(result.getResponse().getContentAsString()).isEqualTo(CORS_REJECTION_BODY);
		verifyNoInteractions(authService);
	}

	// Given an Origin that is not listed
	// When a preflight is sent for a protected route and for login
	// Then 403, no Access-Control-Allow-Origin, no Access-Control-Allow-Methods, nothing reached
	@Test
	void reqNfSec35_givenUnlistedOrigin_whenPreflight_then403WithoutCorsHeaders() throws Exception {
		for (String path : new String[] { "/api/v1/test-probe/staff", "/api/v1/auth/staff/login" }) {
			MvcResult result = run(options(path).header("Origin", UNLISTED)
					.header("Access-Control-Request-Method", "POST")
					.header("Access-Control-Request-Headers", "Authorization"), 403);

			assertThat(result.getResponse().getHeader("Access-Control-Allow-Origin")).as(path).isNull();
			assertThat(result.getResponse().getHeader("Access-Control-Allow-Methods")).as(path).isNull();
		}
		assertThat(counter.hits()).isZero();
		verifyNoInteractions(authService);
	}

	// Given either listed Origin
	// When a protected route is requested with a valid token
	// Then 200 with Access-Control-Allow-Origin equal to that Origin (not a wildcard) and no credentials header
	@Test
	void reqNfSec35_givenListedOrigins_whenProtectedRoute_thenPassesWithMatchingHeader() throws Exception {
		for (String origin : new String[] { LISTED, SECOND_LISTED }) {
			MvcResult result = run(protectedRoute().header("Origin", origin), 200);

			assertThat(result.getResponse().getHeader("Access-Control-Allow-Origin")).isEqualTo(origin);
			assertThat(result.getResponse().getHeader("Access-Control-Allow-Credentials")).isNull();
		}
		assertThat(counter.hits()).isEqualTo(2);
	}

	// Given a listed Origin
	// When a preflight is sent
	// Then it is answered by the CORS layer with the matching Origin header and the allowed methods, no controller
	@Test
	void reqNfSec35_givenListedOrigin_whenPreflight_thenAnsweredByCorsLayer() throws Exception {
		MvcResult result = run(options("/api/v1/test-probe/staff").header("Origin", SECOND_LISTED)
				.header("Access-Control-Request-Method", "GET")
				.header("Access-Control-Request-Headers", "Authorization"), 200);

		assertThat(result.getResponse().getHeader("Access-Control-Allow-Origin")).isEqualTo(SECOND_LISTED);
		assertThat(result.getResponse().getHeader("Access-Control-Allow-Methods")).contains("GET");
		assertThat(counter.hits()).isZero();
	}

	// Given a listed Origin
	// When the browser preflights POST /api/v1/intakes with the headers the offline queue sends
	// Then 200, and Idempotency-Key and X-Recorded-At are allowed (queued Intakes must sync)
	@Test
	void reqNfSec35_givenListedOrigin_whenIntakePreflightWithQueueHeaders_thenHeadersAllowed() throws Exception {
		MvcResult result = run(options("/api/v1/intakes").header("Origin", LISTED)
				.header("Access-Control-Request-Method", "POST")
				.header("Access-Control-Request-Headers", "Authorization, Content-Type, Idempotency-Key, X-Recorded-At"),
				200);

		assertThat(result.getResponse().getHeader("Access-Control-Allow-Headers")).contains("Idempotency-Key")
				.contains("X-Recorded-At");
		assertThat(counter.hits()).isZero();
	}

	// Given a request with no Origin header (a server-to-server call or a same-origin request)
	// When a protected route is requested
	// Then CORS does not block it and adds no Access-Control-Allow-Origin
	@Test
	void reqNfSec35_givenNoOriginHeader_whenProtectedRoute_thenNotBlockedByCors() throws Exception {
		MvcResult result = run(protectedRoute(), 200);

		assertThat(result.getResponse().getHeader("Access-Control-Allow-Origin")).isNull();
		assertThat(counter.hits()).isEqualTo(1);
	}

	// ---- transport headers (ADR-0015 D23) -----------------------------------------------------------------

	private static void assertTransportHeaders(MvcResult result) {
		var response = result.getResponse();
		assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
		assertThat(response.getHeader("X-Frame-Options")).isEqualTo("DENY");
		assertThat(response.getHeader("Cache-Control")).contains("no-store");
		assertThat(response.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
		assertThat(response.getHeader("Content-Security-Policy")).isEqualTo("default-src 'none'; frame-ancestors 'none'");
		assertThat(response.getHeader("Strict-Transport-Security")).isEqualTo("max-age=7200");
		assertThat(response.getHeaders("Strict-Transport-Security")).hasSize(1);
		assertThat(response.getHeader("X-Powered-By")).isNull();
	}

	// Given a plain-HTTP request (as the application sees it behind Nginx) with a valid token
	// When a protected route answers 200
	// Then each header is present exactly as D23 says; HSTS is sent although the request is not secure, with the
	//      configured max-age, no includeSubDomains and no preload
	@Test
	void reqFuncPdpa5_givenProtectedRoute_whenAnswered_thenTransportHeadersPresent() throws Exception {
		assertTransportHeaders(run(protectedRoute(), 200));
	}

	// Given error responses: 401 (no token), 403 (wrong role), 405 (wrong method)
	// When they are produced
	// Then the same headers are present
	@Test
	void reqFuncPdpa5_givenErrorResponses_whenProduced_thenTransportHeadersPresent() throws Exception {
		assertTransportHeaders(run(get("/api/v1/test-probe/staff"), 401));
		assertTransportHeaders(run(get("/api/v1/test-probe/aggregator")
				.header("Authorization", "Bearer " + provider.issue(STAFF)), 403));
		assertTransportHeaders(run(post("/api/v1/test-probe/staff")
				.header("Authorization", "Bearer " + provider.issue(STAFF)), 405));
	}

	// Given a rejected CORS request
	// When it is answered
	// Then the transport headers are present there too
	@Test
	void reqFuncPdpa5_givenCorsRejection_whenAnswered_thenTransportHeadersPresent() throws Exception {
		assertTransportHeaders(run(protectedRoute().header("Origin", UNLISTED), 403));
	}

	// Given a public route
	// When the health route is called with X-Forwarded headers claiming HTTPS
	// Then the answer is the same: the application does not act on X-Forwarded headers (HSTS is explicit, D23)
	@Test
	void reqFuncPdpa5_givenForwardedHeaders_whenPublicRoute_thenIgnoredAndHeadersUnchanged() throws Exception {
		MvcResult result = run(get("/api/v1/health").header("X-Forwarded-Proto", "https")
				.header("X-Forwarded-Host", "evil.example.test"), 200);

		assertTransportHeaders(result);
		assertThat(result.getRequest().isSecure()).isFalse();
		assertThat(result.getRequest().getServerName()).isEqualTo("localhost");
	}
}
