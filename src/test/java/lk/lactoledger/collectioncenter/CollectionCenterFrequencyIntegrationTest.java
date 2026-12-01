package lk.lactoledger.collectioncenter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * PUT /api/v1/collection-centers/{id}/disbursement-frequency on a real MySQL 8.4 with real logins (REQ-FUNC-DISB.11,
 * REQ-FUNC-FARMCC.5; ADR-0013 D1 to D3). @Transactional: every test rolls back. Fake values only. Seed: Centers X and Y,
 * each with an Admin; Staff at X; one Farmer with a balance at X.
 * Traceability (SRS Appendix F): TC-BB-DISB-11.
 */
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class CollectionCenterFrequencyIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String CENTERS = "/api/v1/collection-centers/";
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

	private DbFixtures db;
	private String centerX;
	private String centerY;
	private String adminX;
	private String staffX;
	private String adminY;
	private String farmerX;

	@BeforeEach
	void seed() {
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
		farmerX = db.farmerWithBalance(centerX, "500.00");
	}

	// ---- helpers ------------------------------------------------------------------------------------------

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private String token(String username) throws Exception {
		String body = mockMvc.perform(post("/api/v1/auth/staff/login").contentType("application/json")
				.content("{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private String call(MockHttpServletRequestBuilder request, String token, int expected) throws Exception {
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private String setFrequency(String token, String centerId, String json, int expected) throws Exception {
		return call(put(CENTERS + centerId + "/disbursement-frequency").contentType("application/json").content(json),
				token, expected);
	}

	private static String frequency(String value) {
		return "{\"disbursementFrequency\":\"" + value + "\"}";
	}

	private String storedFrequency(String centerId) {
		return jdbcTemplate.queryForObject(
				"SELECT disbursement_frequency FROM collection_center WHERE collection_center_id = ?", String.class,
				centerId);
	}

	private String disbursement(String token, String frequency, int expected) throws Exception {
		return call(post("/api/v1/disbursements").contentType("application/json")
				.header("Idempotency-Key", UUID.randomUUID().toString()).content("{\"farmerId\":\""
				+ farmerX + "\",\"method\":\"CASH\",\"amount\":10.00,\"date\":\"2026-10-24\",\"frequencyContext\":\""
				+ frequency + "\"}"), token, expected);
	}

	// ---- DISB.11 / TC-BB-DISB-11 --------------------------------------------------------------------------

	// Given two Collection Centers, one set to WEEKLY and one to MONTHLY, each by its own Admin
	// When each center is read back, and one is then changed
	// Then each shows its own cadence and changing one leaves the other unchanged
	@Test
	void reqFuncDisb11_givenTwoCentersWithDifferentCadences_whenInspected_thenEachReflectsItsOwn() throws Exception {
		String tokenX = token(adminX);
		String tokenY = token(adminY);

		String put = setFrequency(tokenX, centerX, frequency("WEEKLY"), 200);
		setFrequency(tokenY, centerY, frequency("MONTHLY"), 200);

		assertThat((String) JsonPath.read(put, "$.data.disbursementFrequency")).isEqualTo("WEEKLY");
		assertThat((String) JsonPath.read(put, "$.data.collectionCenterId")).isEqualTo(centerX);
		assertThat((String) JsonPath.read(call(get(CENTERS + centerX), tokenX, 200), "$.data.disbursementFrequency"))
				.isEqualTo("WEEKLY");
		assertThat((String) JsonPath.read(call(get(CENTERS + centerY), tokenY, 200), "$.data.disbursementFrequency"))
				.isEqualTo("MONTHLY");
		assertThat((String) JsonPath.read(call(get("/api/v1/collection-centers"), tokenX, 200),
				"$.data[0].disbursementFrequency")).isEqualTo("WEEKLY");

		setFrequency(tokenY, centerY, frequency("WEEKLY"), 200);
		setFrequency(tokenX, centerX, frequency("MONTHLY"), 200);
		assertThat(storedFrequency(centerX)).isEqualTo("MONTHLY");
		assertThat(storedFrequency(centerY)).isEqualTo("WEEKLY");
	}

	// Given a center created through the API
	// When the cadence is inspected in the response and in the stored row
	// Then it is the default MONTHLY; and setting the value it already has is a 200, not a 404
	@Test
	void reqFuncDisb11_givenNewCenter_whenInspected_thenMonthlyAndSameValueStill200() throws Exception {
		String tokenX = token(adminX);
		String created = call(post("/api/v1/collection-centers").contentType("application/json")
				.content("{\"name\":\"N\",\"region\":\"R\"}"), tokenX, 201);
		assertThat((String) JsonPath.read(created, "$.data.disbursementFrequency")).isEqualTo("MONTHLY");
		assertThat(storedFrequency(JsonPath.read(created, "$.data.collectionCenterId"))).isEqualTo("MONTHLY");

		assertThat(storedFrequency(centerX)).isEqualTo("MONTHLY");
		setFrequency(tokenX, centerX, frequency("MONTHLY"), 200);
		assertThat(storedFrequency(centerX)).isEqualTo("MONTHLY");
	}

	// Given a Staff token and no token
	// When the cadence is set
	// Then 403 and 401, and the cadence is unchanged
	@Test
	void reqFuncDisb11_givenStaffOrNoToken_whenSettingFrequency_then403Or401AndUnchanged() throws Exception {
		assertThat(setFrequency(token(staffX), centerX, frequency("WEEKLY"), 403)).isEqualTo(FORBIDDEN);
		assertThat(setFrequency(null, centerX, frequency("WEEKLY"), 401)).isEqualTo(UNAUTHORIZED);

		assertThat(storedFrequency(centerX)).isEqualTo("MONTHLY");
	}

	// Given another center's id and an unknown id
	// When an Admin sets the cadence
	// Then 404 "Resource not found" and nothing changes anywhere
	@Test
	void reqFuncDisb11_givenOtherOrUnknownCenter_whenSettingFrequency_then404AndUnchanged() throws Exception {
		String tokenX = token(adminX);

		assertThat(setFrequency(tokenX, centerY, frequency("WEEKLY"), 404)).isEqualTo(NOT_FOUND);
		assertThat(setFrequency(tokenX, UUID.randomUUID().toString(), frequency("WEEKLY"), 404)).isEqualTo(NOT_FOUND);

		assertThat(storedFrequency(centerX)).isEqualTo("MONTHLY");
		assertThat(storedFrequency(centerY)).isEqualTo("MONTHLY");
	}

	// Given a missing, null, unknown, wrong-case, empty, non-text and malformed value
	// When an Admin sets the cadence
	// Then 400 "Invalid request" each time and the cadence is unchanged
	@Test
	void reqFuncDisb11_givenInvalidBodies_whenSettingFrequency_then400AndUnchanged() throws Exception {
		String tokenX = token(adminX);

		for (String body : new String[] { "{}", "{\"disbursementFrequency\":null}", frequency("DAILY"),
				frequency("weekly"), frequency(""), "{\"disbursementFrequency\":7}", "{not json", "" }) {
			assertThat(setFrequency(tokenX, centerX, body, 400)).as(body).isEqualTo(INVALID);
		}

		assertThat(storedFrequency(centerX)).isEqualTo("MONTHLY");
	}

	// Given a center on MONTHLY with a Disbursement created under it
	// When the cadence is changed to WEEKLY
	// Then a new Disbursement with MONTHLY is 400, one with WEEKLY is 201, and the old one keeps MONTHLY
	@Test
	void reqFuncDisb11_givenCadenceChanged_whenCreatingDisbursements_thenOnlyNewCadenceAcceptedAndOldKeepsItsOwn()
			throws Exception {
		String tokenX = token(adminX);
		String before = disbursement(tokenX, "MONTHLY", 201);
		String beforeId = JsonPath.read(before, "$.data.disbursementId");

		setFrequency(tokenX, centerX, frequency("WEEKLY"), 200);

		assertThat(disbursement(tokenX, "MONTHLY", 400)).isEqualTo(INVALID);
		String after = disbursement(tokenX, "WEEKLY", 201);
		assertThat((String) JsonPath.read(after, "$.data.frequencyContext")).isEqualTo("WEEKLY");
		assertThat(jdbcTemplate.queryForObject("SELECT frequency_context FROM disbursement WHERE disbursement_id = ?",
				String.class, beforeId)).isEqualTo("MONTHLY");
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM disbursement WHERE farmer_id = ?", Integer.class,
				farmerX)).isEqualTo(2);
	}
}
