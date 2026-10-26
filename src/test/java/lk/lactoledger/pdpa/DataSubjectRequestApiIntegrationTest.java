package lk.lactoledger.pdpa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.db.PiiFixtures;
import lk.lactoledger.farmer.MutableClock;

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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Data Subject request workflow end to end over MockMvc against a real MySQL (REQ-FUNC-PDPA.3, REQ-NF-SEC-3.6,
 * ADR-0015 D3 to D6, D13 to D18). The caller comes from a verified-token principal (the login endpoints have their own
 * tests); the Clock is a settable test clock. @Transactional: every test rolls back, so the rollback and concurrency
 * cases live in DataSubjectRequestAtomicityIntegrationTest. All names, numbers and amounts are fake.
 * Traceability (SRS Appendix F): TC-BB-PDPA-11, TC-BB-PDPA-13, TC-WB-PDPA-03.
 */
@AutoConfigureMockMvc
@Transactional
@Import(DataSubjectRequestApiIntegrationTest.ClockConfig.class)
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class DataSubjectRequestApiIntegrationTest extends AbstractMySqlIntegrationTest {

	@TestConfiguration
	static class ClockConfig {
		@Bean
		@Primary
		MutableClock testClock() {
			return new MutableClock(DAY_0);
		}
	}

	private static final Instant DAY_0 = Instant.parse("2026-11-02T06:00:00Z");
	private static final String PASSWORD = "Correct-Horse-9";
	private static final String REQUESTS = "/api/v1/pdpa/requests";
	private static final String ACCOUNT = "ACC-1234567890";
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

	private DbFixtures db;
	private String centerX;
	private String centerY;
	private String adminX;
	private String staffX;
	private String adminY;
	private String farmerA;
	private String mobileA;
	private String farmerB;
	private String mobileB;
	private String farmerC;
	private String intakeA;
	private String intakeB;
	private String intakeC;

	@BeforeEach
	void seed() {
		clock.set(DAY_0);
		db = new DbFixtures(jdbcTemplate);
		centerX = db.center();
		centerY = db.center();
		adminX = db.staffWithUsername(centerX, "adm-" + UUID.randomUUID().toString().substring(0, 8));
		staffX = db.staffWithLogin(centerX, "stf-" + UUID.randomUUID().toString().substring(0, 8), "STAFF", "x");
		adminY = db.staffWithUsername(centerY, "adm-" + UUID.randomUUID().toString().substring(0, 8));
		mobileA = mobile();
		mobileB = mobile();
		farmerA = db.farmerWithPortal(centerX, mobileA, "SMARTPHONE", encoder.encode(PASSWORD));
		farmerB = db.farmerWithMobile(centerX, mobileB);
		farmerC = db.farmerWithMobile(centerY, mobile());
		intakeA = giveHistory(farmerA, centerX, adminX, "11.00");
		intakeB = giveHistory(farmerB, centerX, adminX, "22.00");
		intakeC = giveHistory(farmerC, centerY, adminY, "33.00");
		jdbcTemplate.update("UPDATE farmer SET contact_details = 'Near the well' WHERE farmer_id = ?", farmerA);
		jdbcTemplate.update("INSERT INTO farmer_portal_session (session_id, farmer_id, session_token, expires_at) "
				+ "VALUES (?, ?, 'fingerprint', ?)", DbFixtures.id(), farmerA, LocalDateTime.of(2030, 1, 1, 0, 0));
	}

	/** An Intake, a Ledger entry, an SMS Receipt, a Disbursement and an Inquiry for the Farmer. */
	private String giveHistory(String farmer, String center, String staff, String volume) {
		String intake = db.intake(farmer, center, volume, "4.00");
		db.ledgerForIntake(farmer, intake, volume);
		db.smsReceipt(intake);
		db.disbursement(farmer, staff, "5.00", "CONFIRMED", "CASH", null);
		db.inquiry(farmer, center);
		return intake;
	}

	// ---- helpers ------------------------------------------------------------------------------------------

	private static String mobile() {
		return "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
	}

	private static JwtAuthentication admin(String center, String staffId) {
		return new JwtAuthentication(new AuthenticatedPrincipal(staffId, Role.COLLECTION_CENTER_ADMIN, center, null));
	}

	private static JwtAuthentication staff(String center, String staffId) {
		return new JwtAuthentication(new AuthenticatedPrincipal(staffId, Role.COLLECTION_CENTER_STAFF, center, null));
	}

	private String call(MockHttpServletRequestBuilder request, JwtAuthentication caller, int expected)
			throws Exception {
		if (caller != null) {
			request.with(authentication(caller));
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private String create(JwtAuthentication caller, String farmerId, String type, int expected) throws Exception {
		String json = "{\"farmerId\":\"" + farmerId + "\",\"requestType\":\"" + type + "\"}";
		return call(post(REQUESTS).contentType("application/json").content(json), caller, expected);
	}

	private String createOk(String farmerId, String type) throws Exception {
		String body = create(staff(centerX, staffX), farmerId, type, 201);
		return JsonPath.read(body, "$.data.requestId");
	}

	private String fulfil(JwtAuthentication caller, String requestId, int expected) throws Exception {
		return call(post(REQUESTS + "/" + requestId + "/fulfil"), caller, expected);
	}

	private String list(JwtAuthentication caller, String query, int expected) throws Exception {
		return call(get(REQUESTS + query), caller, expected);
	}

	private Map<String, Object> request(String requestId) {
		return jdbcTemplate.queryForMap("SELECT * FROM data_subject_request WHERE request_id = ?", requestId);
	}

	private int requestCount() {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM data_subject_request", Integer.class);
	}

	private String addBankDetails(String farmerId) throws Exception {
		return call(put("/api/v1/farmers/" + farmerId + "/bank-details").contentType("application/json")
				.content("{\"bankName\":\"Fake Bank\",\"accountNumber\":\"" + ACCOUNT
						+ "\",\"accountHolderName\":\"A. Holder\"}"), staff(centerX, staffX), 200);
	}

	// ---- logging, listing, fulfilling (TC-BB-PDPA-11) -----------------------------------------------------

	// Given a Staff of Center X and a Farmer of Center X
	// When the Staff logs an ACCESS request
	// Then 201 with the request record: OPEN, received now, due exactly 21 days later, nothing client-supplied
	@Test
	void reqFuncPdpa3_givenStaffLogsAccessRequest_whenCreated_then201OpenWithDueDate() throws Exception {
		String body = create(staff(centerX, staffX), farmerA, "ACCESS", 201);

		assertThat((Boolean) JsonPath.read(body, "$.success")).isTrue();
		assertThat((String) JsonPath.read(body, "$.data.farmerId")).isEqualTo(farmerA);
		assertThat((String) JsonPath.read(body, "$.data.requestType")).isEqualTo("ACCESS");
		assertThat((String) JsonPath.read(body, "$.data.status")).isEqualTo("OPEN");
		assertThat((String) JsonPath.read(body, "$.data.receivedAt")).isEqualTo("2026-11-02T06:00:00");
		assertThat((String) JsonPath.read(body, "$.data.dueAt")).isEqualTo("2026-11-23T06:00:00");
		assertThat((Object) JsonPath.read(body, "$.data.resolvedAt")).isNull();
		assertThat(body).doesNotContain(staffX, mobileA);
		Map<String, Object> row = request(JsonPath.read(body, "$.data.requestId"));
		assertThat(row.get("logged_by_staff_id")).isEqualTo(staffX);
		assertThat(row.get("resolved_by_staff_id")).isNull();
	}

	// Given an OPEN request
	// When an Admin lists requests (default) and a Staff tries to
	// Then the Admin sees it with overdue false and no personal data; the Staff gets 403
	@Test
	void reqFuncPdpa3_givenOpenRequest_whenAdminLists_thenItemWithOverdueFlagAndNoPersonalData() throws Exception {
		String id = createOk(farmerA, "ACCESS");

		String body = list(admin(centerX, adminX), "", 200);

		assertThat((String) JsonPath.read(body, "$.data[0].requestId")).isEqualTo(id);
		assertThat((Boolean) JsonPath.read(body, "$.data[0].overdue")).isFalse();
		assertThat((Integer) JsonPath.read(body, "$.meta.total")).isEqualTo(1);
		assertThat((Integer) JsonPath.read(body, "$.meta.page")).isEqualTo(1);
		assertThat((Integer) JsonPath.read(body, "$.meta.limit")).isEqualTo(20);
		assertThat(body).doesNotContain(mobileA, "Near the well");
		assertThat(list(staff(centerX, staffX), "", 403)).isEqualTo(FORBIDDEN);
	}

	// Given requests with different due dates, two statuses and one of another center
	// When listed
	// Then only the own center's, sorted by due date ascending, filtered by status (default OPEN), paginated
	@Test
	void reqFuncPdpa3_givenSeveralRequests_whenListing_thenOwnCenterOnlySortedFilteredAndPaged() throws Exception {
		String first = createOk(farmerA, "ACCESS");
		clock.set(DAY_0.plusSeconds(3600));
		String second = createOk(farmerB, "ACCESS");
		create(staff(centerY, db.staffWithLogin(centerY, "stf-" + UUID.randomUUID().toString().substring(0, 8),
				"STAFF", "x")), farmerC, "ACCESS", 201);
		fulfil(admin(centerX, adminX), first, 200);

		JwtAuthentication admin = admin(centerX, adminX);
		String open = list(admin, "", 200);
		assertThat((List<String>) JsonPath.read(open, "$.data[*].requestId")).containsExactly(second);
		String fulfilled = list(admin, "?status=FULFILLED", 200);
		assertThat((List<String>) JsonPath.read(fulfilled, "$.data[*].requestId")).containsExactly(first);
		assertThat((Object) JsonPath.read(fulfilled, "$.data[0].resolvedAt")).isNotNull();

		clock.set(DAY_0.plusSeconds(7200));
		String third = createOk(farmerA, "ERASURE");
		String pageOne = list(admin, "?limit=1&page=1", 200);
		String pageTwo = list(admin, "?limit=1&page=2", 200);
		assertThat((Integer) JsonPath.read(pageTwo, "$.meta.total")).isEqualTo(2);
		assertThat((Integer) JsonPath.read(pageTwo, "$.meta.totalPages")).isEqualTo(2);
		assertThat((List<?>) JsonPath.read(pageTwo, "$.data")).hasSize(1);
		// Sorted by due date ascending: the request logged an hour earlier comes first.
		assertThat((String) JsonPath.read(pageOne, "$.data[0].requestId")).isEqualTo(second);
		assertThat((String) JsonPath.read(pageTwo, "$.data[0].requestId")).isEqualTo(third);
	}

	// Given invalid list parameters
	// When listed
	// Then the generic 400
	@Test
	void reqFuncPdpa3_givenInvalidListParameters_whenListing_thenGeneric400() throws Exception {
		JwtAuthentication admin = admin(centerX, adminX);
		for (String query : List.of("?page=0", "?limit=0", "?limit=101", "?page=abc", "?status=OVERDUE",
				"?status=open", "?status=")) {
			assertThat(list(admin, query, 400)).as(query).isEqualTo(INVALID);
		}
	}

	// Given an OPEN ACCESS request
	// When an Admin fulfils it, and fulfils it again
	// Then the first call returns the export and FULFILLED; the second returns the same export with 200 and leaves
	//      resolved_at and resolved_by_staff_id unchanged (ADR-0015 D15)
	@Test
	void reqFuncPdpa3_givenAccessRequest_whenFulfilledTwice_thenExportBothTimesAndResolutionUnchanged()
			throws Exception {
		String id = createOk(farmerA, "ACCESS");
		clock.set(DAY_0.plusSeconds(7200));

		String first = fulfil(admin(centerX, adminX), id, 200);
		Map<String, Object> afterFirst = request(id);
		clock.set(DAY_0.plusSeconds(9000));
		String second = fulfil(admin(centerX, adminX), id, 200);

		assertThat((String) JsonPath.read(first, "$.data.profile.farmerId")).isEqualTo(farmerA);
		assertThat(second).isEqualTo(first);
		assertThat(afterFirst.get("status")).isEqualTo("FULFILLED");
		assertThat(afterFirst.get("resolved_by_staff_id")).isEqualTo(adminX);
		assertThat(afterFirst.get("resolved_at")).isEqualTo(LocalDateTime.of(2026, 11, 2, 8, 0, 0));
		assertThat(request(id)).isEqualTo(afterFirst);
	}

	// Given an ACCESS request for a Farmer with an Intake, a Ledger entry, a Disbursement, an Inquiry and bank details,
	//       and two other Farmers (same center, other center) with their own data
	// When an Admin fulfils it
	// Then the export holds that Farmer's own profile (last four bank digits only), Intake, Disbursement, Inquiry and
	//      Ledger entries including resulting_balance, and nothing of the other two Farmers
	@Test
	void reqFuncPdpa3_givenAccessRequest_whenFulfilled_thenExportHoldsOnlyThatFarmersData() throws Exception {
		addBankDetails(farmerA);
		String id = createOk(farmerA, "ACCESS");

		String body = fulfil(admin(centerX, adminX), id, 200);

		assertThat((String) JsonPath.read(body, "$.data.profile.mobileNumber")).isEqualTo(mobileA);
		assertThat((String) JsonPath.read(body, "$.data.profile.phoneType")).isEqualTo("SMARTPHONE");
		assertThat((String) JsonPath.read(body, "$.data.profile.contactDetails")).isEqualTo("Near the well");
		assertThat((String) JsonPath.read(body, "$.data.profile.bankName")).isEqualTo("Fake Bank");
		assertThat((String) JsonPath.read(body, "$.data.profile.accountHolderName")).isEqualTo("A. Holder");
		assertThat((String) JsonPath.read(body, "$.data.profile.bankAccountLastFour")).isEqualTo("7890");
		assertThat((Object) JsonPath.read(body, "$.data.profile.erasedAt")).isNull();
		assertThat((List<String>) JsonPath.read(body, "$.data.intakes[*].intakeId")).containsExactly(intakeA);
		assertThat((List<?>) JsonPath.read(body, "$.data.disbursements")).hasSize(1);
		assertThat((List<?>) JsonPath.read(body, "$.data.inquiries")).hasSize(1);
		assertThat((List<?>) JsonPath.read(body, "$.data.ledgerEntries")).hasSize(1);
		assertThat((Object) JsonPath.read(body, "$.data.ledgerEntries[0].resultingBalance")).isNotNull();
		assertThat((String) JsonPath.read(body, "$.data.ledgerEntries[0].eventType")).isEqualTo("INTAKE_INCREASE");
		// Never the full account number, the stored ciphertext, the balance column, file references or other Farmers.
		assertThat(body).doesNotContain(ACCOUNT, "ACC-", "v1:", "ledgerBalance", "proof", "credentials", "$2");
		assertThat(body).doesNotContain(farmerB, farmerC, mobileB, intakeB, intakeC);
	}

	// Given an ACCESS request, and the output captured while it is fulfilled
	// When the log is inspected
	// Then neither the export nor any number or Farmer id was logged
	@Test
	void reqFuncPdpa3_givenFulfilledAccessRequest_whenInspectingLog_thenNoExportOrNumberLogged(
			CapturedOutput output) throws Exception {
		addBankDetails(farmerA);
		String id = createOk(farmerA, "ACCESS");
		fulfil(admin(centerX, adminX), id, 200);

		assertThat(output.getAll()).doesNotContain(mobileA, "Near the well", "7890", "A. Holder", farmerA);
	}

	// ---- roles --------------------------------------------------------------------------------------------

	// Given no token, a Farmer token and an Aggregator Management token
	// When each calls the three routes; and a Staff calls fulfil
	// Then 401, 403, 403 and 403, and nothing is written
	@Test
	void reqFuncAuth6_givenWrongRoles_whenCallingRoutes_then401Or403AndNothingWritten() throws Exception {
		String id = createOk(farmerA, "ACCESS");
		int before = requestCount();
		JwtAuthentication farmer = new JwtAuthentication(
				new AuthenticatedPrincipal(farmerA, Role.FARMER, null, farmerA));
		JwtAuthentication aggregator = new JwtAuthentication(
				new AuthenticatedPrincipal("agg-1", Role.AGGREGATOR_MANAGEMENT, null, null));
		String json = "{\"farmerId\":\"" + farmerA + "\",\"requestType\":\"ERASURE\"}";

		assertThat(call(post(REQUESTS).contentType("application/json").content(json), null, 401))
				.isEqualTo(UNAUTHORIZED);
		assertThat(call(get(REQUESTS), null, 401)).isEqualTo(UNAUTHORIZED);
		assertThat(call(post(REQUESTS + "/" + id + "/fulfil"), null, 401)).isEqualTo(UNAUTHORIZED);
		for (JwtAuthentication caller : List.of(farmer, aggregator)) {
			assertThat(call(post(REQUESTS).contentType("application/json").content(json), caller, 403))
					.isEqualTo(FORBIDDEN);
			assertThat(call(get(REQUESTS), caller, 403)).isEqualTo(FORBIDDEN);
			assertThat(call(post(REQUESTS + "/" + id + "/fulfil"), caller, 403)).isEqualTo(FORBIDDEN);
		}
		assertThat(fulfil(staff(centerX, staffX), id, 403)).isEqualTo(FORBIDDEN);

		assertThat(requestCount()).isEqualTo(before);
		assertThat(request(id).get("status")).isEqualTo("OPEN");
	}

	// ---- isolation (Invariant 6 in this repository's numbering) -------------------------------------------

	// Given a Farmer and a request of another Collection Center, and an unknown id
	// When Center X's Staff logs a request for the other Farmer and Center X's Admin fulfils the other request
	// Then every case is the same generic 404 and nothing is written
	@Test
	void reqFuncAuth3_givenOtherCenterOrUnknown_whenCreatingOrFulfilling_thenIdentical404AndNothingWritten()
			throws Exception {
		String otherStaff = db.staffWithLogin(centerY, "stf-" + UUID.randomUUID().toString().substring(0, 8),
				"STAFF", "x");
		String json = "{\"farmerId\":\"" + farmerC + "\",\"requestType\":\"ACCESS\"}";
		String otherRequest = JsonPath.read(create(staff(centerY, otherStaff), farmerC, "ACCESS", 201),
				"$.data.requestId");
		int before = requestCount();
		Map<String, Object> rowBefore = request(otherRequest);

		assertThat(call(post(REQUESTS).contentType("application/json").content(json), staff(centerX, staffX), 404))
				.isEqualTo(NOT_FOUND);
		assertThat(create(staff(centerX, staffX), UUID.randomUUID().toString(), "ACCESS", 404)).isEqualTo(NOT_FOUND);
		assertThat(fulfil(admin(centerX, adminX), otherRequest, 404)).isEqualTo(NOT_FOUND);
		assertThat(fulfil(admin(centerX, adminX), UUID.randomUUID().toString(), 404)).isEqualTo(NOT_FOUND);
		assertThat(list(admin(centerX, adminX), "", 200)).doesNotContain(otherRequest);

		assertThat(requestCount()).isEqualTo(before);
		assertThat(request(otherRequest)).isEqualTo(rowBefore);
	}

	// ---- creation rules -----------------------------------------------------------------------------------

	// Given an OPEN request of one type
	// When another of the same type is logged, and one of the other type
	// Then 409 "Request already open" for the same type, 201 for the other; after fulfilment a new one is allowed
	@Test
	void reqFuncPdpa3_givenOpenRequest_whenLoggingSameTypeAgain_then409UntilFulfilled() throws Exception {
		String id = createOk(farmerA, "ACCESS");

		assertThat(create(staff(centerX, staffX), farmerA, "ACCESS", 409)).contains("Request already open");
		create(staff(centerX, staffX), farmerA, "ERASURE", 201);
		fulfil(admin(centerX, adminX), id, 200);
		create(staff(centerX, staffX), farmerA, "ACCESS", 201);
	}

	// Given bad bodies
	// When a request is logged
	// Then the generic 400 and nothing is written (unknown property, collection center id, bad type, blank id)
	@Test
	void reqFuncPdpa3_givenBadBodies_whenLogging_then400AndNothingWritten() throws Exception {
		JwtAuthentication staff = staff(centerX, staffX);
		for (String json : List.of("{\"farmerId\":\"" + farmerA + "\"}", "{\"requestType\":\"ACCESS\"}",
				"{\"farmerId\":\"" + farmerA + "\",\"requestType\":\"access\"}",
				"{\"farmerId\":\"" + farmerA + "\",\"requestType\":\"DELETE\"}",
				"{\"farmerId\":\"  \",\"requestType\":\"ACCESS\"}",
				"{\"farmerId\":\"" + farmerA + "\",\"requestType\":\"ACCESS\",\"collectionCenterId\":\"" + centerX
						+ "\"}",
				"{\"farmerId\":\"" + farmerA + "\",\"requestType\":\"ACCESS\",\"receivedAt\":\"2020-01-01T00:00:00\"}",
				"not json")) {
			assertThat(call(post(REQUESTS).contentType("application/json").content(json), staff, 400)).as(json)
					.isEqualTo(INVALID);
		}
		assertThat(requestCount()).isZero();
	}

	// ---- the 21-day window (REQ-NF-SEC-3.6, TC-BB-PDPA-13) --------------------------------------------------

	// Given two requests logged at Day 0
	// When the clock is at Day 20, at exactly Day 21 and one second after Day 21
	// Then neither is overdue at Day 20 or at exactly Day 21; both are overdue one second later; and a request
	//      fulfilled at exactly Day 21 gets a substantive response (the export) and is not late
	@Test
	void reqNfSec36_givenRequestAtDayZero_whenClockMovesThroughDayTwentyOne_thenOverdueOnlyAfterTheBoundary()
			throws Exception {
		String access = createOk(farmerA, "ACCESS");
		String erasure = createOk(farmerB, "ERASURE");
		JwtAuthentication admin = admin(centerX, adminX);

		clock.set(DAY_0.plusSeconds(20L * 24 * 3600));
		assertThat((List<Boolean>) JsonPath.read(list(admin, "", 200), "$.data[*].overdue")).containsOnly(false);

		clock.set(DAY_0.plusSeconds(21L * 24 * 3600));
		assertThat((List<Boolean>) JsonPath.read(list(admin, "", 200), "$.data[*].overdue")).containsOnly(false);
		String response = fulfil(admin, access, 200);
		assertThat((String) JsonPath.read(response, "$.data.profile.farmerId")).isEqualTo(farmerA);
		assertThat(request(access).get("resolved_at")).isEqualTo(LocalDateTime.of(2026, 11, 23, 6, 0, 0));

		clock.set(DAY_0.plusSeconds(21L * 24 * 3600 + 1));
		String late = list(admin, "", 200);
		assertThat((String) JsonPath.read(late, "$.data[0].requestId")).isEqualTo(erasure);
		assertThat((Boolean) JsonPath.read(late, "$.data[0].overdue")).isTrue();
		assertThat((Boolean) JsonPath.read(list(admin, "?status=FULFILLED", 200), "$.data[0].overdue")).isFalse();
	}
}
