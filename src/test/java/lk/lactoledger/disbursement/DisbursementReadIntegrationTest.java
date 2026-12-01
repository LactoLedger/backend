package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
 * GET /api/v1/disbursements and GET /api/v1/disbursements/:id on a real MySQL 8.4 with real login tokens
 * (REQ-NF-PERF-1.4, REQ-FUNC-DISB.10, REQ-FUNC-AUTH.3; TBD-39; TBD-07). Committed data, deleted in @AfterEach.
 * created_at is set by SQL wherever the order matters. Fake values only.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class DisbursementReadIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Test-Pass-4242";
	private static final String INVALID = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\",\"meta\":null}";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\","
			+ "\"meta\":null}";
	private static final byte[] PDF = DisbursementTestSupport.PDF_TEXT.getBytes(StandardCharsets.UTF_8);
	private static final String LIST = "/api/v1/disbursements";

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

	private String disbursement(String farmer, String amount, String statusName, String createdAt) {
		String id = support.initiated(farmer, adminId, amount, "CASH");
		jdbcTemplate.update("UPDATE disbursement SET status = ?, created_at = ? WHERE disbursement_id = ?", statusName,
				createdAt, id);
		return id;
	}

	private static List<String> ids(String json) {
		return JsonPath.read(json, "$.data[*].disbursementId");
	}

	// Given three Disbursements created at different times
	// When listing
	// Then the newest comes first and the meta carries page, limit and total
	@Test
	void reqNfPerf14_givenThreeRows_whenListing_thenNewestFirstWithMeta() throws Exception {
		String farmer = support.farmer(center, "100.00", false);
		String oldest = disbursement(farmer, "10.00", "CONFIRMED", "2026-10-01 10:00:00");
		String newest = disbursement(farmer, "20.00", "CONFIRMED", "2026-10-03 10:00:00");
		String middle = disbursement(farmer, "30.00", "CONFIRMED", "2026-10-02 10:00:00");

		String json = body(LIST + "?limit=2", adminToken, 200);

		assertThat(ids(json)).containsExactly(newest, middle);
		assertThat((Integer) JsonPath.read(json, "$.meta.total")).isEqualTo(3);
		assertThat((Integer) JsonPath.read(json, "$.meta.limit")).isEqualTo(2);
		assertThat(ids(body(LIST + "?limit=2&page=2", adminToken, 200))).containsExactly(oldest);
	}

	// Given rows of two statuses and two Farmers
	// When filtering by status, by farmerId and by both
	// Then each filter narrows the list and the total follows
	@Test
	void reqFuncDisb10_givenMixedRows_whenFiltering_thenEachFilterNarrows() throws Exception {
		String farmerA = support.farmer(center, "100.00", false);
		String farmerB = support.farmer(center, "100.00", false);
		String aConfirmed = disbursement(farmerA, "10.00", "CONFIRMED", "2026-10-01 10:00:00");
		String aInitiated = disbursement(farmerA, "11.00", "INITIATED", "2026-10-02 10:00:00");
		String bConfirmed = disbursement(farmerB, "12.00", "CONFIRMED", "2026-10-03 10:00:00");

		String byStatus = body(LIST + "?status=CONFIRMED", adminToken, 200);
		assertThat(ids(byStatus)).containsExactly(bConfirmed, aConfirmed);
		assertThat((Integer) JsonPath.read(byStatus, "$.meta.total")).isEqualTo(2);
		assertThat(ids(body(LIST + "?farmerId=" + farmerA, adminToken, 200))).containsExactly(aInitiated, aConfirmed);
		assertThat(ids(body(LIST + "?farmerId=" + farmerA + "&status=CONFIRMED", adminToken, 200)))
				.containsExactly(aConfirmed);
		assertThat(ids(body(LIST + "?farmerId=", adminToken, 200))).hasSize(3);
	}

	// Given a Farmer and a Disbursement of another center
	// When listing with that farmerId, and listing without a filter
	// Then the first is an empty page and the other center's row never appears in rows or total
	@Test
	void reqFuncAuth3_givenOtherCenterFarmer_whenListing_thenEmptyAndNeverCounted() throws Exception {
		String own = support.farmer(center, "100.00", false);
		String ownRow = disbursement(own, "10.00", "CONFIRMED", "2026-10-01 10:00:00");
		String otherFarmer = support.farmer(support.center(), "100.00", false);
		disbursement(otherFarmer, "99.00", "CONFIRMED", "2026-10-02 10:00:00");

		String foreign = body(LIST + "?farmerId=" + otherFarmer, adminToken, 200);
		assertThat(ids(foreign)).isEmpty();
		assertThat((Integer) JsonPath.read(foreign, "$.meta.total")).isEqualTo(0);
		String all = body(LIST, adminToken, 200);
		assertThat(ids(all)).containsExactly(ownRow);
		assertThat((Integer) JsonPath.read(all, "$.meta.total")).isEqualTo(1);
	}

	// Given an id of another center and an unknown id
	// When getting each
	// Then both are the same 404 body
	@Test
	void reqFuncAuth3_givenOtherCenterOrUnknownId_whenGetting_thenIdentical404() throws Exception {
		String otherFarmer = support.farmer(support.center(), "100.00", false);
		String foreignId = disbursement(otherFarmer, "10.00", "CONFIRMED", "2026-10-01 10:00:00");

		assertThat(body(LIST + "/" + foreignId, adminToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(body(LIST + "/no-such-id", adminToken, 404)).isEqualTo(NOT_FOUND);
	}

	// Given a Staff member (not Admin)
	// When listing and getting
	// Then both are 200 (TBD-07: Staff and Admin identical until decided)
	@Test
	void reqFuncAuth3_givenStaffToken_whenReading_thenOk() throws Exception {
		String staffToken = login(support.staffMember(center, encoder.encode(PASSWORD)));
		String farmer = support.farmer(center, "100.00", false);
		String id = disbursement(farmer, "10.00", "CONFIRMED", "2026-10-01 10:00:00");

		assertThat(ids(body(LIST, staffToken, 200))).containsExactly(id);
		assertThat((String) JsonPath.read(body(LIST + "/" + id, staffToken, 200), "$.data.disbursementId"))
				.isEqualTo(id);
	}

	// Given no token
	// When listing and getting
	// Then both are 401
	@Test
	void reqFuncAuth3_givenNoToken_whenReading_then401() throws Exception {
		body(LIST, null, 401);
		body(LIST + "/any", null, 401);
	}

	// Given a bad status, page or limit
	// When listing
	// Then 400 Invalid request
	@Test
	void reqNfPerf14_givenBadStatusPageOrLimit_whenListing_then400() throws Exception {
		assertThat(body(LIST + "?status=NOPE", adminToken, 400)).isEqualTo(INVALID);
		assertThat(body(LIST + "?page=0", adminToken, 400)).isEqualTo(INVALID);
		assertThat(body(LIST + "?limit=0", adminToken, 400)).isEqualTo(INVALID);
		assertThat(body(LIST + "?limit=101", adminToken, 400)).isEqualTo(INVALID);
		assertThat(body(LIST + "?page=abc", adminToken, 400)).isEqualTo(INVALID);
	}

	// Given a Disbursement that was flagged and reversed
	// When reading the list and the detail
	// Then the original shows disputeReason and reversedByDisbursementId, the Reversal shows reversalOfDisbursementId,
	// and no file reference appears
	@Test
	void reqFuncDisb10_givenFlaggedAndReversed_whenReading_thenLinksShownAndNoFileRef() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String original = support.initiated(farmer, adminId, "10.00", "CASH");
		mockMvc.perform(multipart(HttpMethod.PUT, LIST + "/" + original + "/proof-of-payment")
				.file(new MockMultipartFile("proofFile", "p.pdf", "application/pdf", PDF))
				.header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
		mockMvc.perform(post(LIST + "/" + original + "/flag").contentType("application/json")
				.content("{\"reason\":\"wrong amount\"}").header("Authorization", "Bearer " + adminToken))
				.andExpect(status().isOk());
		String reversal = JsonPath.read(mockMvc.perform(multipart(LIST + "/" + original + "/reversal")
				.file(new MockMultipartFile("justificationFile", "why.pdf", "application/pdf", PDF))
				.param("reason", "wrong amount").header("Authorization", "Bearer " + adminToken))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
				"$.data.disbursementId");

		String originalJson = body(LIST + "/" + original, adminToken, 200);
		assertThat((String) JsonPath.read(originalJson, "$.data.disputeReason")).isEqualTo("wrong amount");
		assertThat((String) JsonPath.read(originalJson, "$.data.reversedByDisbursementId")).isEqualTo(reversal);
		assertThat((String) JsonPath.read(originalJson, "$.data.status")).isEqualTo("DISPUTED");
		String reversalJson = body(LIST + "/" + reversal, adminToken, 200);
		assertThat((String) JsonPath.read(reversalJson, "$.data.reversalOfDisbursementId")).isEqualTo(original);
		assertThat((Object) JsonPath.read(reversalJson, "$.data.reversedByDisbursementId")).isNull();
		String listJson = body(LIST, adminToken, 200);
		assertThat(ids(listJson)).containsExactlyInAnyOrder(original, reversal);
		assertThat(listJson + originalJson + reversalJson).doesNotContainIgnoringCase("fileRef")
				.doesNotContainIgnoringCase("file_ref").doesNotContainIgnoringCase("proofOfPayment");
	}
}
