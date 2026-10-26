package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jwt.SignedJWT;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.db.PiiFixtures;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * The three login endpoints against a real MySQL 8.4 (Testcontainers): TC-BB-AUTH-01, TC-BB-AUTH-02, TC-BB-AUTH-04.
 * @Transactional: every test rolls back, so the shared container stays empty for the schema tests. Values are fake.
 */
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class LoginEndpointsIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String USERNAME_401 = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid username or password\",\"meta\":null}";
	private static final String MOBILE_401 = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid mobile number or password\",\"meta\":null}";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private JwtTokenProvider tokens;
	@MockitoSpyBean
	private PortalSessionRepository sessionRepository;

	private DbFixtures db;
	private String hash;

	@BeforeEach
	void setUp() {
		db = new DbFixtures(jdbcTemplate);
		hash = encoder.encode(PASSWORD);
	}

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private static String mobile() {
		return "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
	}

	private String json(String key, String identity, String password) {
		return "{\"" + key + "\":\"" + identity + "\",\"password\":\"" + password + "\"}";
	}

	private MockHttpServletRequestBuilder staffLogin(String username, String password) {
		return post("/api/v1/auth/staff/login").contentType("application/json")
				.content(json("username", username, password));
	}

	private MockHttpServletRequestBuilder aggregatorLogin(String username, String password) {
		return post("/api/v1/auth/aggregator/login").contentType("application/json")
				.content(json("username", username, password));
	}

	private MockHttpServletRequestBuilder portalLogin(String mobile, String password) {
		return post("/api/v1/auth/portal/login").contentType("application/json")
				.content(json("mobileNumber", mobile, password));
	}

	private String body(MockHttpServletRequestBuilder request, int expected) throws Exception {
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private AuthenticatedPrincipal principalOfLogin(String responseBody) {
		return tokens.validate(JsonPath.read(responseBody, "$.data.token"));
	}

	private int sessionRows(String farmerId) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM farmer_portal_session WHERE farmer_id = ?",
				Integer.class, farmerId);
	}

	// ---- AUTH.1 / TC-BB-AUTH-01 ---------------------------------------------------------------------------

	// Given STAFF and ADMIN accounts at Collection Centers X and Y
	// When each logs in with the right password
	// Then 200, the envelope has token/tokenType/expiresAt/role, and the JWT carries that account's role and center only
	@Test
	void reqFuncAuth1_tcBbAuth01_givenStaffAndAdminAtTwoCenters_whenLogin_thenTokenScopedToOwnCenter()
			throws Exception {
		String centerX = db.center();
		String centerY = db.center();
		String staffX = unique("sx-");
		String adminY = unique("ay-");
		String staffXId = db.staffWithLogin(centerX, staffX, "STAFF", hash);
		String adminYId = db.staffWithLogin(centerY, adminY, "ADMIN", hash);

		String x = body(staffLogin(staffX, PASSWORD), 200);
		String y = body(staffLogin(adminY, PASSWORD), 200);

		assertThat(principalOfLogin(x)).isEqualTo(
				new AuthenticatedPrincipal(staffXId, Role.COLLECTION_CENTER_STAFF, centerX, null));
		assertThat(principalOfLogin(y)).isEqualTo(
				new AuthenticatedPrincipal(adminYId, Role.COLLECTION_CENTER_ADMIN, centerY, null));
		assertThat((Map<String, Object>) JsonPath.read(x, "$.data")).containsOnlyKeys("token", "tokenType",
				"expiresAt", "role");
		assertThat((String) JsonPath.read(x, "$.data.tokenType")).isEqualTo("Bearer");
		assertThat((String) JsonPath.read(x, "$.data.role")).isEqualTo("COLLECTION_CENTER_STAFF");
		assertThat((String) JsonPath.read(y, "$.data.role")).isEqualTo("COLLECTION_CENTER_ADMIN");
		assertThat(Instant.parse(JsonPath.read(x, "$.data.expiresAt"))).isAfter(Instant.now());
	}

	// ---- AUTH.2 / TC-BB-AUTH-02 ---------------------------------------------------------------------------

	// Given a SMARTPHONE Farmer with a portal hash
	// When the Farmer logs in
	// Then the JWT has farmerId only, and exactly one session row holds the token's SHA-256 (not the token) with the
	//      token's expiry and that Farmer's id
	@Test
	void reqFuncAuth2_tcBbAuth02_givenSmartphoneFarmer_whenLogin_thenFarmerOnlyTokenAndOneFingerprintRow()
			throws Exception {
		String number = mobile();
		String farmerId = db.farmerWithPortal(db.center(), number, "SMARTPHONE", hash);

		String response = body(portalLogin(number, PASSWORD), 200);

		String token = JsonPath.read(response, "$.data.token");
		assertThat(principalOfLogin(response)).isEqualTo(
				new AuthenticatedPrincipal(farmerId, Role.FARMER, null, farmerId));
		List<Map<String, Object>> rows = jdbcTemplate.queryForList(
				"SELECT farmer_id, session_token, expires_at, created_at FROM farmer_portal_session");
		assertThat(rows).hasSize(1);
		Map<String, Object> row = rows.get(0);
		assertThat(row.get("farmer_id")).isEqualTo(farmerId);
		assertThat((String) row.get("session_token")).hasSize(64).isEqualTo(TokenFingerprint.sha256Hex(token))
				.isNotEqualTo(token);
		Instant exp = SignedJWT.parse(token).getJWTClaimsSet().getExpirationTime().toInstant();
		assertThat(row.get("expires_at")).isEqualTo(LocalDateTime.ofInstant(exp, ZoneOffset.UTC));
		assertThat(Instant.parse(JsonPath.read(response, "$.data.expiresAt"))).isEqualTo(exp);
		assertThat(row.get("created_at")).isNotNull();
	}

	// Given a FEATURE_PHONE Farmer whose row even holds a portal hash, and a SMARTPHONE Farmer without one
	// When each tries to log in with the hash's real password
	// Then the exact portal 401 body and zero session rows
	@Test
	void reqFuncAuth2_tcBbAuth02_givenNotEligibleFarmers_whenLogin_then401ExactBodyAndNoSession() throws Exception {
		String featureMobile = mobile();
		String featureId = db.farmerWithPortal(db.center(), featureMobile, "FEATURE_PHONE", hash);
		String noHashMobile = mobile();
		String noHashId = db.farmerWithPortal(db.center(), noHashMobile, "SMARTPHONE", null);

		assertThat(body(portalLogin(featureMobile, PASSWORD), 401)).isEqualTo(MOBILE_401);
		assertThat(body(portalLogin(noHashMobile, PASSWORD), 401)).isEqualTo(MOBILE_401);

		assertThat(sessionRows(featureId)).isZero();
		assertThat(sessionRows(noHashId)).isZero();
	}

	// Given a session insert that fails
	// When a SMARTPHONE Farmer logs in with the right password
	// Then 500 with the generic envelope, no token in the response, and no session row
	@Test
	void reqNfRely53_givenSessionInsertFails_whenPortalLogin_then500GenericAndNoToken() throws Exception {
		String number = mobile();
		String farmerId = db.farmerWithPortal(db.center(), number, "SMARTPHONE", hash);
		doThrow(new DataAccessResourceFailureException("db down: password=hunter2")).when(sessionRepository)
				.insert(anyString(), anyString(), anyString(), any());

		String response = body(portalLogin(number, PASSWORD), 500);

		assertThat(response).isEqualTo("{\"success\":false,\"data\":null,"
				+ "\"error\":\"An unexpected error occurred\",\"meta\":null}");
		assertThat(response).doesNotContain("token", "hunter2");
		assertThat(sessionRows(farmerId)).isZero();
	}

	// ---- AUTH.4 / TC-BB-AUTH-04 ---------------------------------------------------------------------------

	// Given an Aggregator Management identity and a staff account with the same password
	// When each logs in on its own route and on the other route
	// Then own routes succeed (aggregator token has neither claim), crossed routes fail with the username 401
	@Test
	void reqFuncAuth4_tcBbAuth04_givenAggregatorAndStaff_whenLoginOnOwnAndOtherRoute_thenSeparateStores()
			throws Exception {
		String aggregatorName = unique("agg-");
		String officialId = db.aggregatorOfficialWithHash(aggregatorName, hash);
		String staffName = unique("stf-");
		db.staffWithLogin(db.center(), staffName, "STAFF", hash);

		String ok = body(aggregatorLogin(aggregatorName, PASSWORD), 200);

		assertThat(principalOfLogin(ok)).isEqualTo(
				new AuthenticatedPrincipal(officialId, Role.AGGREGATOR_MANAGEMENT, null, null));
		assertThat((String) JsonPath.read(ok, "$.data.role")).isEqualTo("AGGREGATOR_MANAGEMENT");
		assertThat(body(aggregatorLogin(staffName, PASSWORD), 401)).isEqualTo(USERNAME_401);
		assertThat(body(staffLogin(aggregatorName, PASSWORD), 401)).isEqualTo(USERNAME_401);
	}

	// ---- failures look identical --------------------------------------------------------------------------

	// Given an existing staff account
	// When the username is unknown, or the password is wrong
	// Then both responses are the identical exact 401 body, and it is not the token message
	@Test
	void reqFuncAuth1_givenUnknownUsernameOrWrongPassword_whenStaffLogin_thenIdentical401() throws Exception {
		String username = unique("sy-");
		db.staffWithLogin(db.center(), username, "STAFF", hash);

		String unknown = body(staffLogin(unique("nobody-"), PASSWORD), 401);
		String wrong = body(staffLogin(username, "Wrong-Password-1"), 401);

		assertThat(unknown).isEqualTo(USERNAME_401).isEqualTo(wrong);
		assertThat(unknown).doesNotContain("authentication token");
	}

	// Given a SMARTPHONE Farmer
	// When the mobile number is unknown, or the password is wrong
	// Then both responses are the identical exact 401 body
	@Test
	void reqFuncAuth2_givenUnknownMobileOrWrongPassword_whenPortalLogin_thenIdentical401() throws Exception {
		String number = mobile();
		db.farmerWithPortal(db.center(), number, "SMARTPHONE", hash);

		assertThat(body(portalLogin(mobile(), PASSWORD), 401)).isEqualTo(MOBILE_401);
		assertThat(body(portalLogin(number, "Wrong-Password-1"), 401)).isEqualTo(MOBILE_401);
	}

	// ---- credentials are never stored or logged in plaintext ----------------------------------------------

	// Given stored accounts and a run of successful and failed logins
	// When the rows and the captured log are inspected
	// Then stored hashes are BCrypt, and no password, username, mobile number or token appears in the log
	@Test
	void reqNfSec33_givenLogins_whenInspectingRowsAndLog_thenBcryptStoredAndNothingSensitiveLogged(
			CapturedOutput output) throws Exception {
		String username = unique("log-");
		String number = mobile();
		String farmerPassword = "Farmer-Secret-77";
		db.staffWithLogin(db.center(), username, "ADMIN", hash);
		db.farmerWithPortal(db.center(), number, "SMARTPHONE", encoder.encode(farmerPassword));

		String staffToken = JsonPath.read(body(staffLogin(username, PASSWORD), 200), "$.data.token");
		String farmerToken = JsonPath.read(body(portalLogin(number, farmerPassword), 200), "$.data.token");
		body(staffLogin(username, "Wrong-Password-1"), 401);
		body(portalLogin(number, "Wrong-Password-2"), 401);

		assertThat(jdbcTemplate.queryForObject("SELECT credentials_hash FROM collection_center_staff "
				+ "WHERE username = ?", String.class, username)).startsWith("$2").doesNotContain(PASSWORD);
		assertThat(jdbcTemplate.queryForObject("SELECT portal_credentials_hash FROM farmer "
				+ "WHERE mobile_number_hash = ?", String.class, PiiFixtures.hash(number))).startsWith("$2")
				.doesNotContain(farmerPassword);
		assertThat(output.getAll()).doesNotContain(PASSWORD, farmerPassword, "Wrong-Password", username, number,
				staffToken, farmerToken, "Bearer");
	}

	// ---- tokens work through the Prompt 2 filter ----------------------------------------------------------

	// Given tokens obtained from the three logins
	// When used on the probe routes
	// Then each passes on its own role's route and gets 403 on the others
	@Test
	void reqFuncAuth6_givenLoginTokens_whenCallingProbeRoutes_thenOwnRoleOkAndOthersForbidden() throws Exception {
		String staffName = unique("pr-");
		String aggregatorName = unique("pa-");
		String number = mobile();
		db.staffWithLogin(db.center(), staffName, "STAFF", hash);
		db.aggregatorOfficialWithHash(aggregatorName, hash);
		db.farmerWithPortal(db.center(), number, "SMARTPHONE", hash);
		String staff = JsonPath.read(body(staffLogin(staffName, PASSWORD), 200), "$.data.token");
		String aggregator = JsonPath.read(body(aggregatorLogin(aggregatorName, PASSWORD), 200), "$.data.token");
		String farmer = JsonPath.read(body(portalLogin(number, PASSWORD), 200), "$.data.token");

		body(get("/api/v1/test-probe/staff").header("Authorization", "Bearer " + staff), 200);
		body(get("/api/v1/test-probe/farmer").header("Authorization", "Bearer " + staff), 403);
		body(get("/api/v1/test-probe/aggregator").header("Authorization", "Bearer " + staff), 403);
		body(get("/api/v1/test-probe/farmer").header("Authorization", "Bearer " + farmer), 200);
		body(get("/api/v1/test-probe/staff").header("Authorization", "Bearer " + farmer), 403);
		body(get("/api/v1/test-probe/aggregator").header("Authorization", "Bearer " + aggregator), 200);
		body(get("/api/v1/test-probe/farmer").header("Authorization", "Bearer " + aggregator), 403);
	}

	// Given a stale or garbage Authorization header
	// When a real login is posted
	// Then the login still succeeds
	@Test
	void reqNfSec33_givenGarbageAuthorizationHeader_whenRealLogin_thenStillSucceeds() throws Exception {
		String username = unique("gh-");
		db.staffWithLogin(db.center(), username, "STAFF", hash);
		body(staffLogin(username, PASSWORD).header("Authorization", "Bearer not.a.token"), 200);
	}
}
