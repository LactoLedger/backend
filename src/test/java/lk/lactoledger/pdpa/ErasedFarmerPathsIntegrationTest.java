package lk.lactoledger.pdpa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.jayway.jsonpath.JsonPath;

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
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * ADR-0015 D20: an erased Farmer is refused by the Farmer write routes and by a new Disbursement with the existing
 * 409 "Farmer already erased", and nothing changes; the existing Disbursement steps (proof, flag, reversal) still work;
 * a Farmer who is not erased is unaffected. Deliberately NOT @Transactional: the Disbursement steps commit, as in
 * DisbursementFlagReversalIntegrationTest. Rows and files are removed in @AfterEach. Fake values only.
 * Traceability (SRS Appendix F): REQ-FUNC-PDPA.3, REQ-FUNC-PDPA.7, TBD-37.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class ErasedFarmerPathsIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Test-Pass-4242";
	private static final String ERASED = "{\"success\":false,\"data\":null,\"error\":\"Farmer already erased\","
			+ "\"meta\":null}";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\","
			+ "\"meta\":null}";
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
		String body = mockMvc.perform(post("/api/v1/auth/staff/login").contentType("application/json")
				.content("{\"username\":\"" + support.username(adminId) + "\",\"password\":\"" + PASSWORD + "\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		adminToken = JsonPath.read(body, "$.data.token");
	}

	@AfterEach
	void cleanUp() throws Exception {
		for (String name : DisbursementTestSupport.newFiles(storageDir, filesBefore)) {
			Files.deleteIfExists(storageDir.resolve(name));
		}
		support.cleanUp();
	}

	private void erase(String farmerId) {
		jdbcTemplate.update("UPDATE farmer SET erased_at = '2026-10-20 08:00:00', contact_details = NULL, "
				+ "bank_name = NULL, bank_account_number = NULL, bank_account_holder_name = NULL WHERE farmer_id = ?",
				farmerId);
	}

	private String call(AbstractMockHttpServletRequestBuilder<?> request, int expected) throws Exception {
		request.header("Authorization", "Bearer " + adminToken);
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private List<MockHttpServletRequestBuilder> farmerWrites(String farmerId) {
		String base = "/api/v1/farmers/" + farmerId;
		return List.of(
				put(base + "/bank-details").contentType("application/json").content(
						"{\"bankName\":\"Fake Bank\",\"accountNumber\":\"ACC-1234567890\",\"accountHolderName\":\"A. Holder\"}"),
				patch(base + "/contact-details").contentType("application/json")
						.content("{\"contactDetails\":\"New address 5\"}"),
				patch(base + "/phone-type").contentType("application/json").content("{\"phoneType\":\"SMARTPHONE\"}"),
				post(base + "/consent"));
	}

	private String disbursementBody(String farmerId, String method) {
		return "{\"farmerId\":\"" + farmerId + "\",\"method\":\"" + method + "\",\"amount\":10.00,"
				+ "\"date\":\"2026-10-24\",\"frequencyContext\":\"MONTHLY\"}";
	}

	private Map<String, Object> row(String farmerId) {
		return jdbcTemplate.queryForMap("SELECT * FROM farmer WHERE farmer_id = ?", farmerId);
	}

	private String upload(String id, int expected) throws Exception {
		return call(multipart(HttpMethod.PUT, "/api/v1/disbursements/" + id + "/proof-of-payment")
				.file(new MockMultipartFile("proofFile", "p.pdf", "application/pdf", PDF)), expected);
	}

	// Given an erased Farmer with a pending consent
	// When the contact details, bank details, phone type and consent routes are called
	// Then each answers 409 "Farmer already erased" and the Farmer row is identical afterwards
	@Test
	void reqFuncPdpa3_givenErasedFarmer_whenFarmerWriteRoutesCalled_then409AndRowUnchanged() throws Exception {
		String farmer = support.farmer(center, "100.00", false);
		erase(farmer);
		Map<String, Object> before = row(farmer);

		for (MockHttpServletRequestBuilder request : farmerWrites(farmer)) {
			assertThat(call(request, 409)).isEqualTo(ERASED);
		}

		assertThat(row(farmer)).isEqualTo(before);
	}

	// Given an erased Farmer with a balance and bank eligibility history
	// When the Admin creates a CASH and a BANK Disbursement
	// Then both are 409 "Farmer already erased" and no Disbursement or Ledger entry is created
	@Test
	void reqFuncPdpa3_givenErasedFarmer_whenCreatingDisbursement_then409AndNothingCreated() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", true);
		erase(farmer);
		int entries = support.entryCount(farmer);

		for (String method : List.of("CASH", "BANK")) {
			assertThat(call(post("/api/v1/disbursements").contentType("application/json")
					.header("Idempotency-Key", java.util.UUID.randomUUID().toString())
					.content(disbursementBody(farmer, method)), 409)).isEqualTo(ERASED);
		}

		assertThat(support.disbursementCount(farmer)).isZero();
		assertThat(support.entryCount(farmer)).isEqualTo(entries);
		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
	}

	// Given a Disbursement created before the Farmer was erased
	// When the Admin confirms it with a proof, flags it and reverses it
	// Then all three steps still succeed (D20 leaves them open) and the Ledger is made whole again
	@Test
	void reqFuncPdpa3_givenDisbursementOfErasedFarmer_whenConfirmedFlaggedReversed_thenStillWorks() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String id = support.initiated(farmer, adminId, "40.00", "CASH");
		erase(farmer);

		upload(id, 200);
		assertThat(support.status(id)).isEqualTo("CONFIRMED");
		call(post("/api/v1/disbursements/" + id + "/flag").contentType("application/json")
				.content("{\"reason\":\"wrong amount\"}"), 200);
		assertThat(support.status(id)).isEqualTo("DISPUTED");
		call(multipart("/api/v1/disbursements/" + id + "/reversal")
				.file(new MockMultipartFile("justificationFile", "why.pdf", "application/pdf", PDF))
				.param("reason", "wrong amount"), 201);

		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
	}

	// Given a Farmer who is NOT erased
	// When the same write routes and a new Disbursement are used
	// Then they behave as before: 200 for the writes, 201 for the Disbursement
	@Test
	void reqFuncPdpa3_givenFarmerNotErased_whenWritingAndPaying_thenUnaffected() throws Exception {
		String farmer = support.farmer(center, "100.00", false);

		for (MockHttpServletRequestBuilder request : farmerWrites(farmer)) {
			call(request, 200);
		}
		call(post("/api/v1/disbursements").contentType("application/json")
				.header("Idempotency-Key", java.util.UUID.randomUUID().toString())
				.content(disbursementBody(farmer, "CASH")), 201);

		assertThat(support.disbursementCount(farmer)).isEqualTo(1);
	}

	// Given a Farmer of another Collection Center
	// When this center's Admin calls a write route or creates a Disbursement
	// Then the answer is still the generic 404, never "Farmer already erased" (no disclosure across centers)
	@Test
	void reqFuncPdpa3_givenErasedFarmerOfOtherCenter_whenWriting_thenGeneric404() throws Exception {
		String other = support.farmer(support.center(), "100.00", false);
		erase(other);

		for (MockHttpServletRequestBuilder request : farmerWrites(other)) {
			assertThat(call(request, 404)).isEqualTo(NOT_FOUND);
		}
		assertThat(call(post("/api/v1/disbursements").contentType("application/json")
				.header("Idempotency-Key", java.util.UUID.randomUUID().toString())
				.content(disbursementBody(other, "CASH")), 404)).isEqualTo(NOT_FOUND);
	}
}
