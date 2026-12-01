package lk.lactoledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.collectioncenter.BootstrapAdminRepository;
import lk.lactoledger.collectioncenter.BootstrapCenterRepository;
import lk.lactoledger.collectioncenter.BootstrapProperties;
import lk.lactoledger.collectioncenter.FirstAdminBootstrap;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.disbursement.DisbursementTestSupport;
import lk.lactoledger.disbursement.ProofStorageProperties;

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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Component 6 end to end through HTTP and the real login flow, no mocks: a Farmer's Intake, then create, Proof of Payment
 * upload (the balance drops), flag, Reversal (the balance is restored), a correcting Disbursement and its confirmation,
 * and the history. After every step the balance, the ledger entry types and the Ledger audit are asserted
 * (REQ-FUNC-DISB.1 to .10, REQ-FUNC-LEDGER.2, .3, .7; INV-02, INV-05, INV-07, INV-08). @Transactional: rolls back; the
 * encrypted proof files written on disk are deleted in @AfterEach. Hand calculation (PRICING_* test values): volume 10,
 * LR 30, Fat 4.0 gives the payout 1020.60 (see IntakeIntegrationTest); then 1020.60 - 400.00 = 620.60; the Reversal
 * restores 1020.60; the correcting 350.00 gives 670.60.
 * Traceability (SRS Appendix F): TC-BB-DISB-01 to -10, TC-WB-DISB-09.
 */
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class Component6EndToEndTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Bootstrap-Pass-42";
	private static final byte[] PDF = DisbursementTestSupport.PDF_TEXT.getBytes(StandardCharsets.UTF_8);

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private BootstrapCenterRepository centers;
	@Autowired
	private BootstrapAdminRepository admins;
	@Autowired
	private TransactionOperations transactions;
	@Autowired
	private ProofStorageProperties proofProperties;

	private Path storageDir;
	private Set<String> filesBefore;

	@BeforeEach
	void snapshotFiles() {
		storageDir = Path.of(proofProperties.storageDir()).toAbsolutePath().normalize();
		filesBefore = DisbursementTestSupport.storedFiles(storageDir);
	}

	@AfterEach
	void deleteFiles() throws Exception {
		for (String name : DisbursementTestSupport.newFiles(storageDir, filesBefore)) {
			Files.deleteIfExists(storageDir.resolve(name));
		}
	}

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private String login() throws Exception {
		String username = unique("boss-");
		new FirstAdminBootstrap(new BootstrapProperties(unique("Center-"), "Central", username,
				encoder.encode(PASSWORD)), centers, admins, transactions).bootstrap();
		String body = mockMvc.perform(post("/api/v1/auth/staff/login").contentType("application/json")
				.content("{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private String call(org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder<?> request, String token, int expected) throws Exception {
		request.header("Authorization", "Bearer " + token);
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private static String centerOf(String token) {
		return JsonPath.read(new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1])),
				"$.collectionCenterId");
	}

	private Map<String, Object> row(String id) {
		return jdbcTemplate.queryForMap("SELECT * FROM disbursement WHERE disbursement_id = ?", id);
	}

	private BigDecimal balance(String farmer) {
		return jdbcTemplate.queryForObject("SELECT ledger_balance FROM farmer WHERE farmer_id = ?", BigDecimal.class,
				farmer);
	}

	private List<String> entryTypes(String farmer) {
		return jdbcTemplate.queryForList("SELECT event_type FROM ledger_entry WHERE farmer_id = ?", String.class, farmer);
	}

	/** After every step: the balance, the entry types (in any order) and a consistent Ledger audit. */
	private void assertLedger(String token, String farmer, String balance, String... types) throws Exception {
		assertThat(balance(farmer)).isEqualByComparingTo(balance);
		assertThat(entryTypes(farmer)).containsExactlyInAnyOrder(types);
		String audit = call(get("/api/v1/farmers/" + farmer + "/ledger/audit"), token, 200);
		assertThat((Boolean) JsonPath.read(audit, "$.data.consistent")).isTrue();
		assertThat(new BigDecimal(JsonPath.read(audit, "$.data.replayedBalance").toString()))
				.isEqualByComparingTo(balance);
	}

	// Given a bootstrapped Admin and a Farmer with an Intake of payout 1020.60
	// When the Admin creates a Disbursement of 400, uploads its proof, flags it, reverses it, creates and confirms a
	//      correcting Disbursement of 350, and asks for the history
	// Then after each step the balance is 1020.60, 1020.60, 620.60, 620.60, 1020.60, 1020.60, 670.60; the ledger entry types
	//      grow INTAKE_INCREASE, DISBURSEMENT_DECREASE, REVERSAL_INCREASE, DISBURSEMENT_DECREASE; the audit is always
	//      consistent; the original and the Reversal rows never change after they are written; and the history lists
	//      ORIGINAL, REVERSAL, SUBSEQUENT_DISBURSEMENT
	@Test
	void reqFuncDisb10_tcBbDisb01To10_givenBootstrappedAdmin_whenWholeLifecycleRuns_thenLedgerAndHistoryAsSpecified()
			throws Exception {
		String token = login();
		String mobile = "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
		String farmer = JsonPath.read(call(post("/api/v1/farmers").contentType("application/json")
				.content("{\"mobileNumber\":\"" + mobile + "\",\"phoneType\":\"FEATURE_PHONE\"}"), token, 201),
				"$.data.farmerId");
		call(post("/api/v1/farmers/" + farmer + "/consent"), token, 200);
		call(post("/api/v1/intakes").header("Idempotency-Key", java.util.UUID.randomUUID().toString()).contentType("application/json").content("{\"farmerId\":\"" + farmer
				+ "\",\"collectionCenterId\":\"" + centerOf(token)
				+ "\",\"volumeLiters\":10,\"lr\":30,\"fatPercent\":4.0}"), token, 201);
		assertLedger(token, farmer, "1020.60", "INTAKE_INCREASE");

		String created = call(post("/api/v1/disbursements").contentType("application/json")
				.header("Idempotency-Key", UUID.randomUUID().toString()).content("{\"farmerId\":\""
				+ farmer + "\",\"method\":\"CASH\",\"amount\":400.00,\"date\":\"2026-10-25\","
				+ "\"frequencyContext\":\"MONTHLY\"}"), token, 201);
		String original = JsonPath.read(created, "$.data.disbursementId");
		assertThat((String) JsonPath.read(created, "$.data.status")).isEqualTo("INITIATED");
		assertLedger(token, farmer, "1020.60", "INTAKE_INCREASE");

		String confirmed = call(multipart(HttpMethod.PUT, "/api/v1/disbursements/" + original + "/proof-of-payment")
				.file(new MockMultipartFile("proofFile", "proof.pdf", "application/pdf", PDF)), token, 200);
		assertThat((String) JsonPath.read(confirmed, "$.data.status")).isEqualTo("CONFIRMED");
		assertLedger(token, farmer, "620.60", "INTAKE_INCREASE", "DISBURSEMENT_DECREASE");

		String flagged = call(post("/api/v1/disbursements/" + original + "/flag").contentType("application/json")
				.content("{\"reason\":\"wrong amount\"}"), token, 200);
		assertThat((String) JsonPath.read(flagged, "$.data.status")).isEqualTo("DISPUTED");
		assertLedger(token, farmer, "620.60", "INTAKE_INCREASE", "DISBURSEMENT_DECREASE");

		String reversed = call(multipart("/api/v1/disbursements/" + original + "/reversal")
				.file(new MockMultipartFile("justificationFile", "why.pdf", "application/pdf", PDF))
				.param("reason", "wrong amount"), token, 201);
		String reversal = JsonPath.read(reversed, "$.data.disbursementId");
		assertThat((String) JsonPath.read(reversed, "$.data.reversalOfDisbursementId")).isEqualTo(original);
		assertLedger(token, farmer, "1020.60", "INTAKE_INCREASE", "DISBURSEMENT_DECREASE", "REVERSAL_INCREASE");
		Map<String, Object> originalAfterReversal = row(original);
		Map<String, Object> reversalAfterReversal = row(reversal);

		String correcting = call(post("/api/v1/disbursements").contentType("application/json")
				.header("Idempotency-Key", UUID.randomUUID().toString()).content("{\"farmerId\":\""
				+ farmer + "\",\"method\":\"CASH\",\"amount\":350.00,\"date\":\"2026-10-25\","
				+ "\"frequencyContext\":\"MONTHLY\"}"), token, 201);
		String corrected = JsonPath.read(correcting, "$.data.disbursementId");
		assertThat(corrected).isNotIn(original, reversal);
		assertLedger(token, farmer, "1020.60", "INTAKE_INCREASE", "DISBURSEMENT_DECREASE", "REVERSAL_INCREASE");

		call(multipart(HttpMethod.PUT, "/api/v1/disbursements/" + corrected + "/proof-of-payment")
				.file(new MockMultipartFile("proofFile", "proof2.pdf", "application/pdf", PDF)), token, 200);
		assertLedger(token, farmer, "670.60", "INTAKE_INCREASE", "DISBURSEMENT_DECREASE", "REVERSAL_INCREASE",
				"DISBURSEMENT_DECREASE");
		assertThat(row(original)).isEqualTo(originalAfterReversal);
		assertThat(row(reversal)).isEqualTo(reversalAfterReversal);

		String history = call(get("/api/v1/disbursements/" + original + "/history"), token, 200);
		assertThat((List<String>) JsonPath.read(history, "$.data[*].role")).containsExactly("ORIGINAL", "REVERSAL",
				"SUBSEQUENT_DISBURSEMENT");
		assertThat((List<String>) JsonPath.read(history, "$.data[*].disbursementId")).containsExactly(original, reversal,
				corrected);
		assertThat((String) JsonPath.read(history, "$.data[0].status")).isEqualTo("DISPUTED");
		assertThat((String) JsonPath.read(history, "$.data[0].disputeReason")).isEqualTo("wrong amount");
		assertThat((String) JsonPath.read(history, "$.data[2].status")).isEqualTo("CONFIRMED");
		assertThat(history.toLowerCase()).doesNotContain("fileref");
	}
}
