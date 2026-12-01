package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.db.PiiFixtures;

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
 * POST /api/v1/disbursements on a real MySQL 8.4 with the real service, repository and the real login flow, so the
 * tokens are real JWTs (REQ-FUNC-DISB.1, .2, .11; INV-04, INV-05; ADR-0005 G5). @Transactional: every test rolls back,
 * the shared container stays empty. Fake values only.
 * Traceability (SRS Appendix F): TC-BB-DISB-01, TC-BB-DISB-02, TC-BB-DISB-11.
 */
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class DisbursementIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Test-Pass-4242";
	private static final String INVALID = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\","
			+ "\"meta\":null}";
	private static final String NOT_BANK_ELIGIBLE = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Farmer is not eligible for Bank Disbursement\",\"meta\":null}";
	private static final String INSUFFICIENT = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Disbursement amount exceeds available Ledger balance\",\"meta\":null}";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\","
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
	private String center;
	private String adminId;
	private String adminToken;

	@BeforeEach
	void setUp() throws Exception {
		db = new DbFixtures(jdbcTemplate);
		center = db.center();
		adminId = db.staffWithLogin(center, unique("admin-"), "ADMIN", encoder.encode(PASSWORD));
		adminToken = login(adminId);
	}

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private String usernameOf(String staffId) {
		return jdbcTemplate.queryForObject("SELECT username FROM collection_center_staff WHERE staff_id = ?",
				String.class, staffId);
	}

	private String login(String staffId) throws Exception {
		String body = mockMvc.perform(post("/api/v1/auth/staff/login").contentType("application/json")
				.content("{\"username\":\"" + usernameOf(staffId) + "\",\"password\":\"" + PASSWORD + "\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private String farmerWithBalance(String centerId, String balance) {
		return db.farmerWithBalance(centerId, balance);
	}

	private void putBankDetails(String farmerId) {
		jdbcTemplate.update("UPDATE farmer SET bank_name = ?, bank_account_number = 'v1:fake', "
				+ "bank_account_holder_name = ? WHERE farmer_id = ?", PiiFixtures.cipher(farmerId, "Test Bank"),
				PiiFixtures.cipher(farmerId, "Test Holder"), farmerId);
	}

	private static String body(String farmerId, String method, String amount, String frequency) {
		return "{\"farmerId\":\"" + farmerId + "\",\"method\":\"" + method + "\",\"amount\":" + amount
				+ ",\"date\":\"2026-10-24\",\"frequencyContext\":\"" + frequency + "\"}";
	}

	private String send(String content, String token, int expected) throws Exception {
		MockHttpServletRequestBuilder request = post("/api/v1/disbursements").contentType("application/json")
				.header("Idempotency-Key", UUID.randomUUID().toString())
				.content(content);
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private int disbursementCount(String farmerId) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM disbursement WHERE farmer_id = ?", Integer.class,
				farmerId);
	}

	private int ledgerEntryCount(String farmerId) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ledger_entry WHERE farmer_id = ?", Integer.class,
				farmerId);
	}

	private BigDecimal balance(String farmerId) {
		return jdbcTemplate.queryForObject("SELECT ledger_balance FROM farmer WHERE farmer_id = ?", BigDecimal.class,
				farmerId);
	}

	// Given a Farmer with a balance of 100.00 and bank details
	// When the Admin creates a BANK Disbursement of 40
	// Then 201 with status INITIATED, the Admin as initiator, a scale-2 amount and no Proof of Payment reference, and the
	//      Farmer's balance and ledger entry count are unchanged (DISB.1 Gherkin)
	@Test
	void reqFuncDisb1_givenFarmerWithBalance_whenAdminCreates_then201InitiatedAndLedgerUnchanged() throws Exception {
		String farmer = farmerWithBalance(center, "100.00");
		putBankDetails(farmer);

		String json = send(body(farmer, "BANK", "40", "MONTHLY"), adminToken, 201);

		Map<String, Object> data = JsonPath.read(json, "$.data");
		assertThat(data).containsOnlyKeys("disbursementId", "farmerId", "initiatingStaffId", "method", "amount", "date",
				"frequencyContext", "status");
		assertThat(json).contains("\"status\":\"INITIATED\"", "\"amount\":40.00", "\"method\":\"BANK\"",
				"\"date\":\"2026-10-24\"", "\"frequencyContext\":\"MONTHLY\"");
		assertThat((String) JsonPath.read(json, "$.data.initiatingStaffId")).isEqualTo(adminId);
		assertThat((String) JsonPath.read(json, "$.data.farmerId")).isEqualTo(farmer);
		assertThat(jdbcTemplate.queryForObject("SELECT status FROM disbursement WHERE disbursement_id = ?",
				String.class, (String) JsonPath.read(json, "$.data.disbursementId"))).isEqualTo("INITIATED");
		assertThat(jdbcTemplate.queryForObject("SELECT proof_of_payment_file_ref FROM disbursement WHERE farmer_id = ?",
				String.class, farmer)).isNull();
		assertThat(balance(farmer)).isEqualByComparingTo("100.00");
		assertThat(ledgerEntryCount(farmer)).isZero();
	}

	// Given a Farmer with no bank details
	// When the Admin asks for BANK and then for CASH
	// Then BANK is 400 with the exact body and no row; CASH is 201 (DISB.2 Gherkin)
	@Test
	void reqFuncDisb2_givenFarmerWithoutBankDetails_whenBankThenCash_then400ThenCreated() throws Exception {
		String farmer = farmerWithBalance(center, "100.00");

		assertThat(send(body(farmer, "BANK", "10.00", "MONTHLY"), adminToken, 400)).isEqualTo(NOT_BANK_ELIGIBLE);
		assertThat(disbursementCount(farmer)).isZero();

		send(body(farmer, "CASH", "10.00", "MONTHLY"), adminToken, 201);
		assertThat(disbursementCount(farmer)).isEqualTo(1);
		assertThat(balance(farmer)).isEqualByComparingTo("100.00");
	}

	// Given a Farmer with bank details
	// When the Admin asks for BANK
	// Then 201
	@Test
	void reqFuncDisb2_givenFarmerWithBankDetails_whenBank_then201() throws Exception {
		String farmer = farmerWithBalance(center, "100.00");
		putBankDetails(farmer);

		send(body(farmer, "BANK", "10.00", "MONTHLY"), adminToken, 201);

		assertThat(disbursementCount(farmer)).isEqualTo(1);
	}

	// Given a Farmer with 100.00
	// When the Admin asks for 100.01, and then for exactly 100.00
	// Then the first is 409 with the exact body and no row; the second is 201 (the boundary is inclusive) and the
	//      balance is still 100.00
	@Test
	void invariant4_givenBalance_whenAmountOverThenEqual_then409ThenCreatedAndBalanceUnchanged() throws Exception {
		String farmer = farmerWithBalance(center, "100.00");

		assertThat(send(body(farmer, "CASH", "100.01", "MONTHLY"), adminToken, 409)).isEqualTo(INSUFFICIENT);
		assertThat(disbursementCount(farmer)).isZero();

		send(body(farmer, "CASH", "100.00", "MONTHLY"), adminToken, 201);
		assertThat(disbursementCount(farmer)).isEqualTo(1);
		assertThat(balance(farmer)).isEqualByComparingTo("100.00");
		assertThat(ledgerEntryCount(farmer)).isZero();
	}

	// Given a Farmer of another Collection Center, and an unknown id
	// When this center's Admin creates a CASH or a BANK Disbursement for them
	// Then 404 "Resource not found" for all four (ADR-0005 G5), and no row
	@Test
	void reqFuncDisb1_givenForeignOrUnknownFarmer_whenAdminCreates_thenIdentical404() throws Exception {
		String foreign = farmerWithBalance(db.center(), "100.00");
		putBankDetails(foreign);

		assertThat(send(body(foreign, "CASH", "10.00", "MONTHLY"), adminToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(send(body(foreign, "BANK", "10.00", "MONTHLY"), adminToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(send(body("no-such-farmer", "CASH", "10.00", "MONTHLY"), adminToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(send(body("no-such-farmer", "BANK", "10.00", "MONTHLY"), adminToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(disbursementCount(foreign)).isZero();
	}

	// Given a Staff token, a Farmer-less request and no token
	// When posting
	// Then 403 with the exact body for Staff (no row), and 401 with the exact body without a token
	@Test
	void reqFuncAuth6_tbd07_givenStaffOrNoToken_whenPosting_then403Or401() throws Exception {
		String farmer = farmerWithBalance(center, "100.00");
		String staffId = db.staffWithLogin(center, unique("staff-"), "STAFF", encoder.encode(PASSWORD));
		String staffToken = login(staffId);

		assertThat(send(body(farmer, "CASH", "10.00", "MONTHLY"), staffToken, 403)).isEqualTo(FORBIDDEN);
		assertThat(send(body(farmer, "CASH", "10.00", "MONTHLY"), null, 401)).isEqualTo(UNAUTHORIZED);
		assertThat(disbursementCount(farmer)).isZero();
	}

	// Given malformed JSON, an unknown method, an unknown frequency, a bad date, and invalid amounts or ids
	// When the Admin posts them
	// Then each is 400 "Invalid request" with the exact body, and no row
	@Test
	void reqFuncDisb1_givenMalformedOrInvalidBodies_whenAdminPosts_then400InvalidRequest() throws Exception {
		String farmer = farmerWithBalance(center, "100.00");
		String[] bad = { "{not json", "", "[]", body(farmer, "CHEQUE", "10.00", "MONTHLY"),
				body(farmer, "CASH", "10.00", "DAILY"), body(farmer, "CASH", "10.001", "MONTHLY"),
				body(farmer, "CASH", "0", "MONTHLY"), body(farmer, "CASH", "-5.00", "MONTHLY"),
				body(farmer, "CASH", "10000000000000.00", "MONTHLY"), body(farmer, "CASH", "\"abc\"", "MONTHLY"),
				body(farmer, "CASH", "null", "MONTHLY"), body(" ", "CASH", "10.00", "MONTHLY"),
				body(farmer, "CASH", "10.00", "MONTHLY").replace("2026-10-24", "24/10/2026"),
				body(farmer, "CASH", "10.00", "MONTHLY").replace("\"date\":\"2026-10-24\",", "") };
		for (String content : bad) {
			assertThat(send(content, adminToken, 400)).as(content).isEqualTo(INVALID);
		}
		assertThat(disbursementCount(farmer)).isZero();
	}

	// Given two centers, one set to WEEKLY and one left at the default MONTHLY, each with a Farmer
	// When each Admin posts both cadences
	// Then each center accepts only its own cadence (DISB.11 Gherkin, data and read side), the other is 400
	@Test
	void reqFuncDisb11_givenTwoCentersWithDifferentCadences_whenPosting_thenEachAcceptsOnlyItsOwn() throws Exception {
		String weeklyCenter = db.center();
		jdbcTemplate.update("UPDATE collection_center SET disbursement_frequency = 'WEEKLY' "
				+ "WHERE collection_center_id = ?", weeklyCenter);
		String weeklyAdmin = login(db.staffWithLogin(weeklyCenter, unique("admin-"), "ADMIN",
				encoder.encode(PASSWORD)));
		String weeklyFarmer = farmerWithBalance(weeklyCenter, "50.00");
		String monthlyFarmer = farmerWithBalance(center, "50.00");

		assertThat(send(body(weeklyFarmer, "CASH", "5.00", "MONTHLY"), weeklyAdmin, 400)).isEqualTo(INVALID);
		assertThat(send(body(weeklyFarmer, "CASH", "5.00", "WEEKLY"), weeklyAdmin, 201))
				.contains("\"frequencyContext\":\"WEEKLY\"");
		assertThat(send(body(monthlyFarmer, "CASH", "5.00", "WEEKLY"), adminToken, 400)).isEqualTo(INVALID);
		assertThat(send(body(monthlyFarmer, "CASH", "5.00", "MONTHLY"), adminToken, 201))
				.contains("\"frequencyContext\":\"MONTHLY\"");
		assertThat(disbursementCount(weeklyFarmer)).isEqualTo(1);
		assertThat(disbursementCount(monthlyFarmer)).isEqualTo(1);
	}

	// Given a center created without naming a cadence (existing and new centers, V13)
	// When reading its stored cadence
	// Then it is MONTHLY (TBD-28)
	@Test
	void reqFuncDisb11_givenNewCenter_whenReadingStoredCadence_thenMonthly() {
		assertThat(jdbcTemplate.queryForObject("SELECT disbursement_frequency FROM collection_center "
				+ "WHERE collection_center_id = ?", String.class, center)).isEqualTo("MONTHLY");
	}
}
