package lk.lactoledger.collectioncenter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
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
 * The Collection Center read routes on a real MySQL 8.4 (REQ-NF-PERF-1.4, Appendix E.3, REQ-FUNC-AUTH.3). Tokens come
 * from the REAL login endpoints. @Transactional: every test rolls back. Fake values.
 * Seed: Center X with five Staff/Admin accounts, Center Y with one.
 * Traceability (SRS Appendix F): TC-PERF-04, TC-BB-AUTH-03.
 */
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class CollectionCenterReadIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String CENTERS = "/api/v1/collection-centers";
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

	private String centerX;
	private String centerY;
	private String adminX;
	private String staffX;
	private String adminY;
	private String portalMobile;
	private String aggregator;
	private final List<String> usernamesX = new ArrayList<>();

	@BeforeEach
	void seed() {
		DbFixtures db = new DbFixtures(jdbcTemplate);
		String hash = encoder.encode(PASSWORD);
		centerX = db.center();
		centerY = db.center();
		adminX = unique("ax-");
		staffX = unique("sx-");
		adminY = unique("ay-");
		db.staffWithLogin(centerX, adminX, "ADMIN", hash);
		db.staffWithLogin(centerX, staffX, "STAFF", hash);
		db.staffWithLogin(centerY, adminY, "ADMIN", hash);
		usernamesX.add(adminX);
		usernamesX.add(staffX);
		for (String prefix : new String[] { "bx-", "cx-", "dx-" }) {
			String username = unique(prefix);
			db.staffWithUsername(centerX, username);
			usernamesX.add(username);
		}
		portalMobile = "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
		db.farmerWithPortal(centerY, portalMobile, "SMARTPHONE", hash);
		aggregator = unique("agg-");
		db.aggregatorOfficialWithHash(aggregator, hash);
	}

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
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

	private String call(String path, String token, int expected) throws Exception {
		MockHttpServletRequestBuilder request = get(path);
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private static List<String> usernames(String body) {
		return JsonPath.read(body, "$.data[*].username");
	}

	// ---- own center only ----------------------------------------------------------------------------------

	// Given Centers X and Y
	// When each Admin lists Collection Centers
	// Then each gets exactly their own center with total 1, and the meta block
	@Test
	void reqFuncAuth3_givenTwoCenters_whenListing_thenOnlyOwnCenterWithTotalOne() throws Exception {
		String forX = call(CENTERS, staffToken(adminX), 200);
		String forY = call(CENTERS, staffToken(adminY), 200);

		assertThat((List<String>) JsonPath.read(forX, "$.data[*].collectionCenterId")).containsExactly(centerX);
		assertThat((List<String>) JsonPath.read(forY, "$.data[*].collectionCenterId")).containsExactly(centerY);
		assertThat((Integer) JsonPath.read(forX, "$.meta.total")).isEqualTo(1);
		assertThat((Integer) JsonPath.read(forX, "$.meta.totalPages")).isEqualTo(1);
		assertThat((Integer) JsonPath.read(forX, "$.meta.limit")).isEqualTo(20);
		assertThat(call(CENTERS + "?page=2", staffToken(adminX), 200)).contains("\"data\":[]");
	}

	// Given the own center, another center and an unknown id
	// When a Collection Center is requested by id
	// Then the own center is returned, and the other and unknown ids are byte-identical 404s
	@Test
	void reqFuncAuth3_givenOwnOtherAndUnknownId_whenGetting_thenOwnOnlyAndIdentical404() throws Exception {
		String x = staffToken(adminX);
		String own = call(CENTERS + "/" + centerX, x, 200);
		assertThat((String) JsonPath.read(own, "$.data.collectionCenterId")).isEqualTo(centerX);
		assertThat((String) JsonPath.read(own, "$.data.name")).isEqualTo("Test Center");

		String other = call(CENTERS + "/" + centerY, x, 404);
		String unknown = call(CENTERS + "/" + UUID.randomUUID(), x, 404);
		assertThat(other).isEqualTo(NOT_FOUND).isEqualTo(unknown);
	}

	// Given invalid paging
	// When Collection Centers are listed
	// Then the generic 400
	@Test
	void reqNfPerf14_givenInvalidPaging_whenListingCenters_thenGeneric400() throws Exception {
		String x = staffToken(adminX);
		for (String query : List.of("?page=0", "?limit=0", "?limit=101", "?page=abc")) {
			assertThat(call(CENTERS + query, x, 400)).isEqualTo(INVALID);
		}
	}

	// ---- staff list ---------------------------------------------------------------------------------------

	// Given five accounts at Center X and one at Center Y
	// When the Admin of X lists X's staff with limit 2
	// Then three pages by username hold exactly X's accounts, the JSON has no credential, password or hash text, and
	//      no account of Y appears
	@Test
	void reqNfPerf14_givenFiveAccountsAtX_whenListingStaff_thenPagedByUsernameWithoutCredentials() throws Exception {
		String x = staffToken(adminX);
		List<String> expected = usernamesX.stream().sorted().toList();
		List<String> seen = new ArrayList<>();
		for (int page = 1; page <= 3; page++) {
			String body = call(CENTERS + "/" + centerX + "/staff?page=" + page + "&limit=2", x, 200);
			assertThat((Integer) JsonPath.read(body, "$.meta.total")).isEqualTo(5);
			assertThat((Integer) JsonPath.read(body, "$.meta.totalPages")).isEqualTo(3);
			assertThat((Integer) JsonPath.read(body, "$.meta.page")).isEqualTo(page);
			assertThat(body).doesNotContain("credentials", "password", "hash", "test-hash", "$2", adminY);
			assertThat((List<String>) JsonPath.read(body, "$.data[*].collectionCenterId")).containsOnly(centerX);
			seen.addAll(usernames(body));
		}
		assertThat(seen).containsExactlyElementsOf(expected);
		String first = call(CENTERS + "/" + centerX + "/staff?limit=1", x, 200);
		assertThat((String) JsonPath.read(first, "$.data[0].role")).isIn("STAFF", "ADMIN");
	}

	// Given the path of another center and of an unknown center
	// When the staff list is requested
	// Then both are the exact generic 404; invalid paging is a 400
	@Test
	void reqNfPerf14_givenOtherCenterPath_whenListingStaff_then404AndInvalidPaging400() throws Exception {
		String x = staffToken(adminX);
		assertThat(call(CENTERS + "/" + centerY + "/staff", x, 404)).isEqualTo(NOT_FOUND);
		assertThat(call(CENTERS + "/" + UUID.randomUUID() + "/staff", x, 404)).isEqualTo(NOT_FOUND);
		assertThat(call(CENTERS + "/" + centerX + "/staff?limit=101", x, 400)).isEqualTo(INVALID);
		assertThat(call(CENTERS + "/" + centerX + "/staff?page=0", x, 400)).isEqualTo(INVALID);
	}

	// ---- roles --------------------------------------------------------------------------------------------

	// Given no token, a Farmer token, an Aggregator Management token and a Staff token (TBD-07: same as Admin)
	// When each calls the three read routes
	// Then 401, 403, 403 and 200, and Staff sees the same bytes as the Admin
	@Test
	void reqFuncAuth6_tbd07_givenEachCaller_whenCallingReadRoutes_thenOnlyCenterRolesAllowed() throws Exception {
		String farmerToken = token("/api/v1/auth/portal/login", "mobileNumber", portalMobile);
		String aggregatorToken = token("/api/v1/auth/aggregator/login", "username", aggregator);
		List<String> paths = List.of(CENTERS, CENTERS + "/" + centerX, CENTERS + "/" + centerX + "/staff");

		for (String path : paths) {
			assertThat(call(path, null, 401)).isEqualTo(UNAUTHORIZED);
			assertThat(call(path, farmerToken, 403)).isEqualTo(FORBIDDEN);
			assertThat(call(path, aggregatorToken, 403)).isEqualTo(FORBIDDEN);
			assertThat(call(path, staffToken(staffX), 200)).isEqualTo(call(path, staffToken(adminX), 200));
		}
	}

	// ---- logs ---------------------------------------------------------------------------------------------

	// Given staff listings, including rejected ones
	// When the captured log is inspected
	// Then no username appears
	@Test
	void reqNfSec33_givenStaffListings_whenInspectingLog_thenNoUsernames(CapturedOutput output) throws Exception {
		String x = staffToken(adminX);
		call(CENTERS + "/" + centerX + "/staff", x, 200);
		call(CENTERS + "/" + centerY + "/staff", x, 404);
		call(CENTERS + "/" + centerX + "/staff?limit=0", x, 400);
		for (String username : usernamesX) {
			assertThat(output.getAll()).doesNotContain(username);
		}
	}
}
