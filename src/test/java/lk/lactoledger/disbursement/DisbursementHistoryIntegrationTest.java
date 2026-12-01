package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * GET /api/v1/disbursements/:id/history and the correcting Disbursement on a real MySQL 8.4 with real login tokens
 * (REQ-FUNC-DISB.9, .10; Rule 7 items 3 and 4; REQ-NF-PERF-1.4; ADR-0012). Committed data, deleted in @AfterEach.
 * created_at is set by SQL wherever the order matters, so no test depends on same-second ties. Fake values only.
 * Traceability (SRS Appendix F): TC-BB-DISB-09, TC-BB-DISB-10, TC-WB-DISB-09.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class DisbursementHistoryIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Test-Pass-4242";
	private static final String INVALID = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\",\"meta\":null}";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\","
			+ "\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";
	private static final byte[] PDF = DisbursementTestSupport.PDF_TEXT.getBytes(StandardCharsets.UTF_8);

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private ProofStorageProperties proofProperties;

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

	private String body(String url, String token, int expected) throws Exception {
		var request = get(url);
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
	}

	private String confirmedViaApi(String farmer, String amount) throws Exception {
		String id = support.initiated(farmer, adminId, amount, "CASH");
		mockMvc.perform(multipart(HttpMethod.PUT, "/api/v1/disbursements/" + id + "/proof-of-payment")
				.file(new MockMultipartFile("proofFile", "p.pdf", "application/pdf", PDF))
				.header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
		return id;
	}

	private String flaggedAndReversed(String original) throws Exception {
		mockMvc.perform(post("/api/v1/disbursements/" + original + "/flag").contentType("application/json")
				.content("{\"reason\":\"wrong amount\"}").header("Authorization", "Bearer " + adminToken))
				.andExpect(status().isOk());
		String json = mockMvc.perform(multipart("/api/v1/disbursements/" + original + "/reversal")
				.file(new MockMultipartFile("justificationFile", "why.pdf", "application/pdf", PDF))
				.param("reason", "wrong amount").header("Authorization", "Bearer " + adminToken))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(json, "$.data.disbursementId");
	}

	private String correctingViaApi(String farmer, String amount) throws Exception {
		String json = mockMvc.perform(post("/api/v1/disbursements").contentType("application/json")
				.header("Idempotency-Key", java.util.UUID.randomUUID().toString())
				.content("{\"farmerId\":\"" + farmer + "\",\"method\":\"CASH\",\"amount\":" + amount
						+ ",\"date\":\"2026-10-25\",\"frequencyContext\":\"MONTHLY\"}")
				.header("Authorization", "Bearer " + adminToken)).andExpect(status().isCreated()).andReturn()
				.getResponse().getContentAsString();
		return JsonPath.read(json, "$.data.disbursementId");
	}

	private void setCreatedAt(String id, String timestamp) {
		jdbcTemplate.update("UPDATE disbursement SET created_at = ? WHERE disbursement_id = ?", timestamp, id);
	}

	private Map<String, Object> rawRow(String id) {
		return jdbcTemplate.queryForMap("SELECT * FROM disbursement WHERE disbursement_id = ?", id);
	}

	private static List<String> ids(String json) {
		return JsonPath.read(json, "$.data[*].disbursementId");
	}

	// Given a Farmer with an original that was flagged and reversed
	// When a brand-new Disbursement is created for the same Farmer through POST /api/v1/disbursements, and confirmed
	// Then it is INITIATED with a NEW id, the original and the Reversal rows are byte-for-byte unchanged, and the balance
	//      moves only when the new one is confirmed (DISB.9 Gherkin, Rule 7 item 3)
	@Test
	void reqFuncDisb9_givenReversedOriginal_whenCorrectingDisbursementCreated_thenNewRowAndOldRowsUnchanged()
			throws Exception {
		String farmer = support.farmerBackedByLedger(center, "500.00", false);
		String original = confirmedViaApi(farmer, "100.00");
		String reversal = flaggedAndReversed(original);
		Map<String, Object> originalBefore = rawRow(original);
		Map<String, Object> reversalBefore = rawRow(reversal);
		assertThat(support.balance(farmer)).isEqualByComparingTo("500.00");

		String corrected = correctingViaApi(farmer, "80");

		assertThat(corrected).isNotIn(original, reversal);
		assertThat(support.status(corrected)).isEqualTo("INITIATED");
		assertThat(rawRow(original)).isEqualTo(originalBefore);
		assertThat(rawRow(reversal)).isEqualTo(reversalBefore);
		assertThat(support.balance(farmer)).isEqualByComparingTo("500.00");
		mockMvc.perform(multipart(HttpMethod.PUT, "/api/v1/disbursements/" + corrected + "/proof-of-payment")
				.file(new MockMultipartFile("proofFile", "p.pdf", "application/pdf", PDF))
				.header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
		assertThat(support.status(corrected)).isEqualTo("CONFIRMED");
		assertThat(support.balance(farmer)).isEqualByComparingTo("420.00");
		assertThat(rawRow(original)).isEqualTo(originalBefore);
		assertThat(rawRow(reversal)).isEqualTo(reversalBefore);
	}

	// Given a Farmer with an earlier Disbursement D0 (before the Reversal), an original O that was flagged and reversed (R),
	//       two correcting Disbursements C1 and C3 created at the same instant after R, a later one C2, and a Disbursement
	//       of ANOTHER Farmer created after R
	// When the history is asked for with the original's id, then with the Reversal's id
	// Then both give O (DISPUTED with its disputeReason), R (linked by reversalOfDisbursementId), then C1 and C3 in
	//      disbursement_id order, then C2, all SUBSEQUENT_DISBURSEMENT; D0 and the other Farmer's one are not listed; the
	//      JSON holds no file reference or timestamp (DISB.10 Gherkin, TBD-31)
	@Test
	void reqFuncDisb10_givenFlaggedReversedAndCorrected_whenAskingHistory_thenOrderedChainWithoutUnrelatedRows()
			throws Exception {
		String farmer = support.farmerBackedByLedger(center, "900.00", false);
		String other = support.farmerBackedByLedger(center, "900.00", false);
		String d0 = confirmedViaApi(farmer, "10.00");
		String original = confirmedViaApi(farmer, "100.00");
		String reversal = flaggedAndReversed(original);
		String c1 = correctingViaApi(farmer, "11.00");
		String c3 = correctingViaApi(farmer, "13.00");
		String c2 = correctingViaApi(farmer, "12.00");
		String otherFarmersLater = support.initiated(other, adminId, "5.00", "CASH");
		setCreatedAt(d0, "2026-01-01 10:00:00");
		setCreatedAt(original, "2026-01-02 10:00:00");
		setCreatedAt(reversal, "2026-01-03 10:00:00");
		setCreatedAt(c1, "2026-01-03 10:00:00");
		setCreatedAt(c3, "2026-01-03 10:00:00");
		setCreatedAt(c2, "2026-01-04 09:00:00");
		setCreatedAt(otherFarmersLater, "2026-01-05 10:00:00");
		List<String> tied = new ArrayList<>(List.of(c1, c3));
		tied.sort(String::compareTo);

		String json = body("/api/v1/disbursements/" + original + "/history", adminToken, 200);

		assertThat(ids(json)).containsExactly(original, reversal, tied.get(0), tied.get(1), c2);
		assertThat((List<String>) JsonPath.read(json, "$.data[*].role")).containsExactly("ORIGINAL", "REVERSAL",
				"SUBSEQUENT_DISBURSEMENT", "SUBSEQUENT_DISBURSEMENT", "SUBSEQUENT_DISBURSEMENT");
		assertThat((String) JsonPath.read(json, "$.data[0].status")).isEqualTo("DISPUTED");
		assertThat((String) JsonPath.read(json, "$.data[0].disputeReason")).isEqualTo("wrong amount");
		assertThat((Object) JsonPath.read(json, "$.data[0].reversalOfDisbursementId")).isNull();
		assertThat((String) JsonPath.read(json, "$.data[1].reversalOfDisbursementId")).isEqualTo(original);
		assertThat((Object) JsonPath.read(json, "$.data[1].disputeReason")).isNull();
		assertThat((Object) JsonPath.read(json, "$.data[2].disputeReason")).isNull();
		assertThat((Object) JsonPath.read(json, "$.data[2].reversalOfDisbursementId")).isNull();
		assertThat(json).contains("\"amount\":100.00").doesNotContain(d0).doesNotContain(otherFarmersLater);
		assertThat((Map<String, Object>) JsonPath.read(json, "$.data[0]")).containsOnlyKeys("role", "disbursementId",
				"farmerId", "initiatingStaffId", "method", "amount", "date", "frequencyContext", "status",
				"disputeReason", "reversalOfDisbursementId");
		assertThat(json.toLowerCase()).doesNotContain("fileref").doesNotContain("created").doesNotContain("updated");
		assertThat((Integer) JsonPath.read(json, "$.meta.total")).isEqualTo(5);
		assertThat((Integer) JsonPath.read(json, "$.meta.totalPages")).isEqualTo(1);

		assertThat(body("/api/v1/disbursements/" + reversal + "/history", adminToken, 200)).isEqualTo(json);
	}

	// Given a Disbursement that was never flagged
	// When its history is asked for
	// Then it is the only entry, as ORIGINAL, even if the Farmer has later Disbursements
	@Test
	void reqFuncDisb10_givenNeverFlagged_whenAskingHistory_thenJustItself() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "500.00", false);
		String only = confirmedViaApi(farmer, "10.00");
		String later = support.initiated(farmer, adminId, "5.00", "CASH");
		setCreatedAt(only, "2026-01-01 10:00:00");
		setCreatedAt(later, "2026-01-02 10:00:00");

		String json = body("/api/v1/disbursements/" + only + "/history", adminToken, 200);

		assertThat(ids(json)).containsExactly(only);
		assertThat((List<String>) JsonPath.read(json, "$.data[*].role")).containsExactly("ORIGINAL");
		assertThat((Object) JsonPath.read(json, "$.data[0].disputeReason")).isNull();
		assertThat((Integer) JsonPath.read(json, "$.meta.total")).isEqualTo(1);
	}

	// Given a chain of five entries
	// When asked with limit=1 for pages 1 to 5, and page 6
	// Then each page holds the right single entry, totalPages is 5 on every page, and page 6 is empty; limit=2 page 3 holds
	//      the last entry
	@Test
	void reqNfPerf14_givenFiveEntries_whenPaged_thenRightPageAndTotalPages() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "900.00", false);
		String original = confirmedViaApi(farmer, "100.00");
		String reversal = flaggedAndReversed(original);
		String c1 = correctingViaApi(farmer, "11.00");
		String c2 = correctingViaApi(farmer, "12.00");
		String c3 = correctingViaApi(farmer, "13.00");
		setCreatedAt(original, "2026-02-01 10:00:00");
		setCreatedAt(reversal, "2026-02-02 10:00:00");
		setCreatedAt(c1, "2026-02-03 10:00:00");
		setCreatedAt(c2, "2026-02-04 10:00:00");
		setCreatedAt(c3, "2026-02-05 10:00:00");
		List<String> expected = List.of(original, reversal, c1, c2, c3);

		for (int page = 1; page <= 5; page++) {
			String json = body("/api/v1/disbursements/" + original + "/history?page=" + page + "&limit=1", adminToken, 200);
			assertThat(ids(json)).containsExactly(expected.get(page - 1));
			assertThat((Integer) JsonPath.read(json, "$.meta.totalPages")).isEqualTo(5);
			assertThat((Integer) JsonPath.read(json, "$.meta.page")).isEqualTo(page);
		}
		assertThat(ids(body("/api/v1/disbursements/" + original + "/history?page=6&limit=1", adminToken, 200))).isEmpty();
		assertThat(ids(body("/api/v1/disbursements/" + original + "/history?page=3&limit=2", adminToken, 200)))
				.containsExactly(c3);
	}

	// Given a chain
	// When page or limit is invalid
	// Then the existing 400 body for every case
	@Test
	void reqNfPerf14_givenInvalidPageOrLimit_whenAskingHistory_then400InvalidRequest() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "500.00", false);
		String id = confirmedViaApi(farmer, "10.00");

		for (String query : new String[] { "page=0", "page=-1", "limit=0", "limit=101", "page=abc", "limit=x" }) {
			assertThat(body("/api/v1/disbursements/" + id + "/history?" + query, adminToken, 400)).as(query)
					.isEqualTo(INVALID);
		}
	}

	// Given another center's Disbursement, an unknown id, a Staff token and no token
	// When the history is asked for
	// Then the same 404 body for the first two, 403 for Staff, 401 without a token
	@Test
	void reqFuncDisb10_givenForeignUnknownStaffOrNoToken_whenAskingHistory_then404Or403Or401() throws Exception {
		String otherCenter = support.center();
		String otherAdmin = support.admin(otherCenter, encoder.encode(PASSWORD));
		String foreignFarmer = support.farmerBackedByLedger(otherCenter, "100.00", false);
		String foreign = support.initiated(foreignFarmer, otherAdmin, "10.00", "CASH");
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String own = support.initiated(farmer, adminId, "10.00", "CASH");
		String staffToken = login(support.staffMember(center, encoder.encode(PASSWORD)));

		assertThat(body("/api/v1/disbursements/" + foreign + "/history", adminToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(body("/api/v1/disbursements/no-such-id/history", adminToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(body("/api/v1/disbursements/" + own + "/history", staffToken, 403)).isEqualTo(FORBIDDEN);
		assertThat(body("/api/v1/disbursements/" + own + "/history", null, 401)).isEqualTo(UNAUTHORIZED);
	}
}
