package lk.lactoledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.Role;
import lk.lactoledger.collectioncenter.BootstrapAdminRepository;
import lk.lactoledger.collectioncenter.BootstrapCenterRepository;
import lk.lactoledger.collectioncenter.BootstrapProperties;
import lk.lactoledger.collectioncenter.FirstAdminBootstrap;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.farmer.FarmerCCService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Component 2 end to end, all through HTTP and the real login flow, no mocks: TC-BB-FARMCC-01 to -07
 * (REQ-FUNC-FARMCC.1 to .7; the first Admin comes from the bootstrap, TBD-18 assumption). The only direct call is the
 * service-level eligibility check, because Epic 8 owns the HTTP side of Bank Disbursement. @Transactional: rolls back.
 */
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class Component2EndToEndTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Bootstrap-Pass-42";
	private static final String STAFF_PASSWORD = "Staff-Pass-12345";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\","
			+ "\"meta\":null}";
	private static final String NOT_REGISTERED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Farmer not found or registration incomplete\",\"meta\":null}";
	private static final String ACCOUNT = "ACC-1234567890";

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
	private FarmerCCService farmers;

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
	}

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private String bootstrapAdmin(String centerName) {
		String username = unique("boss-");
		new FirstAdminBootstrap(new BootstrapProperties(centerName, "Central", username, encoder.encode(PASSWORD)),
				centers, admins, transactions).bootstrap();
		return username;
	}

	private String login(String username, String password) throws Exception {
		String body = mockMvc.perform(post("/api/v1/auth/staff/login").contentType("application/json")
				.content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private String call(MockHttpServletRequestBuilder request, String token, int expected) throws Exception {
		request.header("Authorization", "Bearer " + token);
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private static String json(String body) {
		return body;
	}

	// Given a bootstrapped Admin of center A and a bootstrapped Admin of center B
	// When A's Admin creates a Staff account, the Staff registers a Farmer, the gate is tried before and after consent,
	//      bank details and a phone type are set, and B's Admin tries to see or change any of it
	// Then every step succeeds for center A in order, the gate fails before consent and passes after, bank
	//      eligibility turns true with only a masked number shown, and every attempt from center B is a 404
	@Test
	void reqFuncFarmcc1To7_tcBbFarmcc01To07_givenBootstrappedCenters_whenWholeFlowRuns_thenEndToEndAndIsolated()
			throws Exception {
		String adminA = bootstrapAdmin(unique("Center-A-"));
		String adminB = bootstrapAdmin(unique("Center-B-"));
		String tokenAdminA = login(adminA, PASSWORD);
		String tokenAdminB = login(adminB, PASSWORD);

		// FARMCC.6: the Admin of A creates a Staff account, which then logs in
		String centerA = JsonPath.read(new String(java.util.Base64.getUrlDecoder()
				.decode(tokenAdminA.split("\\.")[1])), "$.collectionCenterId");
		String staffName = unique("staff-");
		String created = call(post("/api/v1/collection-centers/" + centerA + "/staff")
				.contentType("application/json")
				.content(json("{\"username\":\"" + staffName + "\",\"password\":\"" + STAFF_PASSWORD
						+ "\",\"role\":\"STAFF\"}")), tokenAdminA, 201);
		assertThat((String) JsonPath.read(created, "$.data.collectionCenterId")).isEqualTo(centerA);
		String staffToken = login(staffName, STAFF_PASSWORD);

		// FARMCC.1, .7: the Staff registers a Farmer at center A; a repeat is refused
		String mobile = "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
		String registered = call(post("/api/v1/farmers").contentType("application/json")
				.content("{\"mobileNumber\":\"" + mobile + "\",\"phoneType\":\"FEATURE_PHONE\"}"), staffToken, 201);
		String farmerId = JsonPath.read(registered, "$.data.farmerId");
		assertThat((String) JsonPath.read(registered, "$.data.collectionCenterId")).isEqualTo(centerA);
		call(post("/api/v1/farmers").contentType("application/json")
				.content("{\"mobileNumber\":\"" + mobile + "\",\"phoneType\":\"SMARTPHONE\"}"), staffToken, 409);

		// FARMCC.2: the consent gate fails before consent and passes after it
		String gate = "/api/v1/test-probe/farmer-gate/" + farmerId;
		assertThat(call(get(gate), staffToken, 404)).isEqualTo(NOT_REGISTERED);
		String consent = call(post("/api/v1/farmers/" + farmerId + "/consent"), staffToken, 200);
		assertThat((Boolean) JsonPath.read(consent, "$.data.registrationComplete")).isTrue();
		call(get(gate), staffToken, 200);

		// FARMCC.3: bank details, masked in the response, and the Farmer is bank eligible
		String bank = call(put("/api/v1/farmers/" + farmerId + "/bank-details").contentType("application/json")
				.content("{\"bankName\":\"Fake Bank\",\"accountNumber\":\"" + ACCOUNT
						+ "\",\"accountHolderName\":\"A. Holder\"}"), staffToken, 200);
		assertThat((String) JsonPath.read(bank, "$.data.maskedAccountNumber")).isEqualTo("****7890");
		assertThat(bank).doesNotContain(ACCOUNT, "v1:");
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthentication(
				new AuthenticatedPrincipal("s1", Role.COLLECTION_CENTER_STAFF, centerA, null)));
		assertThat(farmers.isBankEligible(new CenterScope(centerA), farmerId)).isTrue();
		SecurityContextHolder.clearContext();

		// FARMCC.4: phone type to SMARTPHONE makes the Farmer Portal eligible
		String phone = call(patch("/api/v1/farmers/" + farmerId + "/phone-type").contentType("application/json")
				.content("{\"phoneType\":\"SMARTPHONE\"}"), staffToken, 200);
		assertThat((Boolean) JsonPath.read(phone, "$.data.farmerPortalEligible")).isTrue();

		// FARMCC.5: an Admin can create a further Collection Center (the new center has no Admin yet)
		call(post("/api/v1/collection-centers").contentType("application/json")
				.content("{\"name\":\"" + unique("Center-C-") + "\",\"region\":\"North\"}"), tokenAdminA, 201);

		// Isolation (Invariant 6): the Admin of center B sees and changes nothing of center A's Farmer
		assertThat(call(post("/api/v1/farmers/" + farmerId + "/consent"), tokenAdminB, 404)).isEqualTo(NOT_FOUND);
		assertThat(call(put("/api/v1/farmers/" + farmerId + "/bank-details").contentType("application/json")
				.content("{\"bankName\":\"X\",\"accountNumber\":\"99999999\",\"accountHolderName\":\"Y\"}"),
				tokenAdminB, 404)).isEqualTo(NOT_FOUND);
		assertThat(call(patch("/api/v1/farmers/" + farmerId + "/phone-type").contentType("application/json")
				.content("{\"phoneType\":\"FEATURE_PHONE\"}"), tokenAdminB, 404)).isEqualTo(NOT_FOUND);
		assertThat(call(get(gate), tokenAdminB, 404)).isEqualTo(NOT_REGISTERED);
		assertThat(call(post("/api/v1/collection-centers/" + centerA + "/staff").contentType("application/json")
				.content("{\"username\":\"" + unique("x-") + "\",\"password\":\"" + STAFF_PASSWORD
						+ "\",\"role\":\"ADMIN\"}"), tokenAdminB, 404)).isEqualTo(NOT_FOUND);
		// Read side (REQ-NF-PERF-1.4): A's list shows the Farmer as registered, B's list is empty, and a contact-details
		// change by the Staff is visible in the detail
		String listA = call(get("/api/v1/farmers"), staffToken, 200);
		assertThat((java.util.List<Boolean>) JsonPath.read(listA,
				"$.data[?(@.farmerId=='" + farmerId + "')].registrationComplete")).containsExactly(true);
		String listB = call(get("/api/v1/farmers"), tokenAdminB, 200);
		assertThat((Integer) JsonPath.read(listB, "$.meta.total")).isZero();
		call(patch("/api/v1/farmers/" + farmerId + "/contact-details").contentType("application/json")
				.content("{\"contactDetails\":\"New address 7\"}"), staffToken, 200);
		String detail = call(get("/api/v1/farmers/" + farmerId), staffToken, 200);
		assertThat((String) JsonPath.read(detail, "$.data.contactDetails")).isEqualTo("New address 7");
		assertThat(call(get("/api/v1/farmers/" + farmerId), tokenAdminB, 404)).isEqualTo(NOT_FOUND);
		assertThat(jdbcTemplate.queryForObject("SELECT phone_type FROM farmer WHERE farmer_id = ?", String.class,
				farmerId)).isEqualTo("SMARTPHONE");
	}
}
