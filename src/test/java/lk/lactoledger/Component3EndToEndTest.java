package lk.lactoledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.collectioncenter.BootstrapAdminRepository;
import lk.lactoledger.collectioncenter.BootstrapCenterRepository;
import lk.lactoledger.collectioncenter.BootstrapProperties;
import lk.lactoledger.collectioncenter.FirstAdminBootstrap;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Component 3 end to end through HTTP and the real login flow, no mocks: TC-BB-PRICE-06 to -08 (REQ-FUNC-PRICE.6, .7,
 * .8, REQ-FUNC-FARMCC.2, REQ-FUNC-LEDGER.2). @Transactional: rolls back, so event delivery is not asserted here (the
 * integration test does that). Hand calculation: volume 10, LR 30, Fat 4.0 -> payout 1020.60 (see IntakeIntegrationTest).
 */
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class Component3EndToEndTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Bootstrap-Pass-42";
	private static final String NOT_REGISTERED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Farmer not found or registration incomplete\",\"meta\":null}";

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

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private String bootstrapAdmin() {
		String username = unique("boss-");
		new FirstAdminBootstrap(new BootstrapProperties(unique("Center-"), "Central", username,
				encoder.encode(PASSWORD)), centers, admins, transactions).bootstrap();
		return username;
	}

	private String login(String username) throws Exception {
		String body = mockMvc.perform(post("/api/v1/auth/staff/login").contentType("application/json")
				.content("{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private String call(MockHttpServletRequestBuilder request, String token, int expected) throws Exception {
		request.header("Authorization", "Bearer " + token);
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private String registerFarmer(String token) throws Exception {
		String mobile = "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
		String registered = call(post("/api/v1/farmers").contentType("application/json")
				.content("{\"mobileNumber\":\"" + mobile + "\",\"phoneType\":\"FEATURE_PHONE\"}"), token, 201);
		return JsonPath.read(registered, "$.data.farmerId");
	}

	private static String intake(String farmerId, String centerId) {
		return "{\"farmerId\":\"" + farmerId + "\",\"collectionCenterId\":\"" + centerId
				+ "\",\"volumeLiters\":10,\"lr\":30,\"fatPercent\":4.0}";
	}

	private static String centerOf(String token) {
		return JsonPath.read(new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1])),
				"$.collectionCenterId");
	}

	// Given two bootstrapped centers A and B, and a Farmer registered at A
	// When A's Admin posts an Intake before consent, then records consent and posts again, and B's Admin tries both ways
	// Then before consent it is 404; after consent 201 with the computed record and the balance equals the payout;
	//      B's Admin gets 403 with A's center id and 404 for A's Farmer with its own center id
	@Test
	void reqFuncPrice8_tcBbPrice06To08_givenBootstrappedCenters_whenIntakeFlowRuns_thenEndToEndAndIsolated()
			throws Exception {
		String tokenA = login(bootstrapAdmin());
		String tokenB = login(bootstrapAdmin());
		String centerA = centerOf(tokenA);
		String centerB = centerOf(tokenB);
		String farmerId = registerFarmer(tokenA);

		assertThat(call(post("/api/v1/intakes").header("Idempotency-Key", java.util.UUID.randomUUID().toString()).contentType("application/json").content(intake(farmerId, centerA)),
				tokenA, 404)).isEqualTo(NOT_REGISTERED);

		call(post("/api/v1/farmers/" + farmerId + "/consent"), tokenA, 200);
		String created = call(post("/api/v1/intakes").header("Idempotency-Key", java.util.UUID.randomUUID().toString()).contentType("application/json")
				.content(intake(farmerId, centerA)), tokenA, 201);

		assertThat(created).contains("\"payoutAmount\":1020.60", "\"nf\":9.1000", "\"snf\":9.10");
		assertThat((String) JsonPath.read(created, "$.data.farmerId")).isEqualTo(farmerId);
		assertThat(jdbcTemplate.queryForObject("SELECT ledger_balance FROM farmer WHERE farmer_id = ?",
				BigDecimal.class, farmerId)).isEqualByComparingTo("1020.60");
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM milk_intake_record WHERE farmer_id = ?",
				Integer.class, farmerId)).isEqualTo(1);

		call(post("/api/v1/intakes").header("Idempotency-Key", java.util.UUID.randomUUID().toString()).contentType("application/json").content(intake(farmerId, centerA)), tokenB,
				403);
		assertThat(call(post("/api/v1/intakes").header("Idempotency-Key", java.util.UUID.randomUUID().toString()).contentType("application/json")
				.content(intake(farmerId, centerB)), tokenB, 404)).isEqualTo(NOT_REGISTERED);
		assertThat(jdbcTemplate.queryForObject("SELECT ledger_balance FROM farmer WHERE farmer_id = ?",
				BigDecimal.class, farmerId)).isEqualByComparingTo("1020.60");
	}
}
