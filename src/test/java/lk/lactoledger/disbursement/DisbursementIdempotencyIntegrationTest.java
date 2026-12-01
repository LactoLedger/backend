package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * POST /api/v1/disbursements with an Idempotency-Key on a real MySQL 8.4 (REQ-NF-RELY-5.2, Invariant 4, TBD-32,
 * ADR-0022). Committed data, deleted in @AfterEach. Fake values only.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class DisbursementIdempotencyIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Test-Pass-4242";
	private static final String URL = "/api/v1/disbursements";
	private static final int THREADS = 10;
	private static final int TIMEOUT_SECONDS = 60;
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
	private String adminToken;

	@BeforeEach
	void setUp() throws Exception {
		support = new DisbursementTestSupport(jdbcTemplate);
		storageDir = Path.of(proofProperties.storageDir()).toAbsolutePath().normalize();
		filesBefore = DisbursementTestSupport.storedFiles(storageDir);
		center = support.center();
		adminToken = login(support.admin(center, encoder.encode(PASSWORD)));
	}

	@AfterEach
	void cleanUp() throws Exception {
		for (String name : DisbursementTestSupport.newFiles(storageDir, filesBefore)) {
			Files.deleteIfExists(storageDir.resolve(name));
		}
		jdbcTemplate.update("DELETE FROM disbursement_idempotency_key WHERE collection_center_id = ?", center);
		support.cleanUp();
	}

	private String login(String staffId) throws Exception {
		String body = mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/staff/login").contentType("application/json")
				.content("{\"username\":\"" + support.username(staffId) + "\",\"password\":\"" + PASSWORD + "\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private static String body(String farmer, String amount) {
		return "{\"farmerId\":\"" + farmer + "\",\"method\":\"CASH\",\"amount\":" + amount
				+ ",\"date\":\"2026-10-24\",\"frequencyContext\":\"MONTHLY\"}";
	}

	private MvcResult post(String key, String json, String token) throws Exception {
		var request = MockMvcRequestBuilders.post(URL).contentType("application/json").content(json);
		if (key != null) {
			request.header("Idempotency-Key", key);
		}
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andReturn();
	}

	private int keyRows(String key) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM disbursement_idempotency_key WHERE idempotency_key = ?",
				Integer.class, key);
	}

	private static String newKey() {
		return UUID.randomUUID().toString();
	}

	// Given a first request with a key
	// When the same request is retried
	// Then 201 then 200 with the same data, and exactly one row
	@Test
	void reqFuncDisb1_givenRetry_whenPostingTwice_then201Then200WithOneRow() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "500.00", false);
		String key = newKey();

		MvcResult first = post(key, body(farmer, "10.00"), adminToken);
		MvcResult second = post(key, body(farmer, "10"), adminToken);

		assertThat(first.getResponse().getStatus()).isEqualTo(201);
		assertThat(second.getResponse().getStatus()).isEqualTo(200);
		assertThat(second.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
		assertThat(support.disbursementCount(farmer)).isEqualTo(1);
		assertThat(keyRows(key)).isEqualTo(1);
	}

	// Given no Idempotency-Key header
	// When posting
	// Then 400 with the required text
	@Test
	void reqFuncDisb1_givenNoKey_whenPosting_then400Required() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "500.00", false);

		MvcResult result = post(null, body(farmer, "10.00"), adminToken);

		assertThat(result.getResponse().getStatus()).isEqualTo(400);
		assertThat(result.getResponse().getContentAsString()).contains("Idempotency-Key header is required");
		assertThat(support.disbursementCount(farmer)).isZero();
	}

	// Given a key that is not a UUID
	// When posting
	// Then 400
	@Test
	void reqFuncDisb1_givenNonUuidKey_whenPosting_then400() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "500.00", false);

		assertThat(post("not-a-uuid", body(farmer, "10.00"), adminToken).getResponse().getStatus()).isEqualTo(400);
		assertThat(support.disbursementCount(farmer)).isZero();
	}

	// Given a used key
	// When a different body uses it
	// Then 409 and nothing new is created
	@Test
	void reqFuncDisb1_givenDifferentBody_whenReusingKey_then409() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "500.00", false);
		String key = newKey();
		post(key, body(farmer, "10.00"), adminToken);

		MvcResult result = post(key, body(farmer, "11.00"), adminToken);

		assertThat(result.getResponse().getStatus()).isEqualTo(409);
		assertThat(support.disbursementCount(farmer)).isEqualTo(1);
	}

	// Given a confirmed Disbursement
	// When the creation is retried
	// Then the replay shows CONFIRMED and there is no second Ledger decrease
	@Test
	void invariant4_givenConfirmed_whenRetrying_thenReplayShowsConfirmedAndOneDecrease() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "500.00", false);
		String key = newKey();
		String id = JsonPath.read(post(key, body(farmer, "100.00"), adminToken).getResponse().getContentAsString(),
				"$.data.disbursementId");
		mockMvc.perform(multipart(HttpMethod.PUT, URL + "/" + id + "/proof-of-payment")
				.file(new MockMultipartFile("proofFile", "p.pdf", "application/pdf", PDF))
				.header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());

		MvcResult replay = post(key, body(farmer, "100.00"), adminToken);

		assertThat(replay.getResponse().getStatus()).isEqualTo(200);
		assertThat((String) JsonPath.read(replay.getResponse().getContentAsString(), "$.data.status"))
				.isEqualTo("CONFIRMED");
		assertThat(support.balance(farmer)).isEqualByComparingTo("400.00");
		assertThat(support.entryCount(farmer)).isEqualTo(2);
		assertThat(support.disbursementCount(farmer)).isEqualTo(1);
	}

	// Given a request refused for exceeding the balance
	// When the key is used again afterwards with a valid amount
	// Then the refusal left no key row and the key works
	@Test
	void invariant4_givenRefusedRequest_whenReusingKey_thenNoKeyConsumed() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "50.00", false);
		String key = newKey();

		assertThat(post(key, body(farmer, "600.00"), adminToken).getResponse().getStatus()).isEqualTo(409);
		assertThat(keyRows(key)).isZero();
		assertThat(post(key, body(farmer, "10.00"), adminToken).getResponse().getStatus()).isEqualTo(201);
		assertThat(keyRows(key)).isEqualTo(1);
	}

	// Given two centers
	// When both use the same key
	// Then both create their own Disbursement
	@Test
	void reqFuncDisb1_givenTwoCenters_whenSameKey_thenBothCreate() throws Exception {
		String other = support.center();
		String otherToken = login(support.admin(other, encoder.encode(PASSWORD)));
		String farmer = support.farmerBackedByLedger(center, "500.00", false);
		String otherFarmer = support.farmerBackedByLedger(other, "500.00", false);
		String key = newKey();

		assertThat(post(key, body(farmer, "10.00"), adminToken).getResponse().getStatus()).isEqualTo(201);
		assertThat(post(key, body(otherFarmer, "10.00"), otherToken).getResponse().getStatus()).isEqualTo(201);
		assertThat(keyRows(key)).isEqualTo(2);
		jdbcTemplate.update("DELETE FROM disbursement_idempotency_key WHERE collection_center_id = ?", other);
	}

	// Given 10 identical requests started together
	// When they run
	// Then one row, one 201 and nine 200
	@Test
	void reqFuncDisb1_given10ParallelRequests_whenRun_thenOneRowOne201NineOk() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "500.00", false);
		String key = newKey();
		String json = body(farmer, "10.00");
		CyclicBarrier start = new CyclicBarrier(THREADS);
		ExecutorService pool = Executors.newFixedThreadPool(THREADS);
		List<MvcResult> results = new ArrayList<>();
		try {
			List<Future<MvcResult>> futures = new ArrayList<>();
			for (int i = 0; i < THREADS; i++) {
				futures.add(pool.submit(() -> {
					start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
					return post(key, json, adminToken);
				}));
			}
			for (Future<MvcResult> future : futures) {
				results.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
			}
		}
		finally {
			pool.shutdownNow();
		}

		assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 201).count()).isEqualTo(1);
		assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 200).count()).isEqualTo(THREADS - 1);
		assertThat(support.disbursementCount(farmer)).isEqualTo(1);
		assertThat(keyRows(key)).isEqualTo(1);
	}

	// Given a Staff (not Admin) token and no key
	// When posting
	// Then 403
	@Test
	void reqFuncDisb1_givenStaffWithoutKey_whenPosting_then403() throws Exception {
		String staffToken = login(support.staffMember(center, encoder.encode(PASSWORD)));
		String farmer = support.farmerBackedByLedger(center, "500.00", false);

		assertThat(post(null, body(farmer, "10.00"), staffToken).getResponse().getStatus()).isEqualTo(403);
	}
}
