package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import com.nimbusds.jose.JWSAlgorithm;

import lk.lactoledger.auth.AuthConfig;
import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.JwtProperties;
import lk.lactoledger.auth.JwtTokenProvider;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.GlobalExceptionHandler;
import lk.lactoledger.common.HealthController;
import lk.lactoledger.common.SecurityConfig;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import jakarta.servlet.Filter;

/**
 * REQ-FUNC-AUTH.5, REQ-FUNC-AUTH.6, REQ-NF-SEC-3.3, REQ-NF-RELY-5.3 through the real filter chain.
 * "Counter == 0" on every rejection proves no business logic ran first.
 */
@WebMvcTest({ ProbeController.class, HealthController.class })
@Import({ SecurityConfig.class, AuthConfig.class, GlobalExceptionHandler.class, ProbeCounter.class,
		ProbeService.class })
@TestPropertySource(properties = { "lactoledger.cors.allowed-origins=http://localhost:5173",
		"lactoledger.jwt.secret=" + JwtTestTokens.SECRET, "lactoledger.jwt.expiry-minutes=60",
		"lactoledger.bank-account.encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
		"lactoledger.pii.encryption-key=MDEyMzQ1Njc4OUFCQ0RFRkdISUpLTE1OT1BRUlNUVVY=",
		"lactoledger.pii.blind-index-key=VlVUU1JRUE9OTUxLSklIR0ZFRENCQTk4NzY1NDMyMTA=" })
@ExtendWith(OutputCaptureExtension.class)
class JwtAuthenticationSecurityTest {

	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String SERVER_ERROR = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"An unexpected error occurred\",\"meta\":null}";

	private static final AuthenticatedPrincipal STAFF = new AuthenticatedPrincipal("staff-1",
			Role.COLLECTION_CENTER_STAFF, "center-1", null);
	private static final AuthenticatedPrincipal ADMIN = new AuthenticatedPrincipal("staff-2",
			Role.COLLECTION_CENTER_ADMIN, "center-1", null);
	private static final AuthenticatedPrincipal FARMER = new AuthenticatedPrincipal("farmer-1", Role.FARMER, null,
			"farmer-1");
	private static final AuthenticatedPrincipal AGGREGATOR = new AuthenticatedPrincipal("official-1",
			Role.AGGREGATOR_MANAGEMENT, null, null);

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private ProbeCounter counter;
	@Autowired
	private ApplicationContext context;
	@MockitoSpyBean
	private JwtTokenProvider provider;

	@BeforeEach
	void reset() {
		counter.reset();
		clearInvocations(provider);
	}

	// ---- helpers ------------------------------------------------------------------------------------------

	private String token(AuthenticatedPrincipal principal) {
		return provider.issue(principal);
	}

	private static MockHttpServletRequestBuilder bearer(String path, String token) {
		return get(path).header("Authorization", "Bearer " + token);
	}

	private String body(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
		MvcResult result = mockMvc.perform(request).andExpect(status().is(expectedStatus)).andReturn();
		return result.getResponse().getContentAsString();
	}

	private void assertUnauthorized(MockHttpServletRequestBuilder request) throws Exception {
		assertThat(body(request, 401)).isEqualTo(UNAUTHORIZED);
		assertThat(counter.hits()).as("business logic ran").isZero();
		assertThat(SecurityContextHolder.getContext().getAuthentication()).as("leftover authentication").isNull();
	}

	// ---- AUTH.5: header parsing (ADR-0003, E2/E3) ---------------------------------------------------------

	// Given no Authorization header
	// When a protected path is requested
	// Then the chain's authenticated() rule returns the exact 401 body, with no handler run
	@Test
	void reqFuncAuth5_givenMissingHeader_whenProtectedPathRequested_then401ExactBody() throws Exception {
		assertUnauthorized(get("/api/v1/test-probe/staff"));
	}

	// Given malformed Authorization headers
	// When a protected path is requested
	// Then each gives the exact 401 body: wrong scheme, scheme alone, double space, empty token, two headers
	@Test
	void reqFuncAuth5_givenMalformedHeaders_whenProtectedPathRequested_then401ExactBody() throws Exception {
		String valid = token(STAFF);
		for (String header : List.of("Basic abc", "Bearer", "Bearer ", "Bearer  " + valid, "Bearer " + valid + " x",
				"bearer", valid, "Token " + valid)) {
			assertUnauthorized(get("/api/v1/test-probe/staff").header("Authorization", header));
		}
		assertUnauthorized(get("/api/v1/test-probe/staff").header("Authorization", "Bearer " + valid, "Bearer " + valid));
		assertUnauthorized(get("/api/v1/test-probe/staff").header("Authorization", "")
				.header("Authorization", "Bearer " + valid));
	}

	// Given a lower-case scheme
	// When a valid token is presented
	// Then it is accepted (the scheme is case-insensitive)
	@Test
	void reqFuncAuth5_givenLowerCaseScheme_whenValidToken_then200() throws Exception {
		assertThat(body(get("/api/v1/test-probe/staff").header("Authorization", "bEaReR " + token(STAFF)), 200))
				.contains("\"role\":\"COLLECTION_CENTER_STAFF\"");
	}

	// ---- AUTH.5: invalid tokens ---------------------------------------------------------------------------

	// Given a token that expired an hour ago
	// When a protected path is requested
	// Then the exact 401 body, with no handler run
	@Test
	void reqFuncAuth5_givenExpiredToken_whenProtectedPathRequested_then401ExactBody() throws Exception {
		Clock past = Clock.fixed(Instant.now().minus(Duration.ofHours(3)), ZoneOffset.UTC);
		JwtTokenProvider old = new JwtTokenProvider(new JwtProperties(JwtTestTokens.SECRET, 60), past);
		assertUnauthorized(bearer("/api/v1/test-probe/staff", old.issue(STAFF)));
	}

	// Given forged or damaged tokens
	// When a protected path is requested
	// Then each gives the exact 401 body: tampered payload, tampered signature, other key, alg=none, HS384
	@Test
	void reqFuncAuth5_givenForgedTokens_whenProtectedPathRequested_then401ExactBody() throws Exception {
		Map<String, Object> staff = Map.of("role", "COLLECTION_CENTER_STAFF", "collectionCenterId", "c1");
		String valid = JwtTestTokens.hs256(staff);
		assertUnauthorized(bearer("/api/v1/test-probe/aggregator", JwtTestTokens.tamperedPayload(valid)));
		assertUnauthorized(bearer("/api/v1/test-probe/staff", JwtTestTokens.tamperedSignature(valid)));
		assertUnauthorized(bearer("/api/v1/test-probe/staff", JwtTestTokens.sign(JWSAlgorithm.HS256,
				JwtTestTokens.OTHER_SECRET, JwtTestTokens.claims(staff))));
		assertUnauthorized(bearer("/api/v1/test-probe/staff", JwtTestTokens.algNone(staff)));
		assertUnauthorized(bearer("/api/v1/test-probe/staff",
				JwtTestTokens.sign(JWSAlgorithm.HS384, JwtTestTokens.SECRET, JwtTestTokens.claims(staff))));
		assertUnauthorized(bearer("/api/v1/test-probe/staff", "garbage"));
	}

	// Given correctly signed tokens with an unknown role or an illegal role/claim combination
	// When a protected path is requested
	// Then each gives the exact 401 body (REQ-FUNC-AUTH.7: no USER or SUPERADMIN)
	@Test
	void reqFuncAuth5_givenUnknownRoleOrIllegalClaims_whenProtectedPathRequested_then401ExactBody() throws Exception {
		for (String role : List.of("USER", "SUPERADMIN")) {
			assertUnauthorized(bearer("/api/v1/test-probe/staff",
					JwtTestTokens.hs256(Map.of("role", role, "collectionCenterId", "c1"))));
		}
		assertUnauthorized(bearer("/api/v1/test-probe/staff",
				JwtTestTokens.hs256(Map.of("role", "COLLECTION_CENTER_STAFF"))));
		assertUnauthorized(bearer("/api/v1/test-probe/farmer",
				JwtTestTokens.hs256(Map.of("role", "FARMER", "farmerId", "f1", "collectionCenterId", "c1"))));
		assertUnauthorized(bearer("/api/v1/test-probe/aggregator",
				JwtTestTokens.hs256(Map.of("role", "AGGREGATOR_MANAGEMENT", "farmerId", "f1"))));
	}

	// ---- AUTH.6 mechanism ---------------------------------------------------------------------------------

	// Given a valid token for the wrong role
	// When each role-protected path is requested
	// Then the exact 403 body, with no handler run
	@Test
	void reqFuncAuth6_givenWrongRole_whenRoleProtectedPathRequested_then403ExactBody() throws Exception {
		Map<String, AuthenticatedPrincipal[]> wrongCallers = Map.of(
				"/api/v1/test-probe/farmer", new AuthenticatedPrincipal[] { STAFF, ADMIN, AGGREGATOR },
				"/api/v1/test-probe/staff", new AuthenticatedPrincipal[] { FARMER, AGGREGATOR },
				"/api/v1/test-probe/aggregator", new AuthenticatedPrincipal[] { FARMER, STAFF, ADMIN });
		for (Map.Entry<String, AuthenticatedPrincipal[]> entry : wrongCallers.entrySet()) {
			for (AuthenticatedPrincipal caller : entry.getValue()) {
				assertThat(body(bearer(entry.getKey(), token(caller)), 403)).as("%s as %s", entry.getKey(), caller.role())
						.isEqualTo(FORBIDDEN);
			}
		}
		assertThat(counter.hits()).isZero();
	}

	// Given a valid token for the right role
	// When the role-protected path is requested
	// Then 200, and the controller reads the AuthenticatedPrincipal from the security context
	@Test
	void reqFuncAuth6_givenRightRole_whenRoleProtectedPathRequested_then200WithPrincipal() throws Exception {
		assertThat(body(bearer("/api/v1/test-probe/farmer", token(FARMER)), 200)).contains("\"identityId\":\"farmer-1\"");
		assertThat(body(bearer("/api/v1/test-probe/staff", token(STAFF)), 200)).contains("\"identityId\":\"staff-1\"");
		assertThat(body(bearer("/api/v1/test-probe/staff", token(ADMIN)), 200))
				.contains("\"role\":\"COLLECTION_CENTER_ADMIN\"");
		assertThat(body(bearer("/api/v1/test-probe/aggregator", token(AGGREGATOR)), 200))
				.contains("\"role\":\"AGGREGATOR_MANAGEMENT\"");
		assertThat(counter.hits()).isEqualTo(4);
		assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
	}

	// ---- public endpoints, routing, preflight (ADR-0003, E4) ----------------------------------------------

	// Given the public health endpoint
	// When requested with no token and with a garbage token
	// Then both give 200
	@Test
	void reqNfSec33_givenPublicHealth_whenNoTokenOrGarbageToken_then200() throws Exception {
		body(get("/api/v1/health"), 200);
		body(get("/api/v1/health").header("Authorization", "Bearer garbage"), 200);
		body(get("/api/v1/health").header("Authorization", "Basic !!!"), 200);
	}

	// Given the health path but another method
	// When POST is sent anonymously
	// Then it is not public: 401
	@Test
	void reqNfSec33_givenHealthPathWithPost_whenAnonymous_then401() throws Exception {
		assertUnauthorized(post("/api/v1/health"));
	}

	// Given an unmapped path
	// When requested authenticated, and anonymously
	// Then 404 envelope for the authenticated caller, 401 envelope for the anonymous one
	@Test
	void reqNfSec33_givenUnmappedPath_whenAuthenticatedOrAnonymous_then404Or401() throws Exception {
		assertThat(body(bearer("/api/v1/nothing-here", token(STAFF)), 404)).isEqualTo(
				"{\"success\":false,\"data\":null,\"error\":\"Resource not found\",\"meta\":null}");
		assertUnauthorized(get("/api/v1/nothing-here"));
	}

	// Given a mapped path
	// When called with the wrong HTTP method by an authenticated caller
	// Then 405 envelope
	@Test
	void reqNfRely53_givenWrongHttpMethod_whenAuthenticated_then405Envelope() throws Exception {
		assertThat(body(post("/api/v1/test-probe/staff").header("Authorization", "Bearer " + token(STAFF)), 405))
				.isEqualTo("{\"success\":false,\"data\":null,\"error\":\"Method not allowed\",\"meta\":null}");
	}

	// Given a CORS preflight from the allowed origin
	// When OPTIONS is sent, even with a junk Authorization header
	// Then the filter does not reject it with 401
	@Test
	void reqNfSec33_givenCorsPreflight_whenOptionsFromAllowedOrigin_thenNotRejected() throws Exception {
		mockMvc.perform(options("/api/v1/test-probe/staff").header("Origin", "http://localhost:5173")
				.header("Access-Control-Request-Method", "GET")
				.header("Access-Control-Request-Headers", "Authorization")
				.header("Authorization", "Bearer garbage")).andExpect(status().isOk());
		assertThat(counter.hits()).isZero();
	}

	// ---- REQ-NF-RELY-5.3 / SEC-3.3: generic 500, no leaks -------------------------------------------------

	// Given a handler that throws with a database-looking message
	// When it is called with a valid token
	// Then the generic 500 envelope has no message, class or stack trace, and the log has the class name and request
	//      line but never the exception message, the token or the Authorization header (REQ-NF-SEC-3.3)
	@Test
	void reqNfRely53_givenHandlerThrows_whenCalled_then500GenericAndLogHasNoMessageOrToken(CapturedOutput output)
			throws Exception {
		String token = token(STAFF);
		String response = body(bearer("/api/v1/test-probe/boom", token), 500);
		assertThat(response).isEqualTo(SERVER_ERROR);
		assertThat(response).doesNotContain("jdbc", "secret-host", "hunter2", "Exception", "at lk.");
		assertThat(output.getAll()).contains("Unhandled exception on GET /api/v1/test-probe/boom")
				.contains("java.lang.RuntimeException").doesNotContain("hunter2", "secret-host", "jdbc:")
				.doesNotContain(token).doesNotContain("Bearer");
	}

	// Given Spring's own request-shape errors
	// When they occur for an authenticated caller
	// Then each keeps its real status with the exact generic envelope, and none writes an error log
	@Test
	void reqNfRely53_givenRequestShapeErrors_whenAuthenticated_thenRealStatusGenericEnvelopeAndNoErrorLog(
			CapturedOutput output) throws Exception {
		String auth = "Bearer " + token(STAFF);
		assertThat(body(post("/api/v1/test-probe/echo").header("Authorization", auth).contentType("text/plain")
				.content("x"), 415)).isEqualTo(envelope("Unsupported media type"));
		assertThat(body(bearer("/api/v1/test-probe/staff", token(STAFF)).accept("application/xml"), 406))
				.isEqualTo(envelope("Not acceptable"));
		assertThat(body(bearer("/api/v1/test-probe/param", token(STAFF)), 400)).isEqualTo(envelope("Invalid request"));
		assertThat(body(bearer("/api/v1/test-probe/param?n=abc", token(STAFF)), 400))
				.isEqualTo(envelope("Invalid request"));
		assertThat(body(post("/api/v1/test-probe/echo").header("Authorization", auth)
				.contentType("application/json").content("{not json"), 400)).isEqualTo(envelope("Invalid request"));
		String conflict = body(bearer("/api/v1/test-probe/status", token(STAFF)), 409);
		assertThat(conflict).isEqualTo(envelope("Invalid request")).doesNotContain("private detail");
		assertThat(output.getAll()).doesNotContain("Unhandled exception");
	}

	private static String envelope(String message) {
		return "{\"success\":false,\"data\":null,\"error\":\"" + message + "\",\"meta\":null}";
	}

	// Given a service that throws AccessDeniedException inside a handler
	// When it is called with a valid token
	// Then the exact 403 body, not a 500
	@Test
	void reqFuncAuth6_givenAccessDeniedInsideHandler_whenCalled_then403NotSwallowedInto500() throws Exception {
		assertThat(body(bearer("/api/v1/test-probe/denied", token(STAFF)), 403)).isEqualTo(FORBIDDEN);
	}

	// ---- E7: the filter runs exactly once -----------------------------------------------------------------

	// Given the application context
	// When inspecting the beans and the security filter chain
	// Then the filter is not a bean (so Boot cannot register it too) and appears once in the chain
	@Test
	void reqFuncAuth5_givenContext_whenInspectingFilters_thenJwtFilterIsNotABeanAndAppearsOnceInChain() {
		assertThat(context.getBeansOfType(JwtAuthenticationFilter.class)).isEmpty();
		assertThat(context.getBeansOfType(org.springframework.boot.web.servlet.FilterRegistrationBean.class)
				.values().stream().map(b -> (Object) b.getFilter().getClass()).toList())
				.doesNotContain(JwtAuthenticationFilter.class);
		List<Filter> filters = context.getBean(FilterChainProxy.class).getFilterChains().get(0).getFilters()
				.stream().map(f -> (Filter) f).toList();
		assertThat(filters.stream().filter(JwtAuthenticationFilter.class::isInstance)).hasSize(1);
	}

	// Given a valid token
	// When one request is made
	// Then the token is validated exactly once, and zero times when there is no header or the path is public
	@Test
	void reqFuncAuth5_givenOneRequest_whenFilterRuns_thenTokenValidatedExactlyOnce() throws Exception {
		body(bearer("/api/v1/test-probe/staff", token(STAFF)), 200);
		verify(provider, times(1)).validate(anyString());
		clearInvocations(provider);
		body(get("/api/v1/test-probe/staff"), 401);
		body(get("/api/v1/health").header("Authorization", "Bearer x"), 200);
		verify(provider, times(0)).validate(anyString());
	}
}
