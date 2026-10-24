package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/**
 * POST /api/v1/disbursements/:id/flag and /:id/reversal on a real MySQL 8.4 with the real service, repository, Ledger and
 * encrypted storage, and real login tokens (REQ-FUNC-DISB.6, .7, .8; INV-07, INV-08; REQ-NF-RELY-5.5; ADR-0011).
 * Deliberately NOT @Transactional: a failed Reversal must roll back for real and its file must be compensated. Rows are
 * committed and deleted in @AfterEach. DISB.8 cases are PENDING TBD-03 (self-approval is the adopted interpretation).
 * Fake values only. Traceability (SRS Appendix F): TC-BB-DISB-06, -07, -08, TC-WB-DISB-06, -07, -08.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class DisbursementFlagReversalIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Test-Pass-4242";
	private static final String INVALID = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\",\"meta\":null}";
	private static final String NOT_FLAGGABLE = "{\"success\":false,\"data\":null,\"error\":"
			+ "\"Only a CONFIRMED Disbursement may be flagged for reversal\",\"meta\":null}";
	private static final String NOT_FLAGGED = "{\"success\":false,\"data\":null,\"error\":"
			+ "\"Disbursement must be flagged before a Reversal can be created\",\"meta\":null}";
	private static final String BAD_JUSTIFICATION = "{\"success\":false,\"data\":null,\"error\":"
			+ "\"A Proof of Payment / justification file is required for a Reversal\",\"meta\":null}";
	private static final String ALREADY_REVERSED = "{\"success\":false,\"data\":null,\"error\":"
			+ "\"Disbursement has already been reversed\",\"meta\":null}";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\","
			+ "\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";
	private static final byte[] PDF = DisbursementTestSupport.PDF_TEXT.getBytes(StandardCharsets.UTF_8);
	private static final String UUID_NAME = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.pdf";
	private static final String CORE_COLUMNS = "SELECT farmer_id, amount, method, disbursement_date, frequency_context, "
			+ "initiating_staff_id, proof_of_payment_file_ref, reversal_of_disbursement_id FROM disbursement "
			+ "WHERE disbursement_id = ?";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private ProofStorage storage;
	@Autowired
	private ProofStorageProperties proofProperties;
	@Autowired
	private Clock clock;

	private DisbursementTestSupport support;
	private Path storageDir;
	private Set<String> filesBefore;
	private String center;
	private String adminId;
	private String adminToken;

	@BeforeEach
	void setUp() throws Exception {
		support = new DisbursementTestSupport(jdbcTemplate);
		storageDir = Path.of(proofProperties.storageDir()).toAbsolutePath().normalize();
		filesBefore = DisbursementTestSupport.storedFiles(storageDir);
		center = support.center();
		adminId = support.admin(center, encoder.encode(PASSWORD));
		adminToken = login(adminId);
	}

	@AfterEach
	void cleanUp() throws Exception {
		for (String name : DisbursementTestSupport.newFiles(storageDir, filesBefore)) {
			Files.deleteIfExists(storageDir.resolve(name));
		}
		support.cleanUp();
	}

	private String login(String staffId) throws Exception {
		String body = mockMvc.perform(post("/api/v1/auth/staff/login").contentType("application/json")
				.content("{\"username\":\"" + support.username(staffId) + "\",\"password\":\"" + PASSWORD + "\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private String flag(String id, String json, String token, int expected) throws Exception {
		var request = post("/api/v1/disbursements/" + id + "/flag").contentType("application/json").content(json);
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
	}

	private String reverse(String id, MockMultipartFile file, String reason, String token, int expected)
			throws Exception {
		MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/disbursements/" + id + "/reversal");
		if (file != null) {
			request.file(file);
		}
		if (reason != null) {
			request.param("reason", reason);
		}
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
	}

	private static MockMultipartFile pdf() {
		return new MockMultipartFile("justificationFile", "why.pdf", "application/pdf", PDF);
	}

	/** Uploads the Proof of Payment through the API, so the Disbursement is really CONFIRMED with its decrease. */
	private String confirmed(String farmer, String amount, String method) throws Exception {
		String id = support.initiated(farmer, adminId, amount, method);
		mockMvc.perform(multipart(org.springframework.http.HttpMethod.PUT, "/api/v1/disbursements/" + id + "/proof-of-payment")
				.file(new MockMultipartFile("proofFile", "p.pdf", "application/pdf", PDF))
				.header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
		return id;
	}

	private String flaggedViaApi(String farmer, String amount, String method) throws Exception {
		String id = confirmed(farmer, amount, method);
		flag(id, "{\"reason\":\"wrong amount\"}", adminToken, 200);
		return id;
	}

	private Map<String, Object> core(String id) {
		return jdbcTemplate.queryForMap(CORE_COLUMNS, id);
	}

	private List<Map<String, Object>> reversalsOf(String original) {
		return jdbcTemplate.queryForList("SELECT * FROM disbursement WHERE reversal_of_disbursement_id = ?", original);
	}

	private boolean audit(String farmerId) throws Exception {
		String json = mockMvc.perform(get("/api/v1/farmers/" + farmerId + "/ledger/audit")
				.header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString();
		return JsonPath.read(json, "$.data.consistent");
	}

	// ---- flag ---------------------------------------------------------------------------------------------

	// Given a CONFIRMED Disbursement (Proof of Payment uploaded through the API)
	// When the Admin flags it with a reason
	// Then 200 with status DISPUTED; the reason is stored; farmer_id, amount, method, disbursement_date, frequency,
	//      staff and the proof reference are identical to before; the balance and the entry count are unchanged; the row
	//      still exists (DISB.6 Gherkin, INV-08)
	@Test
	void reqFuncDisb6_givenConfirmed_whenFlagged_then200DisputedCoreFieldsAndLedgerUnchanged() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String id = confirmed(farmer, "40.00", "CASH");
		Map<String, Object> before = core(id);
		BigDecimal balance = support.balance(farmer);
		int entries = support.entryCount(farmer);

		String json = flag(id, "{\"reason\":\"  wrong Farmer  \"}", adminToken, 200);

		assertThat(json).contains("\"status\":\"DISPUTED\"", "\"amount\":40.00");
		assertThat((Map<String, Object>) JsonPath.read(json, "$.data")).containsOnlyKeys("disbursementId", "farmerId",
				"initiatingStaffId", "method", "amount", "date", "frequencyContext", "status");
		assertThat(support.status(id)).isEqualTo("DISPUTED");
		assertThat(jdbcTemplate.queryForObject("SELECT dispute_reason FROM disbursement WHERE disbursement_id = ?",
				String.class, id)).isEqualTo("wrong Farmer");
		assertThat(core(id)).isEqualTo(before);
		assertThat(support.balance(farmer)).isEqualByComparingTo(balance);
		assertThat(support.entryCount(farmer)).isEqualTo(entries);
		assertThat(support.disbursementCount(farmer)).isEqualTo(1);
	}

	// Given an INITIATED, a DISPUTED and a Reversal row
	// When each is flagged
	// Then 409 with the exact body, and nothing changes
	@Test
	void reqFuncDisb6_givenNotFlaggable_whenFlagged_then409ExactBody() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String initiated = support.initiated(farmer, adminId, "10.00", "CASH");
		String disputed = flaggedViaApi(farmer, "10.00", "CASH");
		String reversal = reverseOk(disputed);

		assertThat(flag(initiated, "{\"reason\":\"r\"}", adminToken, 409)).isEqualTo(NOT_FLAGGABLE);
		assertThat(flag(disputed, "{\"reason\":\"r\"}", adminToken, 409)).isEqualTo(NOT_FLAGGABLE);
		assertThat(flag(reversal, "{\"reason\":\"r\"}", adminToken, 409)).isEqualTo(NOT_FLAGGABLE);

		assertThat(support.status(initiated)).isEqualTo("INITIATED");
		assertThat(support.status(reversal)).isEqualTo("CONFIRMED");
	}

	// Given a CONFIRMED Disbursement
	// When flagged with a blank, 501-character or missing reason, an empty or malformed body
	// Then 400 "Invalid request" each time; it stays CONFIRMED. A 500-character reason is accepted.
	@Test
	void reqFuncDisb6_givenBadReason_whenFlagged_then400InvalidRequest() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String id = confirmed(farmer, "10.00", "CASH");

		for (String body : new String[] { "{\"reason\":\"\"}", "{\"reason\":\"   \"}", "{}", "{\"reason\":null}",
				"{\"reason\":\"" + "x".repeat(501) + "\"}", "{not json", "" }) {
			assertThat(flag(id, body, adminToken, 400)).as(body.length() > 40 ? "long reason" : body).isEqualTo(INVALID);
		}
		assertThat(support.status(id)).isEqualTo("CONFIRMED");

		flag(id, "{\"reason\":\"" + "y".repeat(500) + "\"}", adminToken, 200);
		assertThat(support.status(id)).isEqualTo("DISPUTED");
	}

	// Given another center's Disbursement, an unknown id, a Staff token and no token
	// When flagging
	// Then 404 for the first two (same body), 403 for Staff, 401 without a token; nothing changes
	@Test
	void reqFuncDisb6_givenForeignUnknownStaffOrNoToken_whenFlagging_then404Or403Or401() throws Exception {
		String otherCenter = support.center();
		String otherAdmin = support.admin(otherCenter, encoder.encode(PASSWORD));
		String foreignFarmer = support.farmerBackedByLedger(otherCenter, "100.00", false);
		String foreign = support.initiated(foreignFarmer, otherAdmin, "10.00", "CASH");
		jdbcTemplate.update("UPDATE disbursement SET status = 'CONFIRMED' WHERE disbursement_id = ?", foreign);
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String own = confirmed(farmer, "10.00", "CASH");
		String staffToken = login(support.staffMember(center, encoder.encode(PASSWORD)));

		assertThat(flag(foreign, "{\"reason\":\"r\"}", adminToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(flag("no-such-id", "{\"reason\":\"r\"}", adminToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(flag(own, "{\"reason\":\"r\"}", staffToken, 403)).isEqualTo(FORBIDDEN);
		assertThat(flag(own, "{\"reason\":\"r\"}", null, 401)).isEqualTo(UNAUTHORIZED);

		assertThat(support.status(foreign)).isEqualTo("CONFIRMED");
		assertThat(support.status(own)).isEqualTo("CONFIRMED");
	}

	// ---- reversal -----------------------------------------------------------------------------------------

	private String reverseOk(String original) throws Exception {
		String json = reverse(original, pdf(), "wrong amount", adminToken, 201);
		return JsonPath.read(json, "$.data.disbursementId");
	}

	// Given a flagged original of X = 40.00 (balance 60.00 after its confirmation)
	// When the same Admin who flagged it creates the Reversal with a justification file and a reason
	// Then 201 with the original's id as reversalOfDisbursementId; the new row is CONFIRMED with the original's farmer,
	//      method, amount, today's date, the caller as staff, a justification reference and no proof reference; the
	//      original is still DISPUTED and unchanged; the balance rose by exactly X; exactly one new ledger entry,
	//      REVERSAL_INCREASE, positive, sourced from the Reversal; the audit is consistent; the justification file is
	//      encrypted and reads back (DISB.7 Gherkin, INV-07)
	@Test
	void reqFuncDisb7_givenFlaggedOriginal_whenReversed_then201RowLedgerAndFileAsSpecified() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", true);
		String original = flaggedViaApi(farmer, "40.00", "BANK");
		Map<String, Object> originalBefore = core(original);
		assertThat(support.balance(farmer)).isEqualByComparingTo("60.00");
		int entries = support.entryCount(farmer);

		String json = reverse(original, pdf(), "wrong amount", adminToken, 201);

		assertThat((Map<String, Object>) JsonPath.read(json, "$.data")).containsOnlyKeys("disbursementId", "farmerId",
				"initiatingStaffId", "method", "amount", "date", "frequencyContext", "status",
				"reversalOfDisbursementId");
		assertThat((String) JsonPath.read(json, "$.data.reversalOfDisbursementId")).isEqualTo(original);
		assertThat(json).contains("\"status\":\"CONFIRMED\"", "\"amount\":40.00", "\"method\":\"BANK\"");
		String reversal = JsonPath.read(json, "$.data.disbursementId");
		Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM disbursement WHERE disbursement_id = ?", reversal);
		assertThat(row.get("status")).isEqualTo("CONFIRMED");
		assertThat(row.get("farmer_id")).isEqualTo(farmer);
		assertThat(row.get("method")).isEqualTo("BANK");
		assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("40.00");
		assertThat(row.get("frequency_context")).isEqualTo(originalBefore.get("frequency_context"));
		assertThat(row.get("disbursement_date").toString()).isEqualTo(LocalDate.now(clock).toString());
		assertThat(row.get("initiating_staff_id")).isEqualTo(adminId);
		assertThat(row.get("reversal_of_disbursement_id")).isEqualTo(original);
		assertThat(row.get("proof_of_payment_file_ref")).isNull();
		assertThat(row.get("dispute_reason")).isNull();
		String reference = (String) row.get("reversal_justification_file_ref");
		assertThat(reference).isNotNull().matches(UUID_NAME);
		assertThat(storage.read(reference)).isEqualTo(PDF);
		assertThat(new String(Files.readAllBytes(storageDir.resolve(reference + ".enc")), StandardCharsets.ISO_8859_1))
				.doesNotContain("fake proof body");
		assertThat(support.status(original)).isEqualTo("DISPUTED");
		assertThat(core(original)).isEqualTo(originalBefore);
		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
		assertThat(support.entryCount(farmer)).isEqualTo(entries + 1);
		Map<String, Object> entry = jdbcTemplate.queryForMap("SELECT * FROM ledger_entry WHERE source_disbursement_id = ? "
				+ "AND event_type = 'REVERSAL_INCREASE'", reversal);
		assertThat((BigDecimal) entry.get("amount")).isEqualByComparingTo("40.00");
		assertThat(entry.get("source_intake_id")).isNull();
		assertThat((BigDecimal) entry.get("resulting_balance")).isEqualByComparingTo("100.00");
		assertThat(audit(farmer)).isTrue();
	}

	// PENDING TBD-03 (self-approved Reversal is the adopted interpretation)
	// Given an original flagged by Admin A
	// When Admin A reverses it, and in a second case a DIFFERENT Admin B of the same center does
	// Then both are 201 and the staff of the Reversal row is the caller: the approver is never validated (DISB.8 Gherkin)
	@Test
	void reqFuncDisb8_pendingTbd03_givenSameOrDifferentAdmin_whenReversed_thenBothAcceptedWithoutApproverCheck()
			throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String flaggedByA = flaggedViaApi(farmer, "10.00", "CASH");
		String sameAdmin = reverseOk(flaggedByA);
		String otherAdminId = support.admin(center, encoder.encode(PASSWORD));
		String otherToken = login(otherAdminId);
		String second = flaggedViaApi(farmer, "20.00", "CASH");

		String json = reverse(second, pdf(), "reason", otherToken, 201);

		assertThat(jdbcTemplate.queryForObject("SELECT initiating_staff_id FROM disbursement WHERE disbursement_id = ?",
				String.class, sameAdmin)).isEqualTo(adminId);
		assertThat(jdbcTemplate.queryForObject("SELECT initiating_staff_id FROM disbursement WHERE disbursement_id = ?",
				String.class, (String) JsonPath.read(json, "$.data.disbursementId"))).isEqualTo(otherAdminId);
		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
	}

	// Given an original flagged when the Farmer's balance is 0.00 (the whole balance was paid out)
	// When it is reversed
	// Then 201 and the balance is the original amount again (an increase never needs balance)
	@Test
	void reqFuncDisb7_givenZeroBalance_whenReversed_then201AndBalanceRestored() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "50.00", false);
		String original = flaggedViaApi(farmer, "50.00", "CASH");
		assertThat(support.balance(farmer)).isEqualByComparingTo("0.00");

		reverse(original, pdf(), "reason", adminToken, 201);

		assertThat(support.balance(farmer)).isEqualByComparingTo("50.00");
		assertThat(audit(farmer)).isTrue();
	}

	// Given an INITIATED and a CONFIRMED (not flagged) original, with a missing reason and a missing file
	// When a Reversal is attempted
	// Then 400 "must be flagged" (the state is checked first); no row, entry or file
	@Test
	void reqFuncDisb7_givenNotFlaggedOriginal_whenReversed_then400StateTextFirst() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String initiated = support.initiated(farmer, adminId, "10.00", "CASH");
		String confirmed = confirmed(farmer, "10.00", "CASH");
		Set<String> files = DisbursementTestSupport.storedFiles(storageDir);
		int entries = support.entryCount(farmer);

		assertThat(reverse(initiated, pdf(), "r", adminToken, 400)).isEqualTo(NOT_FLAGGED);
		assertThat(reverse(confirmed, pdf(), "r", adminToken, 400)).isEqualTo(NOT_FLAGGED);
		assertThat(reverse(confirmed, null, null, adminToken, 400)).isEqualTo(NOT_FLAGGED);

		assertThat(reversalsOf(confirmed)).isEmpty();
		assertThat(DisbursementTestSupport.storedFiles(storageDir)).isEqualTo(files);
		assertThat(support.entryCount(farmer)).isEqualTo(entries);
	}

	// Given a flagged original
	// When the justification is missing, empty, text, a spoofed PDF (right Content-Type, wrong bytes) or oversize
	// Then 400 with the justification text each time; no Reversal row, no ledger entry, no new file, balance unchanged
	@Test
	void reqFuncDisb7_givenInvalidJustification_whenReversed_then400ExactBodyAndNothingChanges() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String original = flaggedViaApi(farmer, "40.00", "CASH");
		Set<String> files = DisbursementTestSupport.storedFiles(storageDir);
		int entries = support.entryCount(farmer);
		byte[] oversize = new byte[(int) proofProperties.maxBytes() + 1];
		System.arraycopy(PDF, 0, oversize, 0, PDF.length);
		MockMultipartFile[] bad = { null,
				new MockMultipartFile("other", "x.pdf", "application/pdf", PDF),
				new MockMultipartFile("justificationFile", "e.pdf", "application/pdf", new byte[0]),
				new MockMultipartFile("justificationFile", "n.txt", "text/plain", "just some text".getBytes()),
				new MockMultipartFile("justificationFile", "fake.pdf", "application/pdf", "not a pdf at all".getBytes()),
				new MockMultipartFile("justificationFile", "big.pdf", "application/pdf", oversize) };

		for (MockMultipartFile file : bad) {
			assertThat(reverse(original, file, "reason", adminToken, 400)).isEqualTo(BAD_JUSTIFICATION);
		}

		assertThat(reversalsOf(original)).isEmpty();
		assertThat(DisbursementTestSupport.storedFiles(storageDir)).isEqualTo(files);
		assertThat(support.entryCount(farmer)).isEqualTo(entries);
		assertThat(support.balance(farmer)).isEqualByComparingTo("60.00");
	}

	// Given a flagged original
	// When the reason is missing, blank or 501 characters (the file is valid, or also missing)
	// Then 400 "Invalid request" (the reason is checked before the justification); nothing changes
	@Test
	void reqFuncDisb7_givenBadReason_whenReversed_then400InvalidRequest() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String original = flaggedViaApi(farmer, "40.00", "CASH");
		Set<String> files = DisbursementTestSupport.storedFiles(storageDir);

		assertThat(reverse(original, pdf(), null, adminToken, 400)).isEqualTo(INVALID);
		assertThat(reverse(original, pdf(), "   ", adminToken, 400)).isEqualTo(INVALID);
		assertThat(reverse(original, pdf(), "x".repeat(501), adminToken, 400)).isEqualTo(INVALID);
		assertThat(reverse(original, null, null, adminToken, 400)).isEqualTo(INVALID);

		assertThat(reversalsOf(original)).isEmpty();
		assertThat(DisbursementTestSupport.storedFiles(storageDir)).isEqualTo(files);
	}

	// Given an original that already has a Reversal
	// When a second Reversal is attempted
	// Then 409 with the exact body, and no second row, ledger entry or file
	@Test
	void reqFuncDisb7_givenAlreadyReversed_whenReversedAgain_then409AndNothingAdded() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String original = flaggedViaApi(farmer, "40.00", "CASH");
		reverseOk(original);
		Set<String> files = DisbursementTestSupport.storedFiles(storageDir);
		int entries = support.entryCount(farmer);

		assertThat(reverse(original, pdf(), "again", adminToken, 409)).isEqualTo(ALREADY_REVERSED);

		assertThat(reversalsOf(original)).hasSize(1);
		assertThat(support.entryCount(farmer)).isEqualTo(entries);
		assertThat(DisbursementTestSupport.storedFiles(storageDir)).isEqualTo(files);
		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
	}

	// Given another center's flagged original, an unknown id, a Staff token and no token
	// When reversing
	// Then 404 for the first two (same body), 403 for Staff, 401 without a token; nothing changes
	@Test
	void reqFuncDisb7_givenForeignUnknownStaffOrNoToken_whenReversing_then404Or403Or401() throws Exception {
		String otherCenter = support.center();
		String otherAdmin = support.admin(otherCenter, encoder.encode(PASSWORD));
		String foreignFarmer = support.farmerBackedByLedger(otherCenter, "100.00", false);
		String foreign = support.initiated(foreignFarmer, otherAdmin, "10.00", "CASH");
		jdbcTemplate.update("UPDATE disbursement SET status = 'DISPUTED' WHERE disbursement_id = ?", foreign);
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String own = flaggedViaApi(farmer, "10.00", "CASH");
		String staffToken = login(support.staffMember(center, encoder.encode(PASSWORD)));
		Set<String> files = DisbursementTestSupport.storedFiles(storageDir);

		assertThat(reverse(foreign, pdf(), "r", adminToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(reverse("no-such-id", pdf(), "r", adminToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(reverse(own, pdf(), "r", staffToken, 403)).isEqualTo(FORBIDDEN);
		assertThat(reverse(own, pdf(), "r", null, 401)).isEqualTo(UNAUTHORIZED);

		assertThat(reversalsOf(foreign)).isEmpty();
		assertThat(reversalsOf(own)).isEmpty();
		assertThat(DisbursementTestSupport.storedFiles(storageDir)).isEqualTo(files);
	}

	// Given a flagged original with FLAGGED status (the reserved synonym, set by SQL)
	// When it is reversed
	// Then 201: FLAGGED is accepted wherever a flagged status is read
	@Test
	void reqFuncDisb7_givenFlaggedSynonym_whenReversed_then201() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String original = flaggedViaApi(farmer, "30.00", "CASH");
		jdbcTemplate.update("UPDATE disbursement SET status = 'FLAGGED' WHERE disbursement_id = ?", original);

		reverse(original, pdf(), "reason", adminToken, 201);

		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
	}
}
