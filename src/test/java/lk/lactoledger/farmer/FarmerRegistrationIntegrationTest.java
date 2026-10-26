package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.auth.PhoneType;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.db.PiiFixtures;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Farmer registration and the consent gate on a real MySQL 8.4 (REQ-FUNC-FARMCC.1, .2, .7; REQ-FUNC-PDPA.2).
 * Tokens come from the REAL login endpoints; the Clock is a settable test clock. @Transactional: every test rolls back.
 * All values are fake. Seed: Centers X and Y; Admin and Staff at X, Admin at Y; one Portal Farmer; one Aggregator.
 * Traceability (SRS Appendix F): TC-BB-FARMCC-01, TC-BB-FARMCC-02, TC-BB-FARMCC-07.
 */
@AutoConfigureMockMvc
@Transactional
@Import(FarmerRegistrationIntegrationTest.ClockConfig.class)
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class FarmerRegistrationIntegrationTest extends AbstractMySqlIntegrationTest {

	@TestConfiguration
	static class ClockConfig {
		@Bean
		@Primary
		MutableClock testClock() {
			return new MutableClock(START);
		}
	}

	private static final Instant START = Instant.parse("2026-10-07T04:30:15.789Z");
	private static final String FIRST_CONSENT = "2026-10-07T04:30:15";
	private static final String PASSWORD = "Correct-Horse-9";
	private static final String FARMERS = "/api/v1/farmers";
	private static final String GATE = "/api/v1/test-probe/farmer-gate/";
	private static final String MOBILE_REQUIRED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Registered mobile number is required\",\"meta\":null}";
	private static final String DUPLICATE = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Mobile number already registered\",\"meta\":null}";
	private static final String NOT_REGISTERED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Farmer not found or registration incomplete\",\"meta\":null}";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\","
			+ "\"meta\":null}";
	private static final String INVALID = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\","
			+ "\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private MutableClock clock;
	@Autowired
	private FarmerRepository repository;
	@Autowired
	private FarmerCCService service;

	private DbFixtures db;
	private String centerX;
	private String centerY;
	private String adminX;
	private String staffX;
	private String adminY;
	private String portalMobile;
	private String aggregator;

	@BeforeEach
	void seed() {
		clock.set(START);
		db = new DbFixtures(jdbcTemplate);
		String hash = encoder.encode(PASSWORD);
		centerX = db.center();
		centerY = db.center();
		adminX = unique("ax-");
		staffX = unique("sx-");
		adminY = unique("ay-");
		db.staffWithLogin(centerX, adminX, "ADMIN", hash);
		db.staffWithLogin(centerX, staffX, "STAFF", hash);
		db.staffWithLogin(centerY, adminY, "ADMIN", hash);
		portalMobile = mobile();
		db.farmerWithPortal(centerX, portalMobile, "SMARTPHONE", hash);
		aggregator = unique("agg-");
		db.aggregatorOfficialWithHash(aggregator, hash);
	}

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
	}

	// ---- helpers ------------------------------------------------------------------------------------------

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private static String mobile() {
		return "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
	}

	private String token(String path, String key, String identity) throws Exception {
		String json = "{\"" + key + "\":\"" + identity + "\",\"password\":\"" + PASSWORD + "\"}";
		String body = mockMvc.perform(post(path).contentType("application/json").content(json))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private String staffToken(String username) throws Exception {
		return token("/api/v1/auth/staff/login", "username", username);
	}

	private String call(MockHttpServletRequestBuilder request, String token, int expected) throws Exception {
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private String register(String token, String json, int expected) throws Exception {
		return call(post(FARMERS).contentType("application/json").content(json), token, expected);
	}

	private String consent(String token, String farmerId, int expected) throws Exception {
		return call(post(FARMERS + "/" + farmerId + "/consent"), token, expected);
	}

	private static String body(String mobile) {
		return "{\"mobileNumber\":\"" + mobile + "\",\"phoneType\":\"SMARTPHONE\"}";
	}

	private int farmerCount() {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM farmer", Integer.class);
	}

	private Map<String, Object> row(String farmerId) {
		return jdbcTemplate.queryForMap("SELECT * FROM farmer WHERE farmer_id = ?", farmerId);
	}

	private static void runAs(AuthenticatedPrincipal principal) {
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthentication(principal));
	}

	private static AuthenticatedPrincipal staffPrincipal(String centerId) {
		return new AuthenticatedPrincipal("s1", Role.COLLECTION_CENTER_STAFF, centerId, null);
	}

	// ---- FARMCC.1 / TC-BB-FARMCC-01 -----------------------------------------------------------------------------------------

	// Given an Admin of Center X
	// When registering a Farmer with a body that also tries to set another center and a ledger balance
	// Then 201; the row belongs to X (never the body), balance 0.00, consent false, timestamp NULL, trimmed values,
	//      a unique 36-character id, and the response carries no ledger, bank or credential field
	@Test
	void reqFuncFarmcc1_givenAdminOfCenterX_whenRegistering_then201AndRowBelongsToXWithDefaults() throws Exception {
		String x = staffToken(adminX);
		String mobile = mobile();
		String json = "{\"mobileNumber\":\"  " + mobile + " \",\"phoneType\":\"SMARTPHONE\","
				+ "\"contactDetails\":\"  Near the well \",\"collectionCenterId\":\"" + centerY + "\","
				+ "\"ledgerBalance\":999.00,\"bankName\":\"Fake Bank\"}";

		String response = register(x, json, 201);
		String farmerId = JsonPath.read(response, "$.data.farmerId");
		String second = JsonPath.read(register(x, body(mobile()), 201), "$.data.farmerId");

		assertThat(farmerId).hasSize(36).isNotEqualTo(second);
		assertThat((Boolean) JsonPath.read(response, "$.success")).isTrue();
		assertThat((String) JsonPath.read(response, "$.data.collectionCenterId")).isEqualTo(centerX);
		assertThat((String) JsonPath.read(response, "$.data.mobileNumber")).isEqualTo(mobile);
		assertThat((String) JsonPath.read(response, "$.data.phoneType")).isEqualTo("SMARTPHONE");
		assertThat((Boolean) JsonPath.read(response, "$.data.consentSignatureCaptured")).isFalse();
		assertThat((Object) JsonPath.read(response, "$.data.consentTimestamp")).isNull();
		assertThat((Boolean) JsonPath.read(response, "$.data.registrationComplete")).isFalse();
		assertThat(response).doesNotContain("ledger", "bank", "credential", "Fake Bank", "999.00");

		Map<String, Object> stored = row(farmerId);
		assertThat(stored.get("collection_center_id")).isEqualTo(centerX);
		// REQ-FUNC-PDPA.4, TC-WB-PDPA-01 (mobile number): ciphertext bound to the Farmer id plus a 64-hex hash, and no
		// plaintext number anywhere in the row.
		assertThat((String) stored.get("mobile_number")).startsWith("v1:").doesNotContain(mobile);
		assertThat(PiiFixtures.reveal(farmerId, (String) stored.get("mobile_number"))).isEqualTo(mobile);
		assertThat((String) stored.get("mobile_number_hash")).matches("[0-9a-f]{64}")
				.isEqualTo(PiiFixtures.hash(mobile));
		assertThat(stored.values().stream().filter(v -> v instanceof String).map(String::valueOf))
				.noneMatch(v -> v.contains(mobile));
		assertThat((String) stored.get("contact_details")).startsWith("v1:").doesNotContain("Near the well");
		assertThat(PiiFixtures.reveal(farmerId, (String) stored.get("contact_details"))).isEqualTo("Near the well");
		assertThat(stored.get("ledger_balance")).isEqualTo(DbFixtures.dec("0.00"));
		assertThat(stored.get("consent_signature_captured")).isIn(false, 0);
		assertThat(stored.get("consent_timestamp")).isNull();
		assertThat(stored.get("bank_name")).isNull();
		assertThat(stored.get("portal_credentials_hash")).isNull();
	}

	// Given an Admin at Center X and one at Center Y
	// When each registers a Farmer
	// Then each Farmer belongs to the registering Admin's own center
	@Test
	void reqFuncFarmcc1_givenAdminsOfTwoCenters_whenRegistering_thenEachFarmerBelongsToOwnCenter() throws Exception {
		String atX = JsonPath.read(register(staffToken(adminX), body(mobile()), 201), "$.data.farmerId");
		String atY = JsonPath.read(register(staffToken(adminY), body(mobile()), 201), "$.data.farmerId");
		assertThat(row(atX).get("collection_center_id")).isEqualTo(centerX);
		assertThat(row(atY).get("collection_center_id")).isEqualTo(centerY);
	}

	// Given a body without phone type, with an unknown phone type, with a 21-character mobile number
	// When registering
	// Then the generic 400 each time and no row is created
	@Test
	void reqFuncFarmcc1_givenInvalidBodies_whenRegistering_thenGeneric400AndNoRow() throws Exception {
		String x = staffToken(adminX);
		int before = farmerCount();
		for (String json : new String[] { "{\"mobileNumber\":\"0771234567\"}",
				"{\"mobileNumber\":\"0771234567\",\"phoneType\":\"LANDLINE\"}",
				"{\"mobileNumber\":\"" + "1".repeat(21) + "\",\"phoneType\":\"SMARTPHONE\"}",
				"{\"mobileNumber\":\"0771234567\",\"phoneType\":\"SMARTPHONE\",\"contactDetails\":\""
						+ "c".repeat(256) + "\"}",
				"not json" }) {
			assertThat(register(x, json, 400)).isEqualTo(INVALID);
		}
		assertThat(farmerCount()).isEqualTo(before);
	}

	// ---- FARMCC.7 / TC-BB-FARMCC-07 -----------------------------------------------------------------------------------------

	// Given a missing, null, empty and blank mobile number
	// When registering
	// Then 400 with the exact text in the four-field envelope, and no row is created
	@Test
	void reqFuncFarmcc7_givenMissingOrBlankMobile_whenRegistering_then400ExactAndNoRow() throws Exception {
		String x = staffToken(adminX);
		int before = farmerCount();
		for (String json : new String[] { "{\"phoneType\":\"SMARTPHONE\"}",
				"{\"mobileNumber\":null,\"phoneType\":\"SMARTPHONE\"}",
				"{\"mobileNumber\":\"\",\"phoneType\":\"SMARTPHONE\"}",
				"{\"mobileNumber\":\"   \",\"phoneType\":\"SMARTPHONE\"}", "{}" }) {
			assertThat(register(x, json, 400)).isEqualTo(MOBILE_REQUIRED);
		}
		assertThat(farmerCount()).isEqualTo(before);
	}

	// Given a registered mobile number
	// When it is registered again, by the same center and by another center
	// Then 409 with the exact text both times, and still one row
	@Test
	void reqFuncFarmcc7_givenRegisteredMobile_whenRegisteredAgain_then409AndStillOneRow() throws Exception {
		String mobile = mobile();
		register(staffToken(adminX), body(mobile), 201);

		assertThat(register(staffToken(adminX), body("  " + mobile + "  "), 409)).isEqualTo(DUPLICATE);
		assertThat(register(staffToken(adminY), body(mobile), 409)).isEqualTo(DUPLICATE);

		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM farmer WHERE mobile_number_hash = ?",
				Integer.class, PiiFixtures.hash(mobile))).isEqualTo(1);
	}

	// Given a registered mobile number in the local spelling 07XXXXXXXX
	// When the same number is registered as +94XXXXXXXXX, 94XXXXXXXXX and 7XXXXXXXX
	// Then 409 each time and still one row (ADR-0015 D1, D11: one normalisation rule for the duplicate check)
	@Test
	void reqFuncFarmcc7_givenRegisteredMobile_whenRegisteredInAnotherSpelling_then409AndStillOneRow()
			throws Exception {
		String local = "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
		register(staffToken(adminX), body(local), 201);

		for (String spelling : new String[] { "+94" + local.substring(1), "94" + local.substring(1),
				local.substring(1), local.substring(0, 4) + " " + local.substring(4) }) {
			assertThat(register(staffToken(adminX), body(spelling), 409)).as(spelling).isEqualTo(DUPLICATE);
		}
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM farmer WHERE mobile_number_hash = ?",
				Integer.class, PiiFixtures.hash(local))).isEqualTo(1);
	}

	// ---- authorization ------------------------------------------------------------------------------------

	// Given no token, a Farmer token, an Aggregator Management token, and a Staff token (TBD-07: same as Admin)
	// When each registers a Farmer and records consent
	// Then 401, 403, 403 and success; the rejected calls change nothing
	@Test
	void reqFuncAuth6_tbd07_givenEachCaller_whenRegisteringAndRecordingConsent_thenOnlyCenterRolesAllowed()
			throws Exception {
		String farmerToken = token("/api/v1/auth/portal/login", "mobileNumber", portalMobile);
		String aggregatorToken = token("/api/v1/auth/aggregator/login", "username", aggregator);
		String existing = db.farmer(centerX);
		int before = farmerCount();

		assertThat(register(null, body(mobile()), 401)).isEqualTo(UNAUTHORIZED);
		assertThat(consent(null, existing, 401)).isEqualTo(UNAUTHORIZED);
		assertThat(register(farmerToken, body(mobile()), 403)).isEqualTo(FORBIDDEN);
		assertThat(consent(farmerToken, existing, 403)).isEqualTo(FORBIDDEN);
		assertThat(register(aggregatorToken, body(mobile()), 403)).isEqualTo(FORBIDDEN);
		assertThat(consent(aggregatorToken, existing, 403)).isEqualTo(FORBIDDEN);
		assertThat(farmerCount()).isEqualTo(before);
		assertThat(row(existing).get("consent_signature_captured")).isIn(false, 0);

		String staff = staffToken(staffX);
		String registered = JsonPath.read(register(staff, body(mobile()), 201), "$.data.farmerId");
		assertThat((Boolean) JsonPath.read(consent(staff, registered, 200), "$.data.registrationComplete")).isTrue();
	}

	// ---- FARMCC.2 / TC-BB-FARMCC-02 / PDPA.2 --------------------------------------------------------------------------------

	// Given a registered Farmer and a server clock reading 04:30:15.789
	// When consent is recorded, the clock moves on, and consent is recorded again
	// Then the first call stores flag true and the clock reading to the second; the second call returns 200 with the
	//      ORIGINAL timestamp and the row is not overwritten
	@Test
	void reqFuncFarmcc2_reqFuncPdpa2_givenConsentRecordedTwice_whenSecondCall_thenOriginalTimestampKept()
			throws Exception {
		String x = staffToken(adminX);
		String farmerId = JsonPath.read(register(x, body(mobile()), 201), "$.data.farmerId");

		String first = consent(x, farmerId, 200);
		assertThat((Boolean) JsonPath.read(first, "$.data.consentSignatureCaptured")).isTrue();
		assertThat((String) JsonPath.read(first, "$.data.consentTimestamp")).isEqualTo(FIRST_CONSENT);
		assertThat((Boolean) JsonPath.read(first, "$.data.registrationComplete")).isTrue();
		assertThat(row(farmerId).get("consent_timestamp")).isEqualTo(LocalDateTime.of(2026, 10, 7, 4, 30, 15));

		// Still inside the 60-minute token lifetime of the test clock.
		clock.set(Instant.parse("2026-10-07T05:00:00Z"));
		String second = consent(x, farmerId, 200);

		assertThat(second).isEqualTo(first);
		assertThat(row(farmerId).get("consent_timestamp")).isEqualTo(LocalDateTime.of(2026, 10, 7, 4, 30, 15));
	}

	// Given a Farmer of Center Y and an unknown id
	// When the Admin of Center X records consent for them
	// Then the exact generic 404 for both, and the Farmer of Y is unchanged
	@Test
	void reqFuncFarmcc2_givenOtherCenterOrUnknownFarmer_whenRecordingConsent_then404AndRowUnchanged()
			throws Exception {
		String atY = db.farmer(centerY);
		String x = staffToken(adminX);

		assertThat(consent(x, atY, 404)).isEqualTo(NOT_FOUND);
		assertThat(consent(x, UUID.randomUUID().toString(), 404)).isEqualTo(NOT_FOUND);

		Map<String, Object> stored = row(atY);
		assertThat(stored.get("consent_signature_captured")).isIn(false, 0);
		assertThat(stored.get("consent_timestamp")).isNull();
	}

	// ---- FARMCC.2 / TC-BB-FARMCC-02 gate ------------------------------------------------------------------------------------

	// Given a registered Farmer, then consent, then a Farmer of another center and an unknown id
	// When the service gate is called directly under a Staff security context
	// Then it fails before consent and for the other center and unknown id with the same exception, and passes after
	@Test
	void reqFuncFarmcc2_givenGateCalledDirectly_whenBeforeAndAfterConsent_thenFailsThenPasses() {
		CenterScope scopeX = new CenterScope(centerX);
		runAs(staffPrincipal(centerX));
		String farmerId = service.registerFarmer(scopeX, mobile(), PhoneType.SMARTPHONE, null).farmerId();
		String atY = db.farmer(centerY);

		assertThatThrownBy(() -> service.requireRegisteredFarmer(scopeX, farmerId))
				.isInstanceOf(FarmerNotRegisteredException.class);

		service.recordConsent(scopeX, farmerId);

		RegisteredFarmer ok = service.requireRegisteredFarmer(scopeX, farmerId);
		assertThat(ok.farmerId()).isEqualTo(farmerId);
		assertThat(ok.collectionCenterId()).isEqualTo(centerX);
		assertThatThrownBy(() -> service.requireRegisteredFarmer(scopeX, atY))
				.isInstanceOf(FarmerNotRegisteredException.class);
		assertThatThrownBy(() -> service.requireRegisteredFarmer(scopeX, UUID.randomUUID().toString()))
				.isInstanceOf(FarmerNotRegisteredException.class);
	}

	// Given a Farmer without consent, a Farmer of another center (with consent) and an unknown id
	// When the probe route that calls the gate is requested
	// Then each is the exact 404 "Farmer not found or registration incomplete", byte-identical, and 200 after consent
	@Test
	void reqFuncFarmcc2_givenProbeRouteCallingGate_whenThreeFailureCauses_thenIdentical404Body() throws Exception {
		String x = staffToken(adminX);
		String noConsent = JsonPath.read(register(x, body(mobile()), 201), "$.data.farmerId");
		String otherCenter = db.farmer(centerY);
		jdbcTemplate.update("UPDATE farmer SET consent_signature_captured = TRUE, consent_timestamp = ? "
				+ "WHERE farmer_id = ?", LocalDateTime.of(2026, 1, 2, 3, 4, 5), otherCenter);

		String causeConsent = call(get(GATE + noConsent), x, 404);
		String causeCenter = call(get(GATE + otherCenter), x, 404);
		String causeMissing = call(get(GATE + UUID.randomUUID()), x, 404);
		assertThat(causeConsent).isEqualTo(NOT_REGISTERED).isEqualTo(causeCenter).isEqualTo(causeMissing);

		consent(x, noConsent, 200);
		String passed = call(get(GATE + noConsent), x, 200);
		assertThat((String) JsonPath.read(passed, "$.data")).isEqualTo(noConsent);
		assertThat(call(get(GATE + noConsent), null, 401)).isEqualTo(UNAUTHORIZED);
	}

	// Given the service called directly under a Farmer and an Aggregator Management security context
	// When each protected method is invoked
	// Then AccessDeniedException (the role annotations are active on the new service)
	@Test
	void reqFuncAuth6_givenWrongRolesCallingServiceDirectly_whenInvoked_thenAccessDenied() {
		CenterScope scopeX = new CenterScope(centerX);
		String farmerId = db.farmer(centerX);
		for (AuthenticatedPrincipal wrong : new AuthenticatedPrincipal[] {
				new AuthenticatedPrincipal(farmerId, Role.FARMER, null, farmerId),
				new AuthenticatedPrincipal("o1", Role.AGGREGATOR_MANAGEMENT, null, null) }) {
			runAs(wrong);
			assertThatThrownBy(() -> service.registerFarmer(scopeX, mobile(), PhoneType.SMARTPHONE, null))
					.isInstanceOf(AccessDeniedException.class);
			assertThatThrownBy(() -> service.recordConsent(scopeX, farmerId))
					.isInstanceOf(AccessDeniedException.class);
			assertThatThrownBy(() -> service.requireRegisteredFarmer(scopeX, farmerId))
					.isInstanceOf(AccessDeniedException.class);
		}
	}

	// ---- repository, no HTTP, no service ------------------------------------------------------------------

	// Given the repository called directly with each scope
	// When inserting, reading and capturing consent
	// Then only a Collection Center scope may write, reads are scoped to the center or the Farmer, and an Aggregate
	//      scope is refused for individual rows
	@Test
	void reqFuncAuth3_givenRepositoryCalledDirectly_whenWrongScope_thenNoRowsOrAccessDenied() {
		NewFarmer fresh = new NewFarmer(mobile(), PhoneType.FEATURE_PHONE, null);
		assertThatThrownBy(() -> repository.insert(new FarmerScope("f"), fresh))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> repository.insert(new AggregateScope(), fresh))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> repository.markConsentCaptured(new FarmerScope("f"), "x", LocalDateTime.now()))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> repository.findById(new AggregateScope(), "x"))
				.isInstanceOf(AccessDeniedException.class);

		String farmerX = db.farmer(centerX);
		assertThat(repository.findById(new CenterScope(centerX), farmerX)).isPresent();
		assertThat(repository.findById(new CenterScope(centerY), farmerX)).isEmpty();
		assertThat(repository.findById(new FarmerScope(farmerX), farmerX)).isPresent();
		assertThat(repository.findById(new FarmerScope(db.farmer(centerX)), farmerX)).isEmpty();

		LocalDateTime now = LocalDateTime.of(2026, 10, 7, 4, 30, 15);
		assertThat(repository.markConsentCaptured(new CenterScope(centerY), farmerX, now)).isZero();
		assertThat(repository.markConsentCaptured(new CenterScope(centerX), farmerX, now)).isEqualTo(1);
		assertThat(repository.markConsentCaptured(new CenterScope(centerX), farmerX, now.plusHours(1))).isZero();
		assertThat(row(farmerX).get("consent_timestamp")).isEqualTo(now);
	}

	// ---- logs ---------------------------------------------------------------------------------------------

	// Given registrations, duplicates, blank mobiles and consent calls
	// When the captured log is inspected
	// Then no mobile number or contact detail appears
	@Test
	void reqNfSec33_givenRegistrationsAndRejections_whenInspectingLog_thenNoMobileOrContactDetails(
			CapturedOutput output) throws Exception {
		String x = staffToken(adminX);
		String mobile = mobile();
		register(x, "{\"mobileNumber\":\"" + mobile + "\",\"phoneType\":\"SMARTPHONE\","
				+ "\"contactDetails\":\"Secret lane 12\"}", 201);
		register(x, body(mobile), 409);
		register(x, "{\"mobileNumber\":\" \",\"phoneType\":\"SMARTPHONE\"}", 400);
		register(x, "{\"mobileNumber\":\"" + "9".repeat(21) + "\",\"phoneType\":\"SMARTPHONE\"}", 400);

		assertThat(output.getAll()).doesNotContain(mobile, "Secret lane 12", "9".repeat(21));
	}
}
