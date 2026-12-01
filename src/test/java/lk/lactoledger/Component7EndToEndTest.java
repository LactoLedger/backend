package lk.lactoledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.disbursement.DisbursementTestSupport;
import lk.lactoledger.disbursement.ProofStorageProperties;
import lk.lactoledger.farmer.MutableClock;
import lk.lactoledger.notification.SmsTestSupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Component 7 end to end through HTTP and the real login flow, no service mocks, only the fake SMS gateway: Farmer Portal
 * login, receipts, profile, the dashboard and its isolation, cross-Farmer rejection, Inquiry submission, the inbox
 * isolation between two Collection Centers, the reply and its SMS, the Farmer's view of the reply, the gateway failure,
 * the role matrix and the log hygiene (REQ-FUNC-PORTAL.1 to .10; REQ-FUNC-SMS.4 to .7; Invariants 6 and 9).
 * <p>
 * Not @Transactional: the Inquiry-reply SMS is an AFTER_COMMIT listener and only fires on a real commit, so the class
 * deletes what it created. What is seeded and not done over HTTP: the Collection Centers, their Staff and Admins and the
 * Aggregator (DbFixtures), the Farmer Portal credentials of the Farmers (TBD-20: no endpoint issues them yet), and the
 * Inquiry of a FEATURE_PHONE Farmer (that Farmer cannot log in to submit one). The Clock is a settable test clock moved
 * between phases, so the Intakes land in different months through the REAL Intake endpoint; every phase logs in again.
 * <p>
 * Hand calculation (PRICING_* test values; payout = volume x 90.00 x fat multiplier x SNF multiplier; SNF = LR/4 +
 * 0.22 x Fat + 0.72): measurement M1 (LR 30, Fat 4.0) gives SNF 9.10, multipliers 1.08 and 1.05, so 102.06 per liter;
 * M2 (LR 28, Fat 3.0) gives SNF 8.38, multipliers 0.95 and 0.97, so 82.935 per liter.
 * <pre>
 * Farmer A    Aug 10: 10 L M1 = 1020.60 (balance 1020.60)
 *             Sep 12: 20 L M1 = 2041.20 (3061.80); 10 L M2 = 829.35 (3891.15)
 *             Sep 20/25: Disbursements of 500.00 and 300.00, both confirmed (balance 3091.15)
 *             Oct 15: the 300.00 one is flagged and reversed (3391.15); 5 L M1 = 510.30 (3901.45)
 * Dashboard   May Jun Jul: zero, null averages.  Aug: 10.00 L, Fat 4.00, SNF 9.10, earned 1020.60.
 *             Sep: 30.00 L, Fat (4.00+3.00)/2 = 3.50, SNF (9.10+8.38)/2 = 8.74, earned 2870.55, paid 800.00.
 *             Oct: 5.00 L, Fat 4.00, SNF 9.10, earned 510.30, paid 0.00, reversed 300.00 (a 400.00 INITIATED row counts nowhere).
 * Farmer B    Aug 10: 10 L M2 = 829.35.   Farmer C (Center Y)  Aug 10: 10 L M1 = 1020.60.
 * </pre>
 * Traceability (SRS Appendix F): TC-BB-PORTAL-01 to -10, TC-WB-PORTAL-01 to -03, TC-BB-SMS-04 to -07.
 */
@AutoConfigureMockMvc
@Import(Component7EndToEndTest.ClockConfig.class)
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class Component7EndToEndTest extends AbstractMySqlIntegrationTest {

	@TestConfiguration
	static class ClockConfig {
		@Bean
		@Primary
		MutableClock component7Clock() {
			return new MutableClock(Instant.parse("2026-08-10T09:00:00Z"));
		}
	}

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String JSON_TYPE = "application/json";
	private static final byte[] PDF = DisbursementTestSupport.PDF_TEXT.getBytes(StandardCharsets.UTF_8);
	private static final String NOT_AUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Not authorized to access this resource\",\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\",\"meta\":null}";
	private static final String INVALID = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\",\"meta\":null}";
	private static final String ALREADY_REPLIED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Inquiry already replied\",\"meta\":null}";
	private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
			.build();

	private static final String TEXT_A = "A-question-9c1d";
	private static final String TEXT_B = "B-question-4f2e";
	private static final String TEXT_C = "C-question-7a3b";
	private static final String REPLY_A = "Reply-to-A-7e2f";
	private static final String REPLY_B = "Reply-to-B-5d8c";
	private static final String REPLY_F = "Reply-to-F-1b6a";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private MutableClock clock;
	@Autowired
	private ProofStorageProperties proofProperties;
	@Autowired
	@Qualifier("notificationExecutor")
	private ThreadPoolTaskExecutor notificationExecutor;

	private Path storageDir;
	private Set<String> filesBefore;
	private DbFixtures db;
	private final List<String> centers = new ArrayList<>();
	private final List<String> farmers = new ArrayList<>();
	private final List<String> tokensSeen = new ArrayList<>();

	private String centerX;
	private String centerY;
	private String adminXName;
	private String staffXName;
	private String adminYName;
	private String staffYName;
	private String aggregatorName;
	private String farmerA;
	private String farmerB;
	private String farmerC;
	private String farmerF;
	private String mobileA;
	private String mobileB;
	private String mobileC;
	private String mobileF;
	private String adminX;
	private String staffX;
	private String adminY;
	private String staffY;
	private String aggregator;
	private String tokenA;
	private String tokenB;
	private String tokenC;

	@BeforeEach
	void setUp() {
		storageDir = Path.of(proofProperties.storageDir()).toAbsolutePath().normalize();
		filesBefore = DisbursementTestSupport.storedFiles(storageDir);
		db = new DbFixtures(jdbcTemplate);
	}

	@AfterEach
	void cleanUp() throws Exception {
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		fakeSmsGateway.release();
		for (String farmer : farmers) {
			SmsTestSupport.deleteReceiptsOfFarmer(jdbcTemplate, farmer);
			jdbcTemplate.update("DELETE FROM ledger_entry WHERE farmer_id = ?", farmer);
			jdbcTemplate.update("DELETE FROM inquiry WHERE farmer_id = ?", farmer);
			jdbcTemplate.update("DELETE FROM disbursement WHERE farmer_id = ? AND reversal_of_disbursement_id IS NOT NULL",
					farmer);
			jdbcTemplate.update("DELETE FROM disbursement WHERE farmer_id = ?", farmer);
			jdbcTemplate.update("DELETE FROM intake_idempotency_key WHERE collection_center_id IN (SELECT collection_center_id FROM farmer WHERE farmer_id = ?)", farmer);
			jdbcTemplate.update("DELETE FROM milk_intake_record WHERE farmer_id = ?", farmer);
			jdbcTemplate.update("DELETE FROM farmer_portal_session WHERE farmer_id = ?", farmer);
			jdbcTemplate.update("DELETE FROM farmer WHERE farmer_id = ?", farmer);
		}
		jdbcTemplate.update("DELETE FROM aggregator_management_official WHERE username = ?", aggregatorName);
		for (String center : centers) {
			jdbcTemplate.update("DELETE FROM collection_center_staff WHERE collection_center_id = ?", center);
			jdbcTemplate.update("DELETE FROM collection_center WHERE collection_center_id = ?", center);
		}
		for (String name : DisbursementTestSupport.newFiles(storageDir, filesBefore)) {
			Files.deleteIfExists(storageDir.resolve(name));
		}
	}

	// ---- helpers ------------------------------------------------------------------------------------------

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private static String mobile() {
		return "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
	}

	private void at(String instant) {
		clock.set(Instant.parse(instant));
	}

	private String token(String path, String key, String identity) throws Exception {
		String json = "{\"" + key + "\":\"" + identity + "\",\"password\":\"" + PASSWORD + "\"}";
		String body = mockMvc.perform(post(path).contentType(JSON_TYPE).content(json)).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		String token = JsonPath.read(body, "$.data.token");
		tokensSeen.add(token);
		return token;
	}

	private String staffToken(String username) throws Exception {
		return token("/api/v1/auth/staff/login", "username", username);
	}

	private String farmerToken(String mobileNumber) throws Exception {
		return token("/api/v1/auth/portal/login", "mobileNumber", mobileNumber);
	}

	/** Every phase starts with fresh tokens, because the Clock has moved. */
	private void loginStaff() throws Exception {
		adminX = staffToken(adminXName);
		staffX = staffToken(staffXName);
		adminY = staffToken(adminYName);
		staffY = staffToken(staffYName);
		aggregator = token("/api/v1/auth/aggregator/login", "username", aggregatorName);
	}

	private void loginFarmers() throws Exception {
		tokenA = farmerToken(mobileA);
		tokenB = farmerToken(mobileB);
		tokenC = farmerToken(mobileC);
	}

	private String call(org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder<?> request,
			String token, int expected) throws Exception {
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private static String centerOf(String token) {
		return JsonPath.read(new String(Base64.getUrlDecoder().decode(token.split("\\.")[1])), "$.collectionCenterId");
	}

	private String register(String adminToken, String mobileNumber, String phoneType, String hash) throws Exception {
		String body = call(post("/api/v1/farmers").contentType(JSON_TYPE)
				.content("{\"mobileNumber\":\"" + mobileNumber + "\",\"phoneType\":\"" + phoneType + "\"}"), adminToken,
				201);
		String farmerId = JsonPath.read(body, "$.data.farmerId");
		farmers.add(farmerId);
		call(post("/api/v1/farmers/" + farmerId + "/consent"), adminToken, 200);
		jdbcTemplate.update("UPDATE farmer SET portal_credentials_hash = ? WHERE farmer_id = ?", hash, farmerId);
		return farmerId;
	}

	/** A real Intake; waits for the SMS Receipt so its delivery time is the one of this phase. */
	private void intake(String adminToken, String farmerId, String volume, String lr, String fat, String payout)
			throws Exception {
		String body = call(post("/api/v1/intakes").header("Idempotency-Key", java.util.UUID.randomUUID().toString()).contentType(JSON_TYPE).content("{\"farmerId\":\"" + farmerId
				+ "\",\"collectionCenterId\":\"" + centerOf(adminToken) + "\",\"volumeLiters\":" + volume + ",\"lr\":"
				+ lr + ",\"fatPercent\":" + fat + "}"), adminToken, 201);
		assertThat(new BigDecimal(JsonPath.read(body, "$.data.payoutAmount").toString())).isEqualByComparingTo(payout);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
	}

	private String disbursement(String adminToken, String farmerId, String amount, String date) throws Exception {
		String body = call(post("/api/v1/disbursements").contentType(JSON_TYPE)
				.header("Idempotency-Key", UUID.randomUUID().toString()).content("{\"farmerId\":\"" + farmerId
				+ "\",\"method\":\"CASH\",\"amount\":" + amount + ",\"date\":\"" + date
				+ "\",\"frequencyContext\":\"MONTHLY\"}"), adminToken, 201);
		return JsonPath.read(body, "$.data.disbursementId");
	}

	private void confirm(String adminToken, String disbursementId) throws Exception {
		call(multipart(HttpMethod.PUT, "/api/v1/disbursements/" + disbursementId + "/proof-of-payment")
				.file(new MockMultipartFile("proofFile", "proof.pdf", "application/pdf", PDF)), adminToken, 200);
	}

	private BigDecimal balance(String farmerId) {
		return jdbcTemplate.queryForObject("SELECT ledger_balance FROM farmer WHERE farmer_id = ?", BigDecimal.class,
				farmerId);
	}

	private JsonNode data(String body) {
		return JSON.readTree(body).get("data");
	}

	private static void assertDecimal(JsonNode node, String expected, String what) {
		if (expected == null) {
			assertThat(node.isNull()).as(what).isTrue();
		}
		else {
			assertThat(node.decimalValue()).as(what).isEqualTo(new BigDecimal(expected));
		}
	}

	private String submit(String farmerToken, String text) throws Exception {
		String body = call(post("/api/v1/inquiries").contentType(JSON_TYPE).content("{\"inquiryText\":\"" + text + "\"}"),
				farmerToken, 201);
		return JsonPath.read(body, "$.data.inquiryId");
	}

	private int reply(String token, String inquiryId, String text, int expected) throws Exception {
		return mockMvc.perform(put("/api/v1/inquiries/" + inquiryId + "/reply")
				.header("Authorization", "Bearer " + token).contentType(JSON_TYPE)
				.content("{\"replyText\":\"" + text + "\"}")).andExpect(status().is(expected)).andReturn().getResponse()
				.getStatus();
	}

	private String replyBody(String token, String inquiryId, String text, int expected) throws Exception {
		return mockMvc.perform(put("/api/v1/inquiries/" + inquiryId + "/reply")
				.header("Authorization", "Bearer " + token).contentType(JSON_TYPE)
				.content("{\"replyText\":\"" + text + "\"}")).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private List<String> ids(String body) {
		return JsonPath.read(body, "$.data[*].inquiryId");
	}

	private Map<String, Object> inquiryRow(String id) {
		return jdbcTemplate.queryForMap("SELECT * FROM inquiry WHERE inquiry_id = ?", id);
	}

	private int inquiryCount() {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM inquiry", Integer.class);
	}

	// ---- the story ----------------------------------------------------------------------------------------

	// Given two Collection Centers X and Y, Farmers A, B and F (FEATURE_PHONE) at X and C at Y, all registered over HTTP
	// When the story of Component 7 runs, step by step (see the numbered comments)
	// Then every figure, every scope rule, every status code and the one SMS per reply are as specified
	@Test
	void reqFuncPortal1To10_tcBbPortal01To10_givenTwoCenters_whenWholeComponentStoryRuns_thenAsSpecified(
			CapturedOutput output) throws Exception {
		String hash = encoder.encode(PASSWORD);
		centerX = db.center();
		centerY = db.center();
		centers.addAll(List.of(centerX, centerY));
		adminXName = unique("ax-");
		staffXName = unique("sx-");
		adminYName = unique("ay-");
		staffYName = unique("sy-");
		aggregatorName = unique("agg-");
		String staffIdX = db.staffWithLogin(centerX, adminXName, "ADMIN", hash);
		db.staffWithLogin(centerX, staffXName, "STAFF", hash);
		db.staffWithLogin(centerY, adminYName, "ADMIN", hash);
		db.staffWithLogin(centerY, staffYName, "STAFF", hash);
		db.aggregatorOfficialWithHash(aggregatorName, hash);
		assertThat(staffIdX).isNotBlank();
		mobileA = mobile();
		mobileB = mobile();
		mobileC = mobile();
		mobileF = mobile();

		// ---- 1. registration over HTTP, then the Portal login (PORTAL.1, AUTH.2) ------------------------
		at("2026-08-10T08:00:00Z");
		loginStaff();
		farmerA = register(adminX, mobileA, "SMARTPHONE", hash);
		farmerB = register(adminX, mobileB, "SMARTPHONE", hash);
		farmerF = register(adminX, mobileF, "FEATURE_PHONE", hash);
		farmerC = register(adminY, mobileC, "SMARTPHONE", hash);
		loginFarmers();
		assertThat(centerOf(adminX)).isEqualTo(centerX);
		String refused = call(post("/api/v1/auth/portal/login").contentType(JSON_TYPE)
				.content("{\"mobileNumber\":\"" + mobileF + "\",\"password\":\"" + PASSWORD + "\"}"), null, 401);
		assertThat((Object) JsonPath.read(refused, "$.data")).isNull();
		assertThat(refused).doesNotContain("token");
		assertThat(new String(Base64.getUrlDecoder().decode(tokenA.split("\\.")[1]))).contains(farmerA)
				.doesNotContain(farmerB);

		// ---- 2. Intakes in three months (hand-calculated payouts, see the Javadoc) ----------------------
		at("2026-08-10T09:00:00Z");
		loginStaff();
		intake(adminX, farmerA, "10", "30", "4.0", "1020.60");
		intake(adminX, farmerB, "10", "28", "3.0", "829.35");
		intake(adminY, farmerC, "10", "30", "4.0", "1020.60");
		assertThat(balance(farmerA)).isEqualByComparingTo("1020.60");

		at("2026-09-12T09:00:00Z");
		loginStaff();
		intake(adminX, farmerA, "20", "30", "4.0", "2041.20");
		at("2026-09-12T09:05:00Z");
		loginStaff();
		intake(adminX, farmerA, "10", "28", "3.0", "829.35");
		assertThat(balance(farmerA)).isEqualByComparingTo("3891.15");
		String d1 = disbursement(adminX, farmerA, "500.00", "2026-09-20");
		String d2 = disbursement(adminX, farmerA, "300.00", "2026-09-25");
		confirm(adminX, d1);
		confirm(adminX, d2);
		assertThat(balance(farmerA)).isEqualByComparingTo("3091.15");

		at("2026-10-15T09:00:00Z");
		loginStaff();
		loginFarmers();
		call(post("/api/v1/disbursements/" + d2 + "/flag").contentType(JSON_TYPE).content("{\"reason\":\"wrong amount\"}"),
				adminX, 200);
		call(multipart("/api/v1/disbursements/" + d2 + "/reversal")
				.file(new MockMultipartFile("justificationFile", "why.pdf", "application/pdf", PDF))
				.param("reason", "wrong amount"), adminX, 201);
		assertThat(balance(farmerA)).isEqualByComparingTo("3391.15");
		intake(adminX, farmerA, "5", "30", "4.0", "510.30");
		assertThat(balance(farmerA)).isEqualByComparingTo("3901.45");
		disbursement(adminX, farmerA, "400.00", "2026-10-02");

		// ---- 3. receipts and profile (PORTAL.2, PORTAL.3) ----------------------------------------------
		String receipts = call(get("/api/v1/portal/receipts"), tokenA, 200);
		JsonNode rows = data(receipts);
		assertThat(rows.size()).isEqualTo(4);
		String[] volumes = { "5.00", "10.00", "20.00", "10.00" };
		String[] balances = { "3901.45", "3891.15", "3061.80", "1020.60" };
		for (int i = 0; i < 4; i++) {
			assertDecimal(rows.get(i).get("volumeLiters"), volumes[i], "receipt volume " + i);
			assertDecimal(rows.get(i).get("accumulatedLedgerBalance"), balances[i], "receipt balance " + i);
		}
		assertThat((Integer) JsonPath.read(receipts, "$.meta.total")).isEqualTo(4);
		assertThat(receipts).doesNotContain(mobileA, mobileB, mobileC, farmerA, farmerB, farmerC);
		String page2 = call(get("/api/v1/portal/receipts?page=2&limit=2"), tokenA, 200);
		assertDecimal(data(page2).get(0).get("accumulatedLedgerBalance"), "3061.80", "page 2 first");
		assertThat(data(page2).size()).isEqualTo(2);
		assertThat((Integer) JsonPath.read(page2, "$.meta.totalPages")).isEqualTo(2);
		JsonNode otherReceipts = data(call(get("/api/v1/portal/receipts"), tokenB, 200));
		assertThat(otherReceipts.size()).isEqualTo(1);

		String profile = call(get("/api/v1/portal/profile"), tokenA, 200);
		assertThat(new TreeSet<>(data(profile).propertyNames())).containsExactly("consentSignatureCaptured",
				"consentTimestamp", "contactDetails", "mobileNumber", "phoneType");
		assertThat(data(profile).get("mobileNumber").asString()).isEqualTo(mobileA);
		assertThat(data(profile).get("phoneType").asString()).isEqualTo("SMARTPHONE");
		assertThat(data(profile).get("consentSignatureCaptured").asBoolean()).isTrue();
		assertThat(profile).doesNotContain(farmerA, centerX, "3901.45", "$2");

		// ---- 4. the dashboard (PORTAL.4) and its isolation (PORTAL.5) ----------------------------------
		String dashboard = call(get("/api/v1/portal/dashboard"), tokenA, 200);
		JsonNode d = data(dashboard);
		String[] months = { "2026-05", "2026-06", "2026-07", "2026-08", "2026-09", "2026-10" };
		String[] volume = { "0.00", "0.00", "0.00", "10.00", "30.00", "5.00" };
		String[] fat = { null, null, null, "4.00", "3.50", "4.00" };
		String[] snf = { null, null, null, "9.10", "8.74", "9.10" };
		String[] earned = { "0.00", "0.00", "0.00", "1020.60", "2870.55", "510.30" };
		String[] paid = { "0.00", "0.00", "0.00", "0.00", "800.00", "0.00" };
		String[] reversed = { "0.00", "0.00", "0.00", "0.00", "0.00", "300.00" };
		assertThat(d.get("volumeTrend").size()).isEqualTo(6);
		for (int i = 0; i < 6; i++) {
			assertThat(d.get("volumeTrend").get(i).get("month").asString()).isEqualTo(months[i]);
			assertDecimal(d.get("volumeTrend").get(i).get("totalVolumeLiters"), volume[i], "volume " + months[i]);
			assertDecimal(d.get("qualityTrend").get(i).get("averageFatPercent"), fat[i], "fat " + months[i]);
			assertDecimal(d.get("qualityTrend").get(i).get("averageSnfPercent"), snf[i], "snf " + months[i]);
			assertDecimal(d.get("earningsTrend").get(i).get("earnedAmount"), earned[i], "earned " + months[i]);
			assertDecimal(d.get("earningsTrend").get(i).get("paidAmount"), paid[i], "paid " + months[i]);
			assertDecimal(d.get("earningsTrend").get(i).get("reversedAmount"), reversed[i], "reversed " + months[i]);
		}
		assertThat(dashboard).doesNotContain("3901.45", "400.00", "average\":", "rank", "balance");

		intake(adminX, farmerB, "40", "30", "4.0", "4082.40");
		intake(adminY, farmerC, "7", "30", "4.0", "714.42");
		String b1 = disbursement(adminX, farmerB, "100.00", "2026-09-07");
		confirm(adminX, b1);
		String c1 = disbursement(adminY, farmerC, "250.00", "2026-10-04");
		confirm(adminY, c1);
		assertThat(call(get("/api/v1/portal/dashboard"), tokenA, 200)).isEqualTo(dashboard);
		assertThat(call(get("/api/v1/portal/dashboard?months=24"), tokenA, 200)).contains("\"month\":\"2024-11\"");

		// ---- 5. cross-Farmer and cross-Center parameters (PORTAL.10) ----------------------------------
		for (String path : List.of("/api/v1/portal/receipts", "/api/v1/portal/profile", "/api/v1/portal/dashboard",
				"/api/v1/portal/inquiries")) {
			assertThat(call(get(path + "?farmerId=" + farmerB), tokenA, 403)).as(path).isEqualTo(NOT_AUTHORIZED);
			assertThat(call(get(path + "?collectionCenterId=" + centerY), tokenA, 403)).as(path)
					.isEqualTo(NOT_AUTHORIZED);
			assertThat(call(get(path + "?collectionCenterId=" + UUID.randomUUID()), tokenA, 403)).as(path)
					.isEqualTo(NOT_AUTHORIZED);
			assertThat(call(get(path + "?farmerId=" + farmerA), tokenA, 200)).as(path).isEqualTo(call(get(path), tokenA, 200));
		}

		// ---- 6. Inquiry submission (PORTAL.6) -----------------------------------------------------------
		at("2026-10-15T10:00:00Z");
		loginStaff();
		loginFarmers();
		String inquiryA = submit(tokenA, TEXT_A);
		at("2026-10-15T10:01:00Z");
		String inquiryB = submit(tokenB, TEXT_B);
		at("2026-10-15T10:02:00Z");
		String inquiryC = submit(tokenC, TEXT_C);
		assertThat(inquiryRow(inquiryA).get("collection_center_id")).isEqualTo(centerX);
		assertThat(inquiryRow(inquiryB).get("collection_center_id")).isEqualTo(centerX);
		assertThat(inquiryRow(inquiryC).get("collection_center_id")).isEqualTo(centerY);
		assertThat(inquiryRow(inquiryA).get("status")).isEqualTo("OPEN");
		int stored = inquiryCount();
		assertThat(call(post("/api/v1/inquiries").contentType(JSON_TYPE).content("{\"inquiryText\":\"x\","
				+ "\"collectionCenterId\":\"" + centerY + "\"}"), tokenA, 400)).isEqualTo(INVALID);
		assertThat(inquiryCount()).isEqualTo(stored);
		String forged = call(post("/api/v1/inquiries?collectionCenterId=" + centerY).contentType(JSON_TYPE)
				.content("{\"inquiryText\":\"query-param-check\"}"), tokenA, 201);
		assertThat((String) JsonPath.read(forged, "$.data.collectionCenterId")).isEqualTo(centerX);
		String forgedId = JsonPath.read(forged, "$.data.inquiryId");

		// ---- 7. inbox isolation (PORTAL.7, Invariant 6) ------------------------------------------------
		for (String token : List.of(adminX, staffX)) {
			String inbox = call(get("/api/v1/inquiries"), token, 200);
			assertThat(ids(inbox)).containsExactly(forgedId, inquiryB, inquiryA);
			assertThat(inbox).doesNotContain(TEXT_C, farmerC, centerY);
			assertThat(call(get("/api/v1/inquiries?collectionCenterId=" + centerY + "&farmerId=" + farmerC), token, 200))
					.isEqualTo(inbox);
		}
		String inboxY = call(get("/api/v1/inquiries"), adminY, 200);
		assertThat(ids(inboxY)).containsExactly(inquiryC);
		assertThat(inboxY).doesNotContain(TEXT_A, TEXT_B, centerX);
		assertThat(call(get("/api/v1/inquiries/" + inquiryA), adminY, 404))
				.isEqualTo(call(get("/api/v1/inquiries/" + UUID.randomUUID()), adminY, 404)).isEqualTo(NOT_FOUND);
		fakeSmsGateway.reset();
		assertThat(replyBody(adminY, inquiryA, "cross-center-reply", 404)).isEqualTo(NOT_FOUND);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(inquiryRow(inquiryA).get("reply_text")).isNull();
		assertThat(inquiryRow(inquiryA).get("status")).isEqualTo("OPEN");
		assertThat(fakeSmsGateway.callCount()).isZero();

		// ---- 8. the reply and its SMS (PORTAL.8, SMS.4, SMS.6) ------------------------------------------
		assertThat(replyBody(staffX, inquiryA, REPLY_A, 403)).isEqualTo(FORBIDDEN);
		assertThat(inquiryRow(inquiryA).get("reply_text")).isNull();
		at("2026-10-15T11:00:00Z");
		loginStaff();
		loginFarmers();
		fakeSmsGateway.reset();
		fakeSmsGateway.block();
		reply(adminX, inquiryA, REPLY_A, 200);
		assertThat(fakeSmsGateway.awaitEntered()).as("the SMS was handed to the gateway").isTrue();
		assertThat(notificationExecutor.getThreadPoolExecutor().getCompletedTaskCount())
				.as("the response came back before the SMS finished")
				.isLessThan(notificationExecutor.getThreadPoolExecutor().getTaskCount());
		fakeSmsGateway.release();
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		Map<String, Object> repliedA = inquiryRow(inquiryA);
		assertThat(repliedA.get("reply_text")).isEqualTo(REPLY_A);
		assertThat(repliedA.get("status")).isEqualTo("REPLIED");
		assertThat(repliedA.get("reply_timestamp")).isEqualTo(java.time.LocalDateTime.of(2026, 10, 15, 11, 0, 0));
		assertThat(fakeSmsGateway.calls()).singleElement().satisfies(c -> {
			assertThat(c.mobileNumber()).isEqualTo(mobileA);
			assertThat(c.message()).isEqualTo("LactoLedger: " + REPLY_A);
		});
		assertThat(replyBody(adminX, inquiryA, "second reply", 409)).isEqualTo(ALREADY_REPLIED);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(fakeSmsGateway.callCount()).isEqualTo(1);
		assertThat(inquiryRow(inquiryA).get("reply_text")).isEqualTo(REPLY_A);

		fakeSmsGateway.reset();
		String inquiryF = db.inquiry(farmerF, centerX);
		reply(adminX, inquiryF, REPLY_F, 200);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(fakeSmsGateway.calls()).singleElement().satisfies(c -> {
			assertThat(c.mobileNumber()).isEqualTo(mobileF);
			assertThat(c.message()).isEqualTo("LactoLedger: " + REPLY_F);
		});

		// ---- 9. the Farmer's view of the reply (PORTAL.9, SMS.5) ---------------------------------------
		String viewA = call(get("/api/v1/portal/inquiries"), tokenA, 200);
		int at = ids(viewA).indexOf(inquiryA);
		assertThat((String) JsonPath.read(viewA, "$.data[" + at + "].inquiryText")).isEqualTo(TEXT_A);
		assertThat((String) JsonPath.read(viewA, "$.data[" + at + "].replyText")).isEqualTo(REPLY_A);
		assertThat((Object) JsonPath.read(viewA, "$.data[" + at + "].replyTimestamp")).isNotNull();
		assertThat((String) JsonPath.read(viewA, "$.data[" + at + "].status")).isEqualTo("REPLIED");
		assertThat(ids(viewA)).containsExactlyInAnyOrder(inquiryA, forgedId);
		assertThat(call(get("/api/v1/portal/inquiries"), tokenB, 200)).contains(TEXT_B).doesNotContain(REPLY_A, TEXT_A,
				TEXT_C);
		assertThat(call(get("/api/v1/portal/inquiries"), tokenC, 200)).contains(TEXT_C).doesNotContain(REPLY_A, TEXT_A,
				TEXT_B);

		// ---- 10. a failing gateway never undoes the reply (SMS.7) --------------------------------------
		fakeSmsGateway.reset();
		fakeSmsGateway.fail();
		reply(adminX, inquiryB, REPLY_B, 200);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(inquiryRow(inquiryB).get("reply_text")).isEqualTo(REPLY_B);
		assertThat(inquiryRow(inquiryB).get("status")).isEqualTo("REPLIED");
		assertThat(fakeSmsGateway.callCount()).isEqualTo(1);
		fakeSmsGateway.succeed();
		assertThat(call(get("/api/v1/portal/inquiries"), tokenB, 200)).contains(REPLY_B);

		// ---- 11. the role matrix on every Component 7 route -------------------------------------------
		for (String path : List.of("/api/v1/portal/receipts", "/api/v1/portal/profile", "/api/v1/portal/dashboard",
				"/api/v1/portal/inquiries")) {
			call(get(path), tokenA, 200);
			for (String token : List.of(staffX, adminX, adminY, aggregator)) {
				assertThat(call(get(path), token, 403)).as(path).isEqualTo(FORBIDDEN);
			}
			assertThat(call(get(path), null, 401)).as(path).isEqualTo(UNAUTHORIZED);
		}
		for (String token : List.of(staffX, adminX, aggregator)) {
			assertThat(call(post("/api/v1/inquiries").contentType(JSON_TYPE).content("{\"inquiryText\":\"no\"}"), token,
					403)).isEqualTo(FORBIDDEN);
		}
		assertThat(call(post("/api/v1/inquiries").contentType(JSON_TYPE).content("{\"inquiryText\":\"no\"}"), null, 401))
				.isEqualTo(UNAUTHORIZED);
		for (String token : List.of(tokenA, aggregator)) {
			assertThat(call(get("/api/v1/inquiries"), token, 403)).isEqualTo(FORBIDDEN);
			assertThat(call(get("/api/v1/inquiries/" + inquiryA), token, 403)).isEqualTo(FORBIDDEN);
			assertThat(replyBody(token, forgedId, "no", 403)).isEqualTo(FORBIDDEN);
		}
		assertThat(call(get("/api/v1/inquiries"), null, 401)).isEqualTo(UNAUTHORIZED);
		assertThat(call(get("/api/v1/inquiries/" + inquiryA), null, 401)).isEqualTo(UNAUTHORIZED);
		assertThat(replyBody(null, forgedId, "no", 401)).isEqualTo(UNAUTHORIZED);
		assertThat(replyBody(staffX, forgedId, "no", 403)).isEqualTo(FORBIDDEN);
		for (String token : List.of(adminX, staffX)) {
			call(get("/api/v1/inquiries/" + inquiryA), token, 200);
		}
		assertThat(replyBody(adminY, forgedId, "no", 404)).isEqualTo(NOT_FOUND);
		assertThat(inquiryRow(forgedId).get("reply_text")).isNull();

		// ---- 12. log hygiene across the whole story ----------------------------------------------------
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		List<String> secrets = new ArrayList<>(List.of(PASSWORD, mobileA, mobileB, mobileC, mobileF, TEXT_A, TEXT_B,
				TEXT_C, REPLY_A, REPLY_B, REPLY_F, "1020.60", "2870.55", "3901.45", "4082.40", "829.35", "Bearer"));
		secrets.addAll(tokensSeen);
		assertThat(output.getAll()).doesNotContain(secrets);
	}
}
