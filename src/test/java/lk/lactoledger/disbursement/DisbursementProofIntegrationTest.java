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
import java.util.Map;
import java.util.Set;

import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.MultipartConfigElement;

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
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/**
 * PUT /api/v1/disbursements/:id/proof-of-payment on a real MySQL 8.4 with the real service, repository, Ledger and
 * encrypted storage, and real login tokens (REQ-FUNC-DISB.3, .4, .5; INV-05; REQ-NF-RELY-5.5; REQ-NF-SEC-3.1; ADR-0008
 * D2; ADR-0010). Deliberately NOT @Transactional: a failed confirmation must roll back for real and the file must be
 * compensated, which a test-wide transaction would hide. Rows are committed and deleted in @AfterEach. Fake values
 * only. Not covered here: a real servlet container (see the report; MockMvc does not run Tomcat's multipart parser).
 * Traceability (SRS Appendix F): TC-BB-DISB-03, TC-BB-DISB-04, TC-BB-DISB-05, TC-WB-DISB-03, TC-WB-DISB-04, TC-WB-DISB-05.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class DisbursementProofIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Test-Pass-4242";
	private static final String INVALID_PROOF = "{\"success\":false,\"data\":null,\"error\":"
			+ "\"A valid Proof of Payment file (PDF or image) is required\",\"meta\":null}";
	private static final String NOT_AWAITING = "{\"success\":false,\"data\":null,\"error\":"
			+ "\"Disbursement is not in a state that accepts Proof of Payment\",\"meta\":null}";
	private static final String INSUFFICIENT = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Disbursement amount exceeds available Ledger balance\",\"meta\":null}";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\","
			+ "\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";
	private static final byte[] PDF = DisbursementTestSupport.PDF_TEXT.getBytes(StandardCharsets.UTF_8);
	private static final String UUID_NAME = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.pdf";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private ProofStorage storage;
	@Autowired
	private ProofStorageProperties proofProperties;
	@Autowired
	private MultipartConfigElement multipartConfig;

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

	private String put(String disbursementId, MockMultipartFile file, String token, int expected) throws Exception {
		MockMultipartHttpServletRequestBuilder request = multipart(HttpMethod.PUT,
				"/api/v1/disbursements/" + disbursementId + "/proof-of-payment");
		if (file != null) {
			request.file(file);
		}
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private static MockMultipartFile pdf() {
		return new MockMultipartFile("proofFile", "proof.pdf", "application/pdf", PDF);
	}

	private String createViaApi(String farmerId, String method, String amount) throws Exception {
		String body = "{\"farmerId\":\"" + farmerId + "\",\"method\":\"" + method + "\",\"amount\":" + amount
				+ ",\"date\":\"2026-10-24\",\"frequencyContext\":\"MONTHLY\"}";
		String json = mockMvc.perform(post("/api/v1/disbursements").contentType("application/json")
				.header("Idempotency-Key", java.util.UUID.randomUUID().toString()).content(body)
				.header("Authorization", "Bearer " + adminToken)).andExpect(status().isCreated()).andReturn()
				.getResponse().getContentAsString();
		return JsonPath.read(json, "$.data.disbursementId");
	}

	private void assertUntouched(String farmer, String disbursement, String balance) {
		assertThat(support.status(disbursement)).isEqualTo("INITIATED");
		assertThat(support.fileRef(disbursement)).isNull();
		assertThat(support.balance(farmer)).isEqualByComparingTo(balance);
		assertThat(support.entryCount(farmer)).isEqualTo(1);
		assertThat(DisbursementTestSupport.newFiles(storageDir, filesBefore)).isEmpty();
	}

	// Given a Farmer backed by the Ledger (balance 100.00) and a Disbursement created through the API, BANK and CASH alike
	// When the Admin uploads a PDF Proof of Payment
	// Then 200 with status CONFIRMED and the response keys of the POST; the balance dropped by exactly the amount, it was
	//      unchanged right after creation; one more ledger entry holds the negated amount; the stored reference is a
	//      server UUID name and not a path; the file on disk is encrypted and reads back as the uploaded bytes; and
	//      the Ledger audit says consistent
	@Test
	void reqFuncDisb5_givenCreatedDisbursement_whenProofUploaded_thenConfirmedAndLedgerDecreasedOnce() throws Exception {
		for (String method : new String[] { "BANK", "CASH" }) {
			String farmer = support.farmerBackedByLedger(center, "100.00", true);
			String disbursement = createViaApi(farmer, method, "40");
			assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
			assertThat(support.entryCount(farmer)).isEqualTo(1);

			String json = put(disbursement, pdf(), adminToken, 200);

			Map<String, Object> data = JsonPath.read(json, "$.data");
			assertThat(data).containsOnlyKeys("disbursementId", "farmerId", "initiatingStaffId", "method", "amount",
					"date", "frequencyContext", "status");
			assertThat(json).contains("\"status\":\"CONFIRMED\"", "\"amount\":40.00", "\"method\":\"" + method + "\"");
			assertThat(support.status(disbursement)).isEqualTo("CONFIRMED");
			assertThat(support.balance(farmer)).isEqualByComparingTo("60.00");
			assertThat(support.entryCount(farmer)).isEqualTo(2);
			assertThat(jdbcTemplate.queryForObject("SELECT amount FROM ledger_entry WHERE source_disbursement_id = ?",
					BigDecimal.class, disbursement)).isEqualByComparingTo("-40.00");
			String reference = support.fileRef(disbursement);
			assertThat(reference).isNotNull().matches(UUID_NAME).doesNotContain("/").doesNotContain("\\");
			assertThat(Files.readAllBytes(storageDir.resolve(reference + ".enc"))).isNotEqualTo(PDF);
			assertThat(new String(Files.readAllBytes(storageDir.resolve(reference + ".enc")),
					StandardCharsets.ISO_8859_1)).doesNotContain("fake proof body");
			assertThat(storage.read(reference)).isEqualTo(PDF);
			assertThat(audit(farmer)).isTrue();
		}
	}

	private boolean audit(String farmerId) throws Exception {
		String json = mockMvc.perform(get("/api/v1/farmers/" + farmerId + "/ledger/audit")
				.header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString();
		return JsonPath.read(json, "$.data.consistent");
	}

	// Given an INITIATED Disbursement
	// When the upload has no proofFile part, an empty file, a text file, a file whose bytes are not a PDF but whose
	//      Content-Type says application/pdf, or an oversize file
	// Then each is 400 with the exact body, and the status stays INITIATED, the balance is unchanged, there is no new
	//      ledger entry and no file (no exception path for either method)
	@Test
	void reqFuncDisb3_givenInvalidUploads_whenPut_then400ExactBodyAndNothingChanges() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", true);
		String disbursement = support.initiated(farmer, adminId, "40.00", "BANK");
		byte[] oversize = new byte[(int) proofProperties.maxBytes() + 1];
		System.arraycopy(PDF, 0, oversize, 0, PDF.length);
		MockMultipartFile[] bad = { null,
				new MockMultipartFile("other", "x.pdf", "application/pdf", PDF),
				new MockMultipartFile("proofFile", "empty.pdf", "application/pdf", new byte[0]),
				new MockMultipartFile("proofFile", "note.txt", "text/plain", "just some text".getBytes()),
				new MockMultipartFile("proofFile", "fake.pdf", "application/pdf", "not a pdf at all".getBytes()),
				new MockMultipartFile("proofFile", "big.pdf", "application/pdf", oversize) };

		for (MockMultipartFile file : bad) {
			assertThat(put(disbursement, file, adminToken, 400)).isEqualTo(INVALID_PROOF);
			assertUntouched(farmer, disbursement, "100.00");
		}
	}

	// Given a client file name like "../../etc/passwd" with valid PDF bytes
	// When uploaded
	// Then 200, and the only new file is a server UUID name directly under the base directory
	@Test
	void reqNfSec31_givenTraversalFileName_whenUploaded_thenStoredUnderBaseWithServerName() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String disbursement = support.initiated(farmer, adminId, "10.00", "CASH");

		put(disbursement, new MockMultipartFile("proofFile", "../../etc/passwd", "application/pdf", PDF), adminToken,
				200);

		Set<String> added = DisbursementTestSupport.newFiles(storageDir, filesBefore);
		assertThat(added).hasSize(1).allSatisfy(name -> assertThat(name).matches(UUID_NAME + "\\.enc"));
		assertThat(Files.exists(storageDir.resolve(added.iterator().next()))).isTrue();
		assertThat(support.fileRef(disbursement) + ".enc").isEqualTo(added.iterator().next());
	}

	// Given a CONFIRMED Disbursement, and a DISPUTED one (set by SQL)
	// When a second upload is made for each
	// Then 409 with the exact body, no second ledger entry, no new file
	@Test
	void reqFuncDisb4_givenConfirmedOrDisputed_whenUploadedAgain_then409AndNoSecondEntry() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String confirmed = support.initiated(farmer, adminId, "10.00", "CASH");
		put(confirmed, pdf(), adminToken, 200);
		Set<String> afterFirst = DisbursementTestSupport.storedFiles(storageDir);
		String disputed = support.initiated(farmer, adminId, "10.00", "CASH");
		jdbcTemplate.update("UPDATE disbursement SET status = 'DISPUTED' WHERE disbursement_id = ?", disputed);

		assertThat(put(confirmed, pdf(), adminToken, 409)).isEqualTo(NOT_AWAITING);
		assertThat(put(disputed, pdf(), adminToken, 409)).isEqualTo(NOT_AWAITING);

		assertThat(support.entryCount(farmer)).isEqualTo(2);
		assertThat(support.balance(farmer)).isEqualByComparingTo("90.00");
		assertThat(DisbursementTestSupport.storedFiles(storageDir)).isEqualTo(afterFirst);
		assertThat(support.status(disputed)).isEqualTo("DISPUTED");
	}

	// Given another center's Disbursement, an unknown id, a Staff token and no token
	// When uploading
	// Then the same 404 body for the first two, 403 for Staff, 401 without a token; nothing changes
	@Test
	void reqFuncDisb3_givenForeignUnknownStaffOrNoToken_whenUploading_then404Or403Or401() throws Exception {
		String otherCenter = support.center();
		String otherAdmin = support.admin(otherCenter, encoder.encode(PASSWORD));
		String foreignFarmer = support.farmerBackedByLedger(otherCenter, "100.00", false);
		String foreign = support.initiated(foreignFarmer, otherAdmin, "10.00", "CASH");
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String own = support.initiated(farmer, adminId, "10.00", "CASH");
		String staffToken = login(support.staffMember(center, encoder.encode(PASSWORD)));

		assertThat(put(foreign, pdf(), adminToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(put("no-such-disbursement", pdf(), adminToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(put(own, pdf(), staffToken, 403)).isEqualTo(FORBIDDEN);
		assertThat(put(own, pdf(), null, 401)).isEqualTo(UNAUTHORIZED);

		assertUntouched(foreignFarmer, foreign, "100.00");
		assertUntouched(farmer, own, "100.00");
	}

	// Given a balance lowered after creation (SQL) so the amount no longer fits
	// When the Proof of Payment is uploaded
	// Then 409 "exceeds available Ledger balance" from the check under the lock, the row is still INITIATED, there is no
	//      new ledger entry and the uploaded file is deleted
	@Test
	void reqFuncDisb5_givenBalanceLoweredAfterCreation_whenUploaded_then409RolledBackAndFileDeleted() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String disbursement = support.initiated(farmer, adminId, "60.00", "CASH");
		jdbcTemplate.update("UPDATE farmer SET ledger_balance = 50.00 WHERE farmer_id = ?", farmer);

		assertThat(put(disbursement, pdf(), adminToken, 409)).isEqualTo(INSUFFICIENT);

		assertUntouched(farmer, disbursement, "50.00");
	}

	// Given an amount exactly equal to the balance
	// When uploaded
	// Then 200 and the balance is 0.00 (the boundary is inclusive)
	@Test
	void invariant4_givenAmountEqualToBalance_whenUploaded_then200AndBalanceZero() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "60.00", false);
		String disbursement = support.initiated(farmer, adminId, "60.00", "CASH");

		put(disbursement, pdf(), adminToken, 200);

		assertThat(support.balance(farmer)).isEqualByComparingTo("0.00");
		assertThat(support.status(disbursement)).isEqualTo("CONFIRMED");
	}

	// Given the running context
	// When reading the servlet container's multipart ceiling
	// Then it is the configured maximum plus the margin, so our validator is the authoritative limit (ADR-0010 D2)
	@Test
	void reqFuncDisb3_givenContext_whenReadingMultipartCeiling_thenMaxPlusMargin() {
		long ceiling = proofProperties.maxBytes() + ProofStorageConfig.MULTIPART_MARGIN_BYTES;

		assertThat(multipartConfig.getMaxFileSize()).isEqualTo(ceiling);
		assertThat(multipartConfig.getMaxRequestSize()).isEqualTo(ceiling);
	}
}
