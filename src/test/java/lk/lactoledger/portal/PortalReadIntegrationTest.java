package lk.lactoledger.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.JwtProperties;
import lk.lactoledger.auth.JwtTokenProvider;
import lk.lactoledger.auth.Role;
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
 * Farmer Portal read side on a real MySQL 8.4: TC-BB-PORTAL-02, TC-BB-PORTAL-03, TC-BB-PORTAL-10, TC-WB-PORTAL-03.
 * Tokens come from the REAL login endpoints. @Transactional: every test rolls back. All values are fake.
 * Seed: Centers X and Y; Farmer A (X, 3 receipts), Farmer B (Y, 5 receipts), Farmer C (X, none); Staff, Admin,
 * Aggregator.
 */
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class PortalReadIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String RECEIPTS = "/api/v1/portal/receipts";
	private static final String PROFILE = "/api/v1/portal/profile";
	private static final String NOT_AUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Not authorized to access this resource\",\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";
	private static final String BAD_REQUEST = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\",\"meta\":null}";
	private static final LocalDateTime T0 = LocalDateTime.of(2026, 10, 1, 8, 0);

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private JwtProperties jwtProperties;

	private String centerX;
	private String centerY;
	private String farmerA;
	private String farmerB;
	private String mobileA;
	private String mobileB;
	private String mobileC;
	private String adminX;
	private String staffX;
	private String aggregator;
	private List<String> intakesA;
	private List<String> intakesB;

	@BeforeEach
	void seed() {
		DbFixtures db = new DbFixtures(jdbcTemplate);
		String hash = encoder.encode(PASSWORD);
		centerX = db.center();
		centerY = db.center();
		adminX = unique("ax-");
		staffX = unique("sx-");
		db.staffWithLogin(centerX, adminX, "ADMIN", hash);
		db.staffWithLogin(centerX, staffX, "STAFF", hash);
		aggregator = unique("agg-");
		db.aggregatorOfficialWithHash(aggregator, hash);
		mobileA = mobile();
		mobileB = mobile();
		mobileC = mobile();
		farmerA = db.farmerWithPortal(centerX, mobileA, "SMARTPHONE", hash);
		farmerB = db.farmerWithPortal(centerY, mobileB, "SMARTPHONE", hash);
		db.farmerWithPortal(centerX, mobileC, "SMARTPHONE", hash);
		jdbcTemplate.update("UPDATE farmer SET contact_details = ?, ledger_balance = ?, bank_name = ?, "
				+ "bank_account_holder_name = ? WHERE farmer_id = ?", PiiFixtures.cipher(farmerA, "Test contact A"),
				DbFixtures.dec("777.77"), PiiFixtures.cipher(farmerA, "Test Bank A"),
				PiiFixtures.cipher(farmerA, "Test Holder A"), farmerA);
		PiiFixtures.putFarmerText(jdbcTemplate, farmerB, "contact_details", "Test contact B");
		intakesA = receipts(db, farmerA, centerX, mobileA, 3, 1000);
		intakesB = receipts(db, farmerB, centerY, mobileB, 5, 2000);
	}

	/** Receipts delivered one hour apart; the n-th has balance base + n + 0.25, so every receipt is recognisable. */
	private List<String> receipts(DbFixtures db, String farmerId, String centerId, String mobile, int count,
			int base) {
		return IntStream.range(0, count).mapToObj(n -> {
			String intake = db.intake(farmerId, centerId);
			db.smsReceiptAt(intake, mobile, T0.plusHours(n), (base + n) + ".25");
			return intake;
		}).toList();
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

	private String farmerToken(String mobileNumber) throws Exception {
		return token("/api/v1/auth/portal/login", "mobileNumber", mobileNumber);
	}

	private String staffToken(String username) throws Exception {
		return token("/api/v1/auth/staff/login", "username", username);
	}

	private String aggregatorToken() throws Exception {
		return token("/api/v1/auth/aggregator/login", "username", aggregator);
	}

	private String call(MockHttpServletRequestBuilder request, String token, int expected) throws Exception {
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private List<String> intakeIds(String body) {
		return JsonPath.read(body, "$.data[*].intakeId");
	}

	// ---- PORTAL.2 / TC-BB-PORTAL-02 -----------------------------------------------------------------------

	// Given Farmers A (3 receipts) and B (5 receipts)
	// When A requests receipt history
	// Then exactly A's 3 receipts, newest first, with correct meta, and no mobile number anywhere in the body
	@Test
	void reqFuncPortal2_tcBbPortal02_givenTwoFarmers_whenAReadsHistory_thenOnlyOwnNewestFirstWithMeta()
			throws Exception {
		String body = call(get(RECEIPTS), farmerToken(mobileA), 200);

		assertThat(intakeIds(body)).containsExactly(intakesA.get(2), intakesA.get(1), intakesA.get(0));
		assertThat((Integer) JsonPath.read(body, "$.meta.total")).isEqualTo(3);
		assertThat((Integer) JsonPath.read(body, "$.meta.page")).isEqualTo(1);
		assertThat((Integer) JsonPath.read(body, "$.meta.limit")).isEqualTo(20);
		assertThat((Integer) JsonPath.read(body, "$.meta.totalPages")).isEqualTo(1);
		assertThat((Boolean) JsonPath.read(body, "$.success")).isTrue();
		assertThat((Object) JsonPath.read(body, "$.error")).isNull();
		Map<String, Object> first = JsonPath.read(body, "$.data[0]");
		assertThat(first.keySet()).containsExactlyInAnyOrder("intakeId", "volumeLiters", "lrClr", "fatPercent",
				"snfPercent", "accumulatedLedgerBalance", "deliveryTimestamp");
		assertThat(((Number) first.get("accumulatedLedgerBalance")).doubleValue()).isEqualTo(1002.25);
		assertThat(body).doesNotContain(mobileA, mobileB, farmerA, farmerB);
		for (String foreign : intakesB) {
			assertThat(body).doesNotContain(foreign);
		}
	}

	// Given Farmer B with 5 receipts
	// When B asks for page 2 with limit 2, then page 3, then page 4
	// Then the right slices (newest first), meta totalPages 3, and an empty page beyond the end
	@Test
	void reqFuncPortal2_givenFiveReceipts_whenPaging_thenSlicesAndMetaCorrect() throws Exception {
		String b = farmerToken(mobileB);

		String page2 = call(get(RECEIPTS + "?page=2&limit=2"), b, 200);
		assertThat(intakeIds(page2)).containsExactly(intakesB.get(2), intakesB.get(1));
		assertThat((Integer) JsonPath.read(page2, "$.meta.total")).isEqualTo(5);
		assertThat((Integer) JsonPath.read(page2, "$.meta.page")).isEqualTo(2);
		assertThat((Integer) JsonPath.read(page2, "$.meta.limit")).isEqualTo(2);
		assertThat((Integer) JsonPath.read(page2, "$.meta.totalPages")).isEqualTo(3);
		assertThat(intakeIds(call(get(RECEIPTS + "?page=3&limit=2"), b, 200))).containsExactly(intakesB.get(0));
		assertThat(intakeIds(call(get(RECEIPTS + "?page=4&limit=2"), b, 200))).isEmpty();
	}

	// Given out-of-range or non-numeric paging values
	// When receipts are requested
	// Then the exact generic 400, and the limits 1 and 100 themselves are accepted
	@Test
	void reqFuncPortal2_reqNfSec33_givenInvalidPaging_whenRequested_then400Generic() throws Exception {
		String a = farmerToken(mobileA);
		for (String query : List.of("?page=0", "?page=-1", "?limit=0", "?limit=101", "?limit=abc", "?page=x")) {
			assertThat(call(get(RECEIPTS + query), a, 400)).isEqualTo(BAD_REQUEST);
		}
		call(get(RECEIPTS + "?limit=100"), a, 200);
		call(get(RECEIPTS + "?limit=1"), a, 200);
	}

	// Given Farmer C with no receipts
	// When C requests receipt history
	// Then 200 with an empty array and total 0, not an error
	@Test
	void reqFuncPortal2_givenFarmerWithNoReceipts_whenReadsHistory_thenEmptyPageNotError() throws Exception {
		String body = call(get(RECEIPTS), farmerToken(mobileC), 200);

		assertThat(intakeIds(body)).isEmpty();
		assertThat((Integer) JsonPath.read(body, "$.meta.total")).isEqualTo(0);
		assertThat((Integer) JsonPath.read(body, "$.meta.totalPages")).isEqualTo(0);
	}

	// ---- PORTAL.3 / TC-BB-PORTAL-03 -----------------------------------------------------------------------

	// Given Farmer A with contact details, a balance and bank details
	// When A requests the profile
	// Then the data keys are exactly the five D4 keys, with A's values, and no bank, ledger, credential or id key
	@Test
	void reqFuncPortal3_tcBbPortal03_givenFarmerA_whenReadsProfile_thenExactlyTheFiveKeys() throws Exception {
		String body = call(get(PROFILE), farmerToken(mobileA), 200);

		Map<String, Object> data = JsonPath.read(body, "$.data");
		assertThat(data.keySet()).containsExactlyInAnyOrder("mobileNumber", "phoneType", "contactDetails",
				"consentSignatureCaptured", "consentTimestamp");
		assertThat(data.get("mobileNumber")).isEqualTo(mobileA);
		assertThat(data.get("phoneType")).isEqualTo("SMARTPHONE");
		assertThat(data.get("contactDetails")).isEqualTo("Test contact A");
		assertThat(data.get("consentSignatureCaptured")).isEqualTo(false);
		assertThat(data.get("consentTimestamp")).isNull();
		assertThat((Object) JsonPath.read(body, "$.meta")).isNull();
		assertThat(body).doesNotContain(farmerA, centerX, "777.77", "Test Bank A", "Test Holder A", "$2",
				mobileB, "Test contact B");
	}

	// ---- PORTAL.10 / TC-BB-PORTAL-10 / TC-WB-PORTAL-03 ----------------------------------------------------

	// Given A's token
	// When A names B's farmerId on either route
	// Then 403 with the exact PORTAL.10 body, and nothing of B's in the response
	@Test
	void reqFuncPortal10_tcBbPortal10_givenForeignFarmerId_whenRequested_then403ExactAndNothingOfB()
			throws Exception {
		String a = farmerToken(mobileA);
		for (String path : List.of(RECEIPTS, PROFILE)) {
			String body = call(get(path + "?farmerId=" + farmerB), a, 403);
			assertThat(body).isEqualTo(NOT_AUTHORIZED).doesNotContain(farmerB, mobileB, "Test contact B");
		}
		assertThat(call(get(RECEIPTS + "?farmerId=" + farmerB + "&page=1"), a, 403)).isEqualTo(NOT_AUTHORIZED);
		assertThat(call(get(RECEIPTS + "?farmerId=" + farmerA + "&farmerId=" + farmerB), a, 403))
				.isEqualTo(NOT_AUTHORIZED);
		assertThat(call(get(RECEIPTS + "?farmerId="), a, 403)).isEqualTo(NOT_AUTHORIZED);
	}

	// Given A's token
	// When A names A's own farmerId
	// Then 200 with A's data, as if the parameter were absent
	@Test
	void reqFuncPortal10_tcWbPortal03_givenOwnFarmerId_whenRequested_thenIgnoredAnd200() throws Exception {
		String a = farmerToken(mobileA);

		assertThat(call(get(RECEIPTS + "?farmerId=" + farmerA), a, 200)).isEqualTo(call(get(RECEIPTS), a, 200));
		assertThat(call(get(PROFILE + "?farmerId=" + farmerA), a, 200)).isEqualTo(call(get(PROFILE), a, 200));
	}

	// Given A's token
	// When any collectionCenterId parameter is sent (A's own center, B's center, or a random value)
	// Then 403 with the exact PORTAL.10 body
	@Test
	void reqFuncPortal10_tcWbPortal03_givenCollectionCenterId_whenRequested_then403Exact() throws Exception {
		String a = farmerToken(mobileA);
		for (String center : List.of(centerX, centerY, UUID.randomUUID().toString())) {
			assertThat(call(get(RECEIPTS + "?collectionCenterId=" + center), a, 403)).isEqualTo(NOT_AUTHORIZED);
			assertThat(call(get(PROFILE + "?collectionCenterId=" + center), a, 403)).isEqualTo(NOT_AUTHORIZED);
		}
	}

	// Given a Staff, an Admin and an Aggregator Management token
	// When each calls the portal routes (also with a foreign farmerId)
	// Then the exact "Insufficient privileges" 403, never the PORTAL.10 text and never data
	@Test
	void reqFuncPortal10_reqFuncAuth6_givenNonFarmerTokens_whenCalled_then403InsufficientPrivileges()
			throws Exception {
		for (String token : List.of(staffToken(staffX), staffToken(adminX), aggregatorToken())) {
			for (String path : List.of(RECEIPTS, PROFILE, RECEIPTS + "?farmerId=" + farmerB)) {
				assertThat(call(get(path), token, 403)).isEqualTo(FORBIDDEN);
			}
		}
	}

	// Given no token and an expired Farmer token
	// When the portal routes are called
	// Then the exact 401 body
	@Test
	void reqFuncPortal10_reqFuncAuth5_givenNoTokenOrExpiredToken_whenCalled_then401Exact() throws Exception {
		JwtTokenProvider old = new JwtTokenProvider(jwtProperties,
				Clock.fixed(Instant.now().minus(Duration.ofHours(3)), ZoneOffset.UTC));
		String expired = old.issue(new AuthenticatedPrincipal(farmerA, Role.FARMER, null, farmerA));
		for (String path : List.of(RECEIPTS, PROFILE)) {
			assertThat(call(get(path), null, 401)).isEqualTo(UNAUTHORIZED);
			assertThat(call(get(path), expired, 401)).isEqualTo(UNAUTHORIZED);
		}
	}

	// Given the two success bodies
	// When their top-level keys are listed
	// Then the envelope always has exactly success, data, error, meta
	@Test
	void reqNfSec33_givenSuccessBodies_whenInspectingEnvelope_thenFourFields() throws Exception {
		String a = farmerToken(mobileA);
		for (String path : List.of(RECEIPTS, PROFILE)) {
			Map<String, Object> envelope = JsonPath.read(call(get(path), a, 200), "$");
			assertThat(envelope.keySet()).isEqualTo(Set.of("success", "data", "error", "meta"));
		}
	}

	// ---- logs ---------------------------------------------------------------------------------------------

	// Given successful reads and a 403 for a foreign farmerId
	// When the captured log is inspected
	// Then no mobile number, balance, receipt content, Farmer id or token appears
	@Test
	void reqNfSec33_givenReadsAndRejections_whenInspectingLog_thenNothingSensitive(CapturedOutput output)
			throws Exception {
		String a = farmerToken(mobileA);
		call(get(RECEIPTS), a, 200);
		call(get(PROFILE), a, 200);
		call(get(RECEIPTS + "?farmerId=" + farmerB), a, 403);
		call(get(PROFILE + "?collectionCenterId=" + centerY), a, 403);

		assertThat(output.getAll()).doesNotContain(PASSWORD, mobileA, mobileB, a, "Bearer", "1000.25", "1001.25",
				"1002.25", "777.77", "Test contact A", farmerB);
	}
}
