package lk.lactoledger.collectioncenter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creation of Collection Centers and Staff/Admin accounts on a real MySQL 8.4 (REQ-FUNC-FARMCC.5, .6). Tokens come
 * from the REAL login endpoints, including the one of the account created in the test. @Transactional: every test
 * rolls back. All values are fake. Seed: Centers X and Y; Admin and Staff at X, Admin at Y; one Portal Farmer; one
 * Aggregator Management official.
 * Traceability (SRS Appendix F): TC-BB-FARMCC-05, TC-BB-FARMCC-06.
 */
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class CollectionCenterIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String NEW_PASSWORD = "Brand-New-Pass-1";
	private static final String CENTERS = "/api/v1/collection-centers";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\","
			+ "\"meta\":null}";
	private static final String INVALID = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\","
			+ "\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";
	private static final String DUPLICATE = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Username already in use\",\"meta\":null}";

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
	private String portalMobile;
	private String aggregator;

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
		portalMobile = "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
		db.farmerWithPortal(centerX, portalMobile, "SMARTPHONE", hash);
		aggregator = unique("agg-");
		db.aggregatorOfficialWithHash(aggregator, hash);
	}

	// ---- helpers ------------------------------------------------------------------------------------------

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private String token(String path, String key, String identity, String password) throws Exception {
		String json = "{\"" + key + "\":\"" + identity + "\",\"password\":\"" + password + "\"}";
		String body = mockMvc.perform(post(path).contentType("application/json").content(json))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private String staffToken(String username) throws Exception {
		return token("/api/v1/auth/staff/login", "username", username, PASSWORD);
	}

	private String call(MockHttpServletRequestBuilder request, String token, int expected) throws Exception {
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private String createCenter(String token, String json, int expected) throws Exception {
		return call(post(CENTERS).contentType("application/json").content(json), token, expected);
	}

	private String createStaff(String token, String centerId, String json, int expected) throws Exception {
		return call(post(CENTERS + "/" + centerId + "/staff").contentType("application/json").content(json), token,
				expected);
	}

	private static String center(String name, String region) {
		return "{\"name\":\"" + name + "\",\"region\":\"" + region + "\"}";
	}

	private static String staff(String username, String password, String role) {
		return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\",\"role\":\"" + role + "\"}";
	}

	private int count(String table) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
	}

	// ---- FARMCC.5 / TC-BB-FARMCC-05 -----------------------------------------------------------------------------------------

	// Given an Admin of Center X
	// When creating a Collection Center, twice with the same name
	// Then 201 with only id, name, region and the default cadence MONTHLY; the row has the stripped name and region and a unique 36-character id;
	//      the same name is allowed (Appendix B.2 has no unique constraint)
	@Test
	void reqFuncFarmcc5_givenAdmin_whenCreatingCollectionCenter_then201WithNameRegionAndUniqueId() throws Exception {
		String admin = staffToken(adminX);
		int before = count("collection_center");

		String first = createCenter(admin, center("  Kandy Cooperative ", " Central "), 201);
		String second = createCenter(admin, center("Kandy Cooperative", "Central"), 201);

		String id = JsonPath.read(first, "$.data.collectionCenterId");
		assertThat(id).hasSize(36).isNotEqualTo((String) JsonPath.read(second, "$.data.collectionCenterId"));
		assertThat((Map<String, Object>) JsonPath.read(first, "$.data")).containsOnlyKeys("collectionCenterId", "name",
				"region", "disbursementFrequency");
		assertThat((String) JsonPath.read(first, "$.data.disbursementFrequency")).isEqualTo("MONTHLY");
		assertThat((String) JsonPath.read(first, "$.data.name")).isEqualTo("Kandy Cooperative");
		Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM collection_center WHERE collection_center_id = ?",
				id);
		assertThat(row.get("name")).isEqualTo("Kandy Cooperative");
		assertThat(row.get("region")).isEqualTo("Central");
		assertThat(count("collection_center")).isEqualTo(before + 2);
	}

	// Given no token, a Farmer token, a Staff token and an Aggregator Management token
	// When each creates a Collection Center
	// Then 401, 403, 403 and 403, and no row is created
	@Test
	void reqFuncFarmcc5_givenNonAdminCallers_whenCreatingCollectionCenter_then401Or403AndNoRow() throws Exception {
		String farmer = token("/api/v1/auth/portal/login", "mobileNumber", portalMobile, PASSWORD);
		String aggregatorToken = token("/api/v1/auth/aggregator/login", "username", aggregator, PASSWORD);
		int before = count("collection_center");

		assertThat(createCenter(null, center("N", "R"), 401)).isEqualTo(UNAUTHORIZED);
		assertThat(createCenter(farmer, center("N", "R"), 403)).isEqualTo(FORBIDDEN);
		assertThat(createCenter(staffToken(staffX), center("N", "R"), 403)).isEqualTo(FORBIDDEN);
		assertThat(createCenter(aggregatorToken, center("N", "R"), 403)).isEqualTo(FORBIDDEN);

		assertThat(count("collection_center")).isEqualTo(before);
	}

	// Given a missing, null, blank and over-long name or region
	// When creating a Collection Center
	// Then the generic 400 each time and no row
	@Test
	void reqFuncFarmcc5_givenInvalidBodies_whenCreatingCollectionCenter_then400AndNoRow() throws Exception {
		String admin = staffToken(adminX);
		int before = count("collection_center");
		for (String json : List.of("{\"region\":\"R\"}", "{\"name\":\"N\"}", "{\"name\":null,\"region\":\"R\"}",
				center("   ", "R"), center("N", ""), center("n".repeat(151), "R"), center("N", "r".repeat(101)),
				"{}", "not json")) {
			assertThat(createCenter(admin, json, 400)).isEqualTo(INVALID);
		}
		assertThat(count("collection_center")).isEqualTo(before);
	}

	// ---- FARMCC.6 / TC-BB-FARMCC-06 -----------------------------------------------------------------------------------------

	// Given an Admin of Center X
	// When creating an account whose body also carries Center Y as collectionCenterId
	// Then 201; the row belongs to X only, the hash is a BCrypt value that is not the password, the response has no
	//      hash or password, and the new account logs in with a token scoped to Center X
	@Test
	void reqFuncFarmcc6_givenAdminOfX_whenCreatingAccount_thenRowBelongsToXAndNewAccountCanLogIn() throws Exception {
		String admin = staffToken(adminX);
		String username = unique("new-");
		String json = "{\"username\":\"" + username + "\",\"password\":\"" + NEW_PASSWORD
				+ "\",\"role\":\"STAFF\",\"collectionCenterId\":\"" + centerY + "\"}";

		String response = createStaff(admin, centerX, json, 201);

		assertThat((String) JsonPath.read(response, "$.data.username")).isEqualTo(username);
		assertThat((String) JsonPath.read(response, "$.data.role")).isEqualTo("STAFF");
		assertThat((String) JsonPath.read(response, "$.data.collectionCenterId")).isEqualTo(centerX);
		assertThat(response).doesNotContain(NEW_PASSWORD, "hash", "$2");
		List<Map<String, Object>> rows = jdbcTemplate
				.queryForList("SELECT * FROM collection_center_staff WHERE username = ?", username);
		assertThat(rows).hasSize(1);
		Map<String, Object> row = rows.get(0);
		assertThat(row.get("staff_id")).isEqualTo(JsonPath.read(response, "$.data.staffId"));
		assertThat(row.get("collection_center_id")).isEqualTo(centerX);
		assertThat(row.get("role")).isEqualTo("STAFF");
		String hash = (String) row.get("credentials_hash");
		assertThat(hash).startsWith("$2").isNotEqualTo(NEW_PASSWORD);
		assertThat(encoder.matches(NEW_PASSWORD, hash)).isTrue();

		String newToken = token("/api/v1/auth/staff/login", "username", username, NEW_PASSWORD);
		String center = createCenterAs(newToken, 403);
		assertThat(center).isEqualTo(FORBIDDEN); // a STAFF account is a real Staff session at Center X
		assertThat(JsonPath.<String>read(
				new String(java.util.Base64.getUrlDecoder().decode(newToken.split("\\.")[1])), "$.collectionCenterId"))
				.isEqualTo(centerX);
	}

	private String createCenterAs(String token, int expected) throws Exception {
		return createCenter(token, center("N", "R"), expected);
	}

	// Given an Admin of Center X
	// When creating an ADMIN account, and an account with an invalid role string
	// Then the ADMIN account can create a Collection Center itself; the invalid role is a 400 with no row
	@Test
	void reqFuncFarmcc6_givenRoleValues_whenCreatingAccount_thenAdminWorksAndInvalidRoleRejected() throws Exception {
		String admin = staffToken(adminX);
		String username = unique("adm-");
		createStaff(admin, centerX, staff(username, NEW_PASSWORD, "ADMIN"), 201);
		String newAdmin = token("/api/v1/auth/staff/login", "username", username, NEW_PASSWORD);
		createCenter(newAdmin, center("N", "R"), 201);

		int before = count("collection_center_staff");
		assertThat(createStaff(admin, centerX, staff(unique("bad-"), NEW_PASSWORD, "SUPERADMIN"), 400))
				.isEqualTo(INVALID);
		assertThat(createStaff(admin, centerX, "{\"username\":\"x1\",\"password\":\"" + NEW_PASSWORD + "\"}", 400))
				.isEqualTo(INVALID);
		assertThat(count("collection_center_staff")).isEqualTo(before);
	}

	// Given an Admin of Center X
	// When using the path of Center Y, and the path of an unknown center
	// Then both are the exact generic 404, byte-identical, and no row is created
	@Test
	void reqFuncFarmcc6_givenOtherOrUnknownCenterPath_whenCreatingAccount_then404IdenticalAndNoRow() throws Exception {
		String admin = staffToken(adminX);
		String username = unique("new-");
		int before = count("collection_center_staff");

		String other = createStaff(admin, centerY, staff(username, NEW_PASSWORD, "STAFF"), 404);
		String unknown = createStaff(admin, UUID.randomUUID().toString(), staff(username, NEW_PASSWORD, "STAFF"), 404);

		assertThat(other).isEqualTo(NOT_FOUND).isEqualTo(unknown);
		assertThat(count("collection_center_staff")).isEqualTo(before);
	}

	// Given no token, a Farmer token, a Staff token and an Aggregator Management token
	// When each creates an account at Center X
	// Then 401, 403, 403 and 403, and no row is created
	@Test
	void reqFuncFarmcc6_givenNonAdminCallers_whenCreatingAccount_then401Or403AndNoRow() throws Exception {
		String farmer = token("/api/v1/auth/portal/login", "mobileNumber", portalMobile, PASSWORD);
		String aggregatorToken = token("/api/v1/auth/aggregator/login", "username", aggregator, PASSWORD);
		String body = staff(unique("new-"), NEW_PASSWORD, "STAFF");
		int before = count("collection_center_staff");

		assertThat(createStaff(null, centerX, body, 401)).isEqualTo(UNAUTHORIZED);
		assertThat(createStaff(farmer, centerX, body, 403)).isEqualTo(FORBIDDEN);
		assertThat(createStaff(staffToken(staffX), centerX, body, 403)).isEqualTo(FORBIDDEN);
		assertThat(createStaff(aggregatorToken, centerX, body, 403)).isEqualTo(FORBIDDEN);

		assertThat(count("collection_center_staff")).isEqualTo(before);
	}

	// Given an existing username
	// When creating an account with the same username, and with the same username in another case
	// Then 409 with the exact text both times, and still one row
	@Test
	void reqFuncFarmcc6_givenExistingUsername_whenCreatingAgain_then409AndStillOneRow() throws Exception {
		String admin = staffToken(adminX);
		String username = unique("dup-");
		createStaff(admin, centerX, staff(username, NEW_PASSWORD, "STAFF"), 201);

		assertThat(createStaff(admin, centerX, staff(username, NEW_PASSWORD, "ADMIN"), 409)).isEqualTo(DUPLICATE);
		assertThat(createStaff(admin, centerX, staff(username.toUpperCase(), NEW_PASSWORD, "STAFF"), 409))
				.isEqualTo(DUPLICATE);

		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM collection_center_staff WHERE username = ?",
				Integer.class, username)).isEqualTo(1);
	}

	// Given a too-short password, an over-long password, a username with a space, a blank password
	// When creating an account
	// Then the generic 400 each time and no row (no partial write)
	@Test
	void reqFuncFarmcc6_givenInvalidInput_whenCreatingAccount_then400AndNoRow() throws Exception {
		String admin = staffToken(adminX);
		int before = count("collection_center_staff");
		for (String json : List.of(staff(unique("a-"), "short12", "STAFF"), staff(unique("a-"), "p".repeat(73), "STAFF"),
				staff("has space", NEW_PASSWORD, "STAFF"), staff(unique("a-"), "        ", "STAFF"),
				staff("n".repeat(51), NEW_PASSWORD, "STAFF"), "{\"password\":\"" + NEW_PASSWORD + "\"}", "not json")) {
			assertThat(createStaff(admin, centerX, json, 400)).isEqualTo(INVALID);
		}
		assertThat(count("collection_center_staff")).isEqualTo(before);
	}

	// ---- logs ---------------------------------------------------------------------------------------------

	// Given successful and failed creations (duplicate, wrong center, invalid password)
	// When the captured log is inspected
	// Then neither the password nor the stored hash appears
	@Test
	void reqNfSec33_givenCreationsAndRejections_whenInspectingLog_thenNoPasswordOrHash(CapturedOutput output)
			throws Exception {
		String admin = staffToken(adminX);
		String username = unique("log-");
		String secret = "Log-Secret-Pass-77";
		createStaff(admin, centerX, staff(username, secret, "STAFF"), 201);
		createStaff(admin, centerX, staff(username, secret, "STAFF"), 409);
		createStaff(admin, centerY, staff(unique("log-"), secret, "STAFF"), 404);
		createStaff(admin, centerX, staff(unique("log-"), "tiny", "STAFF"), 400);

		String hash = jdbcTemplate.queryForObject("SELECT credentials_hash FROM collection_center_staff "
				+ "WHERE username = ?", String.class, username);
		assertThat(output.getAll()).doesNotContain(secret, hash, "tiny");
	}
}
