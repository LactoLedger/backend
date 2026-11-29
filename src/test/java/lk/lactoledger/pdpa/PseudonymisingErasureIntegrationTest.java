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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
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
 * What an ERASURE request does and does not touch (ADR-0015 D3, D14, D16, TBD-33 option (b)), against a real MySQL. The
 * rollback case is in DataSubjectRequestAtomicityIntegrationTest, because it needs real commits. All data is fake.
 * Traceability (SRS Appendix F): TC-WB-PDPA-03.
 */
@AutoConfigureMockMvc
@Transactional
@Import(PseudonymisingErasureIntegrationTest.ClockConfig.class)
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class PseudonymisingErasureIntegrationTest extends AbstractMySqlIntegrationTest {

	@TestConfiguration
	static class ClockConfig {
		@Bean
		@Primary
		MutableClock testClock() {
			return new MutableClock(NOW);
		}
	}

	private static final Instant NOW = Instant.parse("2026-11-02T06:00:00Z");
	private static final String PASSWORD = "Correct-Horse-9";
	private static final String REQUESTS = "/api/v1/pdpa/requests";
	private static final String NOT_REGISTERED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Farmer not found or registration incomplete\",\"meta\":null}";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private MutableClock clock;

	private DbFixtures db;
	private String center;
	private String admin;
	private String staff;
	private String farmer;
	private String mobile;
	private String otherFarmer;
	private String otherMobile;

	@BeforeEach
	void seed() {
		clock.set(NOW);
		db = new DbFixtures(jdbcTemplate);
		center = db.center();
		admin = db.staffWithUsername(center, "adm-" + UUID.randomUUID().toString().substring(0, 8));
		staff = db.staffWithLogin(center, "stf-" + UUID.randomUUID().toString().substring(0, 8), "STAFF", "x");
		mobile = "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
		otherMobile = "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
		farmer = db.farmerWithPortal(center, mobile, "SMARTPHONE", encoder.encode(PASSWORD));
		otherFarmer = db.farmerWithPortal(center, otherMobile, "SMARTPHONE", encoder.encode(PASSWORD));
		for (String id : List.of(farmer, otherFarmer)) {
			String intake = db.intake(id, center);
			db.ledgerForIntake(id, intake, "10.00");
			db.smsReceipt(intake);
			db.disbursement(id, admin, "5.00", "CONFIRMED", "CASH", null);
			db.inquiry(id, center);
			jdbcTemplate.update("INSERT INTO farmer_portal_session (session_id, farmer_id, session_token, expires_at) "
					+ "VALUES (?, ?, 'fingerprint', ?)", DbFixtures.id(), id, LocalDateTime.of(2030, 1, 1, 0, 0));
			jdbcTemplate.update("UPDATE farmer SET contact_details = ?, consent_signature_captured = 1, "
					+ "consent_timestamp = ? WHERE farmer_id = ?", PiiFixtures.cipher(id, "Near the well"),
					LocalDateTime.of(2026, 10, 1, 8, 0), id);
		}
	}

	private static JwtAuthentication principal(Role role, String center, String id) {
		return new JwtAuthentication(new AuthenticatedPrincipal(id, role, center, null));
	}

	private String call(MockHttpServletRequestBuilder request, JwtAuthentication caller, int expected)
			throws Exception {
		request.with(authentication(caller));
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private String log(String farmerId, String type, int expected) throws Exception {
		return call(post(REQUESTS).contentType("application/json")
				.content("{\"farmerId\":\"" + farmerId + "\",\"requestType\":\"" + type + "\"}"),
				principal(Role.COLLECTION_CENTER_STAFF, center, staff), expected);
	}

	private String fulfil(String requestId, int expected) throws Exception {
		return call(post(REQUESTS + "/" + requestId + "/fulfil"), principal(Role.COLLECTION_CENTER_ADMIN, center, admin),
				expected);
	}

	private String erase(String farmerId) throws Exception {
		String id = JsonPath.read(log(farmerId, "ERASURE", 201), "$.data.requestId");
		return fulfil(id, 200);
	}

	/** The financial rows of a Farmer as the database holds them, to compare byte for byte. */
	private List<Map<String, Object>> financialRows(String farmerId) {
		List<Map<String, Object>> rows = new java.util.ArrayList<>();
		rows.addAll(jdbcTemplate.queryForList("SELECT * FROM ledger_entry WHERE farmer_id = ? ORDER BY ledger_entry_id",
				farmerId));
		rows.addAll(jdbcTemplate.queryForList("SELECT * FROM milk_intake_record WHERE farmer_id = ? ORDER BY intake_id",
				farmerId));
		rows.addAll(jdbcTemplate.queryForList("SELECT * FROM disbursement WHERE farmer_id = ? ORDER BY disbursement_id",
				farmerId));
		rows.addAll(jdbcTemplate.queryForList("SELECT r.sms_receipt_id, r.intake_id, r.volume_liters, r.lr_clr, "
				+ "r.fat_percent, r.snf_percent, r.accumulated_ledger_balance, r.delivery_timestamp "
				+ "FROM sms_receipt r JOIN milk_intake_record i ON i.intake_id = r.intake_id WHERE i.farmer_id = ? "
				+ "ORDER BY r.sms_receipt_id", farmerId));
		rows.addAll(jdbcTemplate.queryForList("SELECT * FROM inquiry WHERE farmer_id = ? ORDER BY inquiry_id", farmerId));
		return rows;
	}

	private Map<String, Object> farmerRow(String farmerId) {
		return jdbcTemplate.queryForMap("SELECT * FROM farmer WHERE farmer_id = ?", farmerId);
	}

	// Given a Farmer with an Intake, a Ledger entry, an SMS Receipt, a Disbursement, an Inquiry, a Portal credential and
	//       a Portal session, and another Farmer of the same center with the same kinds of rows
	// When the Admin fulfils an ERASURE request for the first Farmer
	// Then exactly the personal fields of that Farmer are pseudonymised (mobile number, hash, contact, bank fields,
	//      Portal credential, erased_at), the Portal sessions and the receipt numbers are replaced, and every financial
	//      row and Inquiry is byte for byte unchanged; the other Farmer is untouched
	@Test
	void reqFuncPdpa3_givenErasure_whenFulfilled_thenOnlyPersonalFieldsPseudonymised() throws Exception {
		Map<String, Object> before = farmerRow(farmer);
		List<Map<String, Object>> financialBefore = financialRows(farmer);
		Map<String, Object> otherBefore = farmerRow(otherFarmer);
		List<Map<String, Object>> otherFinancialBefore = financialRows(otherFarmer);
		String placeholder = ErasurePlaceholder.text(farmer);

		String response = erase(farmer);

		assertThat((String) JsonPath.read(response, "$.data.farmerId")).isEqualTo(farmer);
		assertThat((String) JsonPath.read(response, "$.data.message")).contains("Financial records")
				.contains("retained");
		Map<String, Object> after = farmerRow(farmer);
		assertThat((String) after.get("mobile_number")).startsWith("v1:").doesNotContain(mobile);
		assertThat(PiiFixtures.reveal(farmer, (String) after.get("mobile_number"))).isEqualTo(placeholder);
		assertThat(after.get("mobile_number_hash")).isEqualTo(PiiFixtures.hash(placeholder))
				.isNotEqualTo(PiiFixtures.hash(mobile));
		for (String column : List.of("contact_details", "bank_name", "bank_account_number",
				"bank_account_holder_name", "portal_credentials_hash")) {
			assertThat(after.get(column)).as(column).isNull();
		}
		assertThat(after.get("erased_at")).isEqualTo(LocalDateTime.of(2026, 11, 2, 6, 0, 0));
		// Everything else on the Farmer row stays: id, center, phone type, consent, balance, created_at.
		for (String column : List.of("farmer_id", "collection_center_id", "phone_type",
				"consent_signature_captured", "consent_timestamp", "ledger_balance", "created_at")) {
			assertThat(after.get(column)).as(column).isEqualTo(before.get(column));
		}
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM farmer_portal_session WHERE farmer_id = ?",
				Integer.class, farmer)).isZero();
		for (String stored : jdbcTemplate.queryForList("SELECT r.farmer_mobile_number FROM sms_receipt r JOIN "
				+ "milk_intake_record i ON i.intake_id = r.intake_id WHERE i.farmer_id = ?", String.class, farmer)) {
			assertThat(PiiFixtures.reveal(farmer, stored)).isEqualTo(placeholder);
		}
		assertThat(financialRows(farmer)).isEqualTo(financialBefore);

		assertThat(farmerRow(otherFarmer)).isEqualTo(otherBefore);
		assertThat(financialRows(otherFarmer)).isEqualTo(otherFinancialBefore);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM farmer_portal_session WHERE farmer_id = ?",
				Integer.class, otherFarmer)).isEqualTo(1);
		assertThat(PiiFixtures.mobileOf(jdbcTemplate, otherFarmer)).isEqualTo(otherMobile);
	}

	// Given an erased Farmer
	// When the Farmer tries to log in to the Farmer Portal with the old number and password, and Staff search the list
	//      for the old number
	// Then login is 401 and the list has no match
	@Test
	void reqFuncPdpa3_givenErasedFarmer_whenLoggingInOrSearching_thenNoMatch() throws Exception {
		String login = "{\"mobileNumber\":\"" + mobile + "\",\"password\":\"" + PASSWORD + "\"}";
		mockMvc.perform(post("/api/v1/auth/portal/login").contentType("application/json").content(login))
				.andExpect(status().isOk());

		erase(farmer);

		mockMvc.perform(post("/api/v1/auth/portal/login").contentType("application/json").content(login))
				.andExpect(status().isUnauthorized());
		String search = call(get("/api/v1/farmers?search=" + mobile),
				principal(Role.COLLECTION_CENTER_STAFF, center, staff), 200);
		assertThat((Integer) JsonPath.read(search, "$.meta.total")).isZero();
		// The old number can be registered again as a new Farmer: the erased one no longer holds it.
		call(post("/api/v1/farmers").contentType("application/json")
				.content("{\"mobileNumber\":\"" + mobile + "\",\"phoneType\":\"FEATURE_PHONE\"}"),
				principal(Role.COLLECTION_CENTER_STAFF, center, staff), 201);
	}

	// Given an erased Farmer
	// When a second ERASURE request is logged, a second fulfil of the first is tried, and an ACCESS request is logged
	//      and fulfilled
	// Then 409 "Farmer already erased", 409 "Request already fulfilled", and the ACCESS export shows the profile as
	//      erased with erasedAt set (ADR-0015 D14, D15)
	@Test
	void reqFuncPdpa3_givenErasedFarmer_whenRepeatingOrAccessing_thenD14AndD15Hold() throws Exception {
		String erasureId = JsonPath.read(log(farmer, "ERASURE", 201), "$.data.requestId");
		fulfil(erasureId, 200);
		Map<String, Object> resolved = jdbcTemplate.queryForMap(
				"SELECT * FROM data_subject_request WHERE request_id = ?", erasureId);

		assertThat(log(farmer, "ERASURE", 409)).contains("Farmer already erased");
		assertThat(fulfil(erasureId, 409)).contains("Request already fulfilled");
		assertThat(jdbcTemplate.queryForMap("SELECT * FROM data_subject_request WHERE request_id = ?", erasureId))
				.isEqualTo(resolved);

		String accessId = JsonPath.read(log(farmer, "ACCESS", 201), "$.data.requestId");
		String export = fulfil(accessId, 200);
		assertThat((String) JsonPath.read(export, "$.data.profile.farmerId")).isEqualTo(farmer);
		assertThat((Object) JsonPath.read(export, "$.data.profile.mobileNumber")).isNull();
		assertThat((Object) JsonPath.read(export, "$.data.profile.contactDetails")).isNull();
		assertThat((Object) JsonPath.read(export, "$.data.profile.bankAccountLastFour")).isNull();
		assertThat((String) JsonPath.read(export, "$.data.profile.erasedAt")).isEqualTo("2026-11-02T06:00:00");
		assertThat((List<?>) JsonPath.read(export, "$.data.ledgerEntries")).hasSize(1);
		assertThat(export).doesNotContain(mobile, "ERASED:", "Near the well");
	}

	// Given a Farmer with consent
	// When an Intake is recorded before and after the erasure
	// Then the first is 201 and the second is the Farmer-not-registered 404, with no Intake row and no SMS to the
	//      placeholder number (ADR-0015 D16)
	@Test
	void reqFuncPdpa3_givenErasedFarmer_whenRecordingIntake_thenRefusedAndNothingSent() throws Exception {
		String body = "{\"farmerId\":\"" + farmer + "\",\"collectionCenterId\":\"" + center
				+ "\",\"volumeLiters\":10,\"lr\":30,\"fatPercent\":4.0}";
		JwtAuthentication staffCaller = principal(Role.COLLECTION_CENTER_STAFF, center, staff);
		call(post("/api/v1/intakes").header("Idempotency-Key", java.util.UUID.randomUUID().toString()).contentType("application/json").content(body), staffCaller, 201);
		int intakes = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM milk_intake_record WHERE farmer_id = ?",
				Integer.class, farmer);
		int entries = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ledger_entry WHERE farmer_id = ?",
				Integer.class, farmer);

		erase(farmer);

		assertThat(call(post("/api/v1/intakes").header("Idempotency-Key", java.util.UUID.randomUUID().toString()).contentType("application/json").content(body), staffCaller, 404))
				.isEqualTo(NOT_REGISTERED);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM milk_intake_record WHERE farmer_id = ?",
				Integer.class, farmer)).isEqualTo(intakes);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ledger_entry WHERE farmer_id = ?", Integer.class,
				farmer)).isEqualTo(entries);
		assertThat(fakeSmsGateway.callCount()).isZero();
	}

	// Given a Farmer with bank details
	// When the Farmer is erased
	// Then the bank columns are NULL, and the Proof of Payment reference of a Disbursement is untouched (the files stay,
	//      which TBD-33 keeps open)
	@Test
	void reqFuncPdpa3_givenBankDetailsAndProofReference_whenErased_thenBankColumnsClearedProofReferenceKept()
			throws Exception {
		call(put("/api/v1/farmers/" + farmer + "/bank-details").contentType("application/json")
				.content("{\"bankName\":\"Fake Bank\",\"accountNumber\":\"ACC-1234567890\","
						+ "\"accountHolderName\":\"A. Holder\"}"),
				principal(Role.COLLECTION_CENTER_STAFF, center, staff), 200);
		jdbcTemplate.update("UPDATE disbursement SET proof_of_payment_file_ref = 'fake-ref' WHERE farmer_id = ?", farmer);

		erase(farmer);

		Map<String, Object> row = farmerRow(farmer);
		assertThat(row.get("bank_name")).isNull();
		assertThat(row.get("bank_account_number")).isNull();
		assertThat(row.get("bank_account_holder_name")).isNull();
		assertThat(jdbcTemplate.queryForObject("SELECT proof_of_payment_file_ref FROM disbursement WHERE farmer_id = ?",
				String.class, farmer)).isEqualTo("fake-ref");
	}
}
