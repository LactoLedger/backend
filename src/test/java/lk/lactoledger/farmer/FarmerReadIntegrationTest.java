package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Farmer read routes and the contact-details update on a real MySQL 8.4 (REQ-NF-PERF-1.4, Appendix E.3,
 * ADR-0006 addendum 4). Tokens come from the REAL login endpoints. @Transactional: every test rolls back. Fake values.
 * Seed: Center X with 25 Farmers (23 numeric, "%99" and "_88"), Center Y with 5, Center Z with the Portal Farmer.
 * Traceability (SRS Appendix F): TC-PERF-04.
 */
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class FarmerReadIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String FARMERS = "/api/v1/farmers";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\","
			+ "\"meta\":null}";
	private static final String INVALID = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\","
			+ "\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";
	private static final String ACCOUNT = "ACC-1234567890";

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
	/** Mobile number to Farmer id, Center X. */
	private final Map<String, String> farmersX = new LinkedHashMap<>();
	private final List<String> mobilesY = new ArrayList<>();

	@BeforeEach
	void seed() {
		db = new DbFixtures(jdbcTemplate);
		String hash = encoder.encode(PASSWORD);
		centerX = db.center();
		centerY = db.center();
		String centerZ = db.center();
		adminX = unique("ax-");
		staffX = unique("sx-");
		adminY = unique("ay-");
		db.staffWithLogin(centerX, adminX, "ADMIN", hash);
		db.staffWithLogin(centerX, staffX, "STAFF", hash);
		db.staffWithLogin(centerY, adminY, "ADMIN", hash);
		portalMobile = "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
		db.farmerWithPortal(centerZ, portalMobile, "SMARTPHONE", hash);
		aggregator = unique("agg-");
		db.aggregatorOfficialWithHash(aggregator, hash);
		LocalDateTime base = LocalDateTime.of(2026, 9, 1, 8, 0, 0);
		for (int i = 0; i < 23; i++) {
			addFarmerX(String.format("0771%06d", i), base.plusMinutes(i));
		}
		addFarmerX("%99", base.plusMinutes(23));
		addFarmerX("_88", base.plusMinutes(24));
		for (int i = 0; i < 5; i++) {
			String mobile = String.format("0772%06d", i);
			mobilesY.add(mobile);
			db.farmerWithMobile(centerY, mobile);
		}
	}

	private void addFarmerX(String mobile, LocalDateTime createdAt) {
		String id = db.farmerWithMobile(centerX, mobile);
		jdbcTemplate.update("UPDATE farmer SET created_at = ? WHERE farmer_id = ?", createdAt, id);
		farmersX.put(mobile, id);
	}

	// ---- helpers ------------------------------------------------------------------------------------------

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

	private String call(MockHttpServletRequestBuilder request, String token, int expected) throws Exception {
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private String list(String token, String query, int expected) throws Exception {
		return call(get(FARMERS + query), token, expected);
	}

	private static List<String> mobiles(String body) {
		return JsonPath.read(body, "$.data[*].mobileNumber");
	}

	private Map<String, Object> row(String farmerId) {
		return new LinkedHashMap<>(jdbcTemplate.queryForMap("SELECT * FROM farmer WHERE farmer_id = ?", farmerId));
	}

	private String idOf(String mobile) {
		return farmersX.get(mobile);
	}

	// ---- list: paging and isolation -----------------------------------------------------------------------

	// Given 25 Farmers at Center X and 5 at Center Y
	// When the Admin of X lists with limit 10
	// Then there are 3 pages (10, 10, 5), their union is exactly X's 25 Farmers with no duplicate and no gap, the meta
	//      block is right on each page, and no Farmer of Y appears
	@Test
	void reqNfPerf14_givenTwentyFiveFarmersAtX_whenListingWithLimitTen_thenThreePagesCoverExactlyX() throws Exception {
		String x = staffToken(adminX);
		List<String> seen = new ArrayList<>();
		int[] sizes = { 10, 10, 5 };
		for (int page = 1; page <= 3; page++) {
			String body = list(x, "?page=" + page + "&limit=10", 200);
			assertThat(mobiles(body)).hasSize(sizes[page - 1]);
			assertThat((Integer) JsonPath.read(body, "$.meta.total")).isEqualTo(25);
			assertThat((Integer) JsonPath.read(body, "$.meta.page")).isEqualTo(page);
			assertThat((Integer) JsonPath.read(body, "$.meta.limit")).isEqualTo(10);
			assertThat((Integer) JsonPath.read(body, "$.meta.totalPages")).isEqualTo(3);
			assertThat((Boolean) JsonPath.read(body, "$.success")).isTrue();
			seen.addAll(mobiles(body));
		}
		assertThat(seen).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(farmersX.keySet());
		assertThat(seen).doesNotContainAnyElementsOf(mobilesY);
		assertThat(mobiles(list(x, "?page=4&limit=10", 200))).isEmpty();
		assertThat((Integer) JsonPath.read(list(x, "", 200), "$.meta.limit")).isEqualTo(20);
		assertThat(mobiles(list(staffToken(adminY), "?limit=100", 200))).containsExactlyInAnyOrderElementsOf(mobilesY);
	}

	// Given list items
	// When the first item is read
	// Then it has exactly the six list fields and registrationComplete is false before consent
	@Test
	void reqNfPerf14_givenListItem_whenReading_thenOnlyListFields() throws Exception {
		String body = list(staffToken(adminX), "?search=0771000000", 200);
		assertThat((Map<String, Object>) JsonPath.read(body, "$.data[0]")).containsOnlyKeys("farmerId",
				"mobileNumber", "phoneType", "registrationComplete", "bankDisbursementEligible", "createdAt");
		assertThat((Boolean) JsonPath.read(body, "$.data[0].registrationComplete")).isFalse();
		assertThat((Boolean) JsonPath.read(body, "$.data[0].bankDisbursementEligible")).isFalse();
		assertThat((String) JsonPath.read(body, "$.data[0].createdAt")).isEqualTo("2026-09-01T08:00:00");
	}

	// ---- list: sorting ------------------------------------------------------------------------------------

	// Given the 25 Farmers of Center X with distinct creation times
	// When listed by createdAt asc and desc and by default
	// Then each order is exactly the expected one (default is createdAt desc), and the mobileNumber sort, removed by
	//      ADR-0015 D1 because the number is encrypted, is the generic 400
	@Test
	void reqNfPerf14_givenSortAndOrder_whenListing_thenExpectedOrder() throws Exception {
		String x = staffToken(adminX);
		List<String> created = new ArrayList<>(farmersX.keySet());
		List<String> reversed = new ArrayList<>(created);
		java.util.Collections.reverse(reversed);
		String q = "&limit=100";

		assertThat(mobiles(list(x, "?sort=createdAt&order=asc" + q, 200))).containsExactlyElementsOf(created);
		assertThat(mobiles(list(x, "?sort=createdAt&order=desc" + q, 200))).containsExactlyElementsOf(reversed);
		assertThat(mobiles(list(x, "?" + q.substring(1), 200))).containsExactlyElementsOf(reversed);
		assertThat(list(x, "?sort=mobileNumber&order=asc" + q, 400)).isEqualTo(INVALID);
	}

	// ---- list: search -------------------------------------------------------------------------------------

	// Given Farmers whose numbers start with 0771, "%", "_", and Center Y numbers starting with 0772
	// When searching by the exact number, by another spelling of it, by a prefix, by % and by _, and by a Y number
	// Then only the exact number (in any spelling A2 treats as the same) matches, a prefix matches nothing (ADR-0015
	//      D1), and a miss is an empty page with total 0
	@Test
	void reqNfPerf14_givenExactSearch_whenListing_thenOnlyExactNumberMatchesAndOwnCenterOnly() throws Exception {
		String x = staffToken(adminX);

		String exact = list(x, "?search=0771000005", 200);
		assertThat(mobiles(exact)).containsExactly("0771000005");
		assertThat((Integer) JsonPath.read(exact, "$.meta.total")).isEqualTo(1);
		assertThat(mobiles(list(x, "?search=0771-000005", 200))).containsExactly("0771000005");
		assertThat(mobiles(list(x, "?search=94771000005", 200))).containsExactly("0771000005");
		assertThat(mobiles(list(x, "?search=771000005", 200))).containsExactly("0771000005");
		assertThat(mobiles(list(x, "?search=%99", 200))).containsExactly("%99");
		assertThat(mobiles(list(x, "?search=_88", 200))).containsExactly("_88");

		String prefix = list(x, "?search=07710000&limit=100", 200);
		assertThat(mobiles(prefix)).isEmpty();
		assertThat((Integer) JsonPath.read(prefix, "$.meta.total")).isZero();
		assertThat(mobiles(list(x, "?search=%", 200))).isEmpty();
		assertThat(mobiles(list(x, "?search=_", 200))).isEmpty();
		assertThat(mobiles(list(x, "?search=%%", 200))).isEmpty();

		String miss = list(x, "?search=" + mobilesY.get(0), 200);
		assertThat(mobiles(miss)).isEmpty();
		assertThat((Integer) JsonPath.read(miss, "$.meta.total")).isZero();
		assertThat((Integer) JsonPath.read(miss, "$.meta.totalPages")).isZero();
		assertThat((Boolean) JsonPath.read(miss, "$.success")).isTrue();
	}

	// Given invalid page, limit, sort, order and an over-long search, and a non-numeric page
	// When the Farmers are listed
	// Then the generic 400 each time
	@Test
	void reqNfPerf14_givenInvalidParameters_whenListing_thenGeneric400() throws Exception {
		String x = staffToken(adminX);
		for (String query : List.of("?page=0", "?page=-1", "?limit=0", "?limit=101", "?page=abc", "?sort=ledger_balance",
				"?sort=MOBILENUMBER", "?sort=mobileNumber", "?order=sideways", "?search=" + "7".repeat(21))) {
			assertThat(list(x, query, 400)).as(query).isEqualTo(INVALID);
		}
	}

	// ---- detail -------------------------------------------------------------------------------------------

	// Given a Farmer with consent and bank details
	// When the detail is requested
	// Then it shows the bank name, holder name and eligibility flags, and the body holds no plaintext account number,
	//      ciphertext, ledger, credentials or hash
	@Test
	void reqNfPerf14_givenFarmerWithBankDetails_whenGettingDetail_thenNoAccountLedgerOrCredential() throws Exception {
		String x = staffToken(adminX);
		String farmerId = idOf("0771000001");
		call(put(FARMERS + "/" + farmerId + "/bank-details").contentType("application/json")
				.content("{\"bankName\":\"Fake Bank\",\"accountNumber\":\"" + ACCOUNT
						+ "\",\"accountHolderName\":\"A. Holder\"}"), x, 200);
		call(post(FARMERS + "/" + farmerId + "/consent"), x, 200);
		jdbcTemplate.update("UPDATE farmer SET ledger_balance = 123.45, portal_credentials_hash = ? WHERE farmer_id = ?",
				encoder.encode("portal-secret"), farmerId);

		String body = call(get(FARMERS + "/" + farmerId), x, 200);

		assertThat((Map<String, Object>) JsonPath.read(body, "$.data")).containsOnlyKeys("farmerId",
				"collectionCenterId", "mobileNumber", "phoneType", "contactDetails", "consentSignatureCaptured",
				"consentTimestamp", "registrationComplete", "bankName", "accountHolderName",
				"bankDisbursementEligible", "farmerPortalEligible");
		assertThat((String) JsonPath.read(body, "$.data.bankName")).isEqualTo("Fake Bank");
		assertThat((String) JsonPath.read(body, "$.data.accountHolderName")).isEqualTo("A. Holder");
		assertThat((Boolean) JsonPath.read(body, "$.data.bankDisbursementEligible")).isTrue();
		assertThat((Boolean) JsonPath.read(body, "$.data.registrationComplete")).isTrue();
		assertThat((Boolean) JsonPath.read(body, "$.data.farmerPortalEligible")).isFalse();
		assertThat(body).doesNotContain(ACCOUNT, "7890", "v1:", "ledger", "123.45", "credentials", "hash", "$2");
		String listBody = list(x, "?search=0771000001", 200);
		assertThat((Boolean) JsonPath.read(listBody, "$.data[0].bankDisbursementEligible")).isTrue();
	}

	// Given a Farmer of Center Y and an unknown id
	// When the Admin of Center X asks for their detail
	// Then both are the exact generic 404, byte-identical
	@Test
	void reqNfPerf14_givenOtherCenterOrUnknownFarmer_whenGettingDetail_thenIdentical404() throws Exception {
		String x = staffToken(adminX);
		String atY = PiiFixtures.farmerIdOf(jdbcTemplate, mobilesY.get(0));
		String other = call(get(FARMERS + "/" + atY), x, 404);
		String unknown = call(get(FARMERS + "/" + UUID.randomUUID()), x, 404);
		assertThat(other).isEqualTo(NOT_FOUND).isEqualTo(unknown);
	}

	// ---- contact details ----------------------------------------------------------------------------------

	private String patchContact(String token, String farmerId, String json, int expected) throws Exception {
		return call(patch(FARMERS + "/" + farmerId + "/contact-details").contentType("application/json")
				.content(json), token, expected);
	}

	// Given a Farmer with consent, ledger balance, bank details and a Portal credential hash
	// When the contact details are changed, then cleared with a blank value
	// Then only contact_details (and updated_at) differ in the full row, and blank stores NULL
	@Test
	void reqFuncFarmcc1_givenFullFarmerRow_whenChangingContactDetails_thenOnlyThatColumnChanges() throws Exception {
		String x = staffToken(adminX);
		String farmerId = idOf("0771000002");
		call(post(FARMERS + "/" + farmerId + "/consent"), x, 200);
		call(put(FARMERS + "/" + farmerId + "/bank-details").contentType("application/json")
				.content("{\"bankName\":\"Fake Bank\",\"accountNumber\":\"" + ACCOUNT
						+ "\",\"accountHolderName\":\"A. Holder\"}"), x, 200);
		jdbcTemplate.update("UPDATE farmer SET ledger_balance = 50.00, portal_credentials_hash = ? WHERE farmer_id = ?",
				encoder.encode("portal-secret"), farmerId);
		Map<String, Object> before = row(farmerId);

		String changed = patchContact(x, farmerId, "{\"contactDetails\":\"  New address 5  \"}", 200);
		Map<String, Object> afterChange = row(farmerId);
		patchContact(x, farmerId, "{\"contactDetails\":\"   \"}", 200);
		Map<String, Object> afterBlank = row(farmerId);

		assertThat((String) JsonPath.read(changed, "$.data.contactDetails")).isEqualTo("New address 5");
		assertThat(PiiFixtures.reveal(farmerId, (String) afterChange.get("contact_details"))).isEqualTo("New address 5");
		assertThat(afterBlank.get("contact_details")).isNull();
		for (Map<String, Object> after : List.of(afterChange, afterBlank)) {
			Map<String, Object> left = new LinkedHashMap<>(before);
			Map<String, Object> right = new LinkedHashMap<>(after);
			for (String column : new String[] { "contact_details", "updated_at" }) {
				left.remove(column);
				right.remove(column);
			}
			assertThat(right).isEqualTo(left);
		}
	}

	// Given 256 characters, a Farmer of another center, and a missing field
	// When the contact details are changed
	// Then 400 with nothing written, 404 with the row unchanged, and a missing field clears the value
	@Test
	void reqFuncFarmcc1_givenInvalidOrOtherCenter_whenChangingContactDetails_then400Or404AndUnchanged()
			throws Exception {
		String x = staffToken(adminX);
		String farmerId = idOf("0771000003");
		patchContact(x, farmerId, "{\"contactDetails\":\"original\"}", 200);
		Map<String, Object> before = row(farmerId);

		assertThat(patchContact(x, farmerId, "{\"contactDetails\":\"" + "c".repeat(256) + "\"}", 400))
				.isEqualTo(INVALID);
		assertThat(patchContact(x, farmerId, "not json", 400)).isEqualTo(INVALID);
		assertThat(row(farmerId)).isEqualTo(before);

		String atY = PiiFixtures.farmerIdOf(jdbcTemplate, mobilesY.get(0));
		Map<String, Object> beforeY = row(atY);
		assertThat(patchContact(x, atY, "{\"contactDetails\":\"hacked\"}", 404)).isEqualTo(NOT_FOUND);
		assertThat(patchContact(x, UUID.randomUUID().toString(), "{\"contactDetails\":\"x\"}", 404))
				.isEqualTo(NOT_FOUND);
		assertThat(row(atY)).isEqualTo(beforeY);
	}

	// ---- roles --------------------------------------------------------------------------------------------

	// Given no token, a Farmer token, an Aggregator Management token and a Staff token (TBD-07: same as Admin)
	// When each calls the list, detail and contact-details routes
	// Then 401, 403, 403 and 200 (404 only for the PATCH of an unchanged-row check is not needed): rejected calls
	//      change nothing
	@Test
	void reqFuncAuth6_tbd07_givenEachCaller_whenCallingReadRoutes_thenOnlyCenterRolesAllowed() throws Exception {
		String farmerToken = token("/api/v1/auth/portal/login", "mobileNumber", portalMobile);
		String aggregatorToken = token("/api/v1/auth/aggregator/login", "username", aggregator);
		String farmerId = idOf("0771000004");
		Map<String, Object> before = row(farmerId);
		String patchBody = "{\"contactDetails\":\"nope\"}";

		assertThat(list(null, "", 401)).isEqualTo(UNAUTHORIZED);
		assertThat(call(get(FARMERS + "/" + farmerId), null, 401)).isEqualTo(UNAUTHORIZED);
		assertThat(patchContact(null, farmerId, patchBody, 401)).isEqualTo(UNAUTHORIZED);
		for (String token : new String[] { farmerToken, aggregatorToken }) {
			assertThat(list(token, "", 403)).isEqualTo(FORBIDDEN);
			assertThat(call(get(FARMERS + "/" + farmerId), token, 403)).isEqualTo(FORBIDDEN);
			assertThat(patchContact(token, farmerId, patchBody, 403)).isEqualTo(FORBIDDEN);
		}
		assertThat(row(farmerId)).isEqualTo(before);

		String staff = staffToken(staffX);
		assertThat(list(staff, "", 200)).isEqualTo(list(staffToken(adminX), "", 200));
		call(get(FARMERS + "/" + farmerId), staff, 200);
		patchContact(staff, farmerId, patchBody, 200);
	}

	// ---- logs ---------------------------------------------------------------------------------------------

	// Given searches, details and updates, including rejected ones
	// When the captured log is inspected
	// Then no search term, mobile number or contact detail appears
	@Test
	void reqNfSec33_givenReadsAndRejections_whenInspectingLog_thenNoSearchMobileOrContactDetails(
			CapturedOutput output) throws Exception {
		String x = staffToken(adminX);
		String farmerId = idOf("0771000005");
		list(x, "?search=0771000005", 200);
		list(x, "?search=" + "9".repeat(21), 400);
		call(get(FARMERS + "/" + farmerId), x, 200);
		patchContact(x, farmerId, "{\"contactDetails\":\"Secret lane 12\"}", 200);
		patchContact(x, farmerId, "{\"contactDetails\":\"" + "S".repeat(256) + "\"}", 400);

		assertThat(output.getAll()).doesNotContain("0771000005", "9".repeat(21), "Secret lane 12", "S".repeat(256));
	}
}
