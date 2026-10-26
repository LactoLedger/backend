package lk.lactoledger.pdpa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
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

/**
 * REQ-FUNC-PDPA.1: a Farmer's bank account details and a Disbursement's Proof of Payment file get the same protections as
 * the Farmer's Ledger data. One Farmer is registered through the real route, given contact and bank details, and has one
 * confirmed Proof of Payment. Shown, not claimed: (a) the PII columns hold only v1: ciphertext; (b) the file on disk holds
 * no plaintext marker; (c) a caller of ANOTHER Collection Center gets the same 404 for the detail, the bank details and the
 * Data Subject export as for the Ledger balance, while the owning center gets 200 for each. Deliberately NOT
 * @Transactional (the confirmation commits, as in ErasedFarmerPathsIntegrationTest); rows and files are removed in
 * @AfterEach. Fake values only; no marker is a real value.
 * Traceability (SRS Appendix F): REQ-FUNC-PDPA.1, REQ-FUNC-PDPA.4, REQ-NF-SEC-3.1.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class FarmerDataSameProtectionAsLedgerIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Test-Pass-4242";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\","
			+ "\"meta\":null}";
	private static final String MOBILE = "0771230099";
	private static final String CONTACT = "MARKER-CONTACT 12 Fake Lane";
	private static final String BANK = "MARKER-BANK";
	private static final String HOLDER = "MARKER-HOLDER";
	private static final String ACCOUNT = "ACC-MARKER-5566778899";
	private static final String FILE_MARKER = "PROOF-MARKER-PLAINTEXT-7731";
	private static final byte[] PROOF = ("%PDF-1.4 " + FILE_MARKER).getBytes(StandardCharsets.UTF_8);

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private ProofStorageProperties proofProperties;

	private DisbursementTestSupport support;
	private Path storageDir;
	private Set<String> filesBefore;
	private String ownerToken;
	private String otherToken;
	private String farmerId;
	private String disbursementId;

	@BeforeEach
	void setUp() throws Exception {
		support = new DisbursementTestSupport(jdbcTemplate);
		storageDir = Path.of(proofProperties.storageDir()).toAbsolutePath().normalize();
		filesBefore = DisbursementTestSupport.storedFiles(storageDir);
		String ownerCenter = support.center();
		String otherCenter = support.center();
		String ownerAdmin = support.admin(ownerCenter, encoder.encode(PASSWORD));
		String otherAdmin = support.admin(otherCenter, encoder.encode(PASSWORD));
		ownerToken = login(support.username(ownerAdmin));
		otherToken = login(support.username(otherAdmin));

		String registered = call(post("/api/v1/farmers").contentType("application/json").content(
				"{\"mobileNumber\":\"" + MOBILE + "\",\"phoneType\":\"SMARTPHONE\",\"contactDetails\":\"" + CONTACT
						+ "\"}"), ownerToken, 201);
		farmerId = JsonPath.read(registered, "$.data.farmerId");
		call(put("/api/v1/farmers/" + farmerId + "/bank-details").contentType("application/json")
				.content("{\"bankName\":\"" + BANK + "\",\"accountNumber\":\"" + ACCOUNT
						+ "\",\"accountHolderName\":\"" + HOLDER + "\"}"), ownerToken, 200);
		call(post("/api/v1/farmers/" + farmerId + "/consent"), ownerToken, 200);

		// A Ledger balance of 100.00 backed by one entry, then one Disbursement confirmed through the real upload route.
		DbFixtures db = new DbFixtures(jdbcTemplate);
		String intake = db.intake(farmerId, ownerCenter);
		db.ledger(farmerId, "INTAKE_INCREASE", "100.00", "100.00", intake, null);
		jdbcTemplate.update("UPDATE farmer SET ledger_balance = 100.00 WHERE farmer_id = ?", farmerId);
		disbursementId = support.initiated(farmerId, ownerAdmin, "40.00", "CASH");
		call(multipart(HttpMethod.PUT, "/api/v1/disbursements/" + disbursementId + "/proof-of-payment")
				.file(new MockMultipartFile("proofFile", "p.pdf", "application/pdf", PROOF)), ownerToken, 200);
	}

	@AfterEach
	void cleanUp() throws Exception {
		for (String name : DisbursementTestSupport.newFiles(storageDir, filesBefore)) {
			Files.deleteIfExists(storageDir.resolve(name));
		}
		jdbcTemplate.update("DELETE FROM data_subject_request WHERE farmer_id = ?", farmerId);
		jdbcTemplate.update("DELETE FROM ledger_entry WHERE farmer_id = ?", farmerId);
		jdbcTemplate.update("DELETE FROM disbursement WHERE farmer_id = ?", farmerId);
		jdbcTemplate.update("DELETE FROM milk_intake_record WHERE farmer_id = ?", farmerId);
		jdbcTemplate.update("DELETE FROM farmer WHERE farmer_id = ?", farmerId);
		support.cleanUp();
	}

	private String login(String username) throws Exception {
		String body = mockMvc.perform(post("/api/v1/auth/staff/login").contentType("application/json")
				.content("{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private String call(AbstractMockHttpServletRequestBuilder<?> request, String token, int expected) throws Exception {
		request.header("Authorization", "Bearer " + token);
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private static boolean contains(byte[] haystack, byte[] needle) {
		return new String(haystack, StandardCharsets.ISO_8859_1)
				.contains(new String(needle, StandardCharsets.ISO_8859_1));
	}

	// Given a Farmer with contact and bank details
	// When the raw row is read
	// Then the mobile number, contact details, bank name, holder name and account number are v1: ciphertext, and no
	//      column of the row holds a plaintext value
	@Test
	void reqFuncPdpa1_givenFarmerWithBankDetails_whenReadingRawRow_thenEveryPiiColumnIsCiphertext() {
		Map<String, Object> raw = jdbcTemplate.queryForMap("SELECT * FROM farmer WHERE farmer_id = ?", farmerId);

		for (String column : new String[] { "mobile_number", "contact_details", "bank_name",
				"bank_account_holder_name", "bank_account_number" }) {
			assertThat((String) raw.get(column)).as(column).startsWith("v1:");
		}
		assertThat(raw.values().stream().filter(String.class::isInstance).map(String::valueOf)).noneMatch(
				v -> v.contains(MOBILE) || v.contains(CONTACT) || v.contains(BANK) || v.contains(HOLDER)
						|| v.contains(ACCOUNT));
	}

	// Given a confirmed Proof of Payment
	// When the stored file is read from disk
	// Then it holds neither the plaintext marker nor the PDF signature, and the database holds only the server reference
	@Test
	void reqFuncPdpa1_givenConfirmedProof_whenInspectingFileOnDisk_thenNoPlaintext() throws Exception {
		String reference = support.fileRef(disbursementId);
		byte[] onDisk = Files.readAllBytes(storageDir.resolve(reference + ".enc"));

		assertThat(reference).matches("[0-9a-f-]{36}\\.pdf");
		assertThat(contains(onDisk, FILE_MARKER.getBytes(StandardCharsets.UTF_8))).isFalse();
		assertThat(contains(onDisk, "%PDF".getBytes(StandardCharsets.UTF_8))).isFalse();
		assertThat(onDisk.length).isEqualTo(1 + 12 + PROOF.length + 16);
	}

	// Given the Farmer of one center
	// When a caller of ANOTHER center asks for the Ledger balance, the detail, the bank details and the Data Subject
	//      export, and the owning center asks for the same
	// Then the other center gets the identical 404 for all of them (the Ledger balance is the reference), and the
	//      owning center gets 200 with no ciphertext in any body
	@Test
	void reqFuncPdpa1_givenFarmerOfOtherCenter_whenAskingForDetailBankAndExport_thenSame404AsLedgerBalance()
			throws Exception {
		String base = "/api/v1/farmers/" + farmerId;
		String requestBody = "{\"farmerId\":\"" + farmerId + "\",\"requestType\":\"ACCESS\"}";
		String created = call(post("/api/v1/pdpa/requests").contentType("application/json").content(requestBody),
				ownerToken, 201);
		String requestId = JsonPath.read(created, "$.data.requestId");
		String bankBody = "{\"bankName\":\"X\",\"accountNumber\":\"ACC-0000000001\",\"accountHolderName\":\"Y\"}";

		// The other center: the Ledger balance sets the standard, the Farmer data must match it exactly.
		assertThat(call(get(base + "/ledger"), otherToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(call(get(base), otherToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(call(put(base + "/bank-details").contentType("application/json").content(bankBody), otherToken, 404))
				.isEqualTo(NOT_FOUND);
		assertThat(call(patch(base + "/contact-details").contentType("application/json")
				.content("{\"contactDetails\":\"Z\"}"), otherToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(call(post("/api/v1/pdpa/requests").contentType("application/json").content(requestBody),
				otherToken, 404)).isEqualTo(NOT_FOUND);
		assertThat(call(post("/api/v1/pdpa/requests/" + requestId + "/fulfil"), otherToken, 404))
				.isEqualTo(NOT_FOUND);

		// The owning center: all of them work, and nothing returns ciphertext.
		String ledger = call(get(base + "/ledger"), ownerToken, 200);
		String detail = call(get(base), ownerToken, 200);
		String export = call(post("/api/v1/pdpa/requests/" + requestId + "/fulfil"), ownerToken, 200);
		assertThat(ledger + detail + export).doesNotContain("v1:");
		assertThat((String) JsonPath.read(detail, "$.data.mobileNumber")).isEqualTo(MOBILE);
		assertThat(export).contains(MOBILE).doesNotContain(ACCOUNT);
	}
}
