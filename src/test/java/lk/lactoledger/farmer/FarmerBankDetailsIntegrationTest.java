package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.auth.PhoneType;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.security.BankAccountProtector;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.db.PiiFixtures;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bank details, Bank-Disbursement eligibility and the phone-type update on a real MySQL 8.4 (REQ-FUNC-FARMCC.3, .4).
 * Tokens come from the REAL login endpoints. @Transactional: every test rolls back. All values are fake.
 * Seed: Centers X and Y; Admin and Staff at X, Admin at Y; one Portal Farmer; one Aggregator.
 * Traceability (SRS Appendix F): TC-BB-FARMCC-03, TC-BB-FARMCC-04.
 */
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class FarmerBankDetailsIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String FARMERS = "/api/v1/farmers/";
	private static final String ACCOUNT = "ACC-1234567890";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\","
			+ "\"meta\":null}";
	private static final String INVALID = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\","
			+ "\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private FarmerCCService service;
	@Autowired
	private FarmerRepository repository;
	@Autowired
	private BankAccountProtector protector;

	private DbFixtures db;
	private String centerX;
	private String centerY;
	private String adminX;
	private String staffX;
	private String adminY;
	private String portalMobile;
	private String aggregator;

	@BeforeEach
	void seed() {
		db = new DbFixtures(jdbcTemplate);
		String hash = encoder.encode(PASSWORD);
		centerX = db.center();
		centerY = db.center();
		adminX = unique("ax-");
		staffX = unique("sx-");
		adminY = unique("ay-");
		db.staffWithLogin(centerX, adminX, "ADMIN", hash);
		db.staffWithLogin(centerX, staffX, "STAFF", hash);
		db.staffWithLogin(centerY, adminY, "ADMIN", hash);
		portalMobile = "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
		db.farmerWithPortal(centerX, portalMobile, "SMARTPHONE", hash);
		aggregator = unique("agg-");
		db.aggregatorOfficialWithHash(aggregator, hash);
	}

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
	}

	// ---- helpers ------------------------------------------------------------------------------------------

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private String token(String path, String key, String identity) throws Exception {
		String json = "{\"" + key + "\":\"" + identity + "\",\"password\":\"" + PASSWORD + "\"}";
		String body = mockMvc.perform(post(path).contentType("application/json").content(json))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private String staffToken(String username) throws Exception {
		return token("/api/v1/auth/staff/login", "username", username);
	}

	private String call(MockHttpServletRequestBuilder request, String token, int expected) throws Exception {
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private String putBank(String token, String farmerId, String json, int expected) throws Exception {
		return call(put(FARMERS + farmerId + "/bank-details").contentType("application/json").content(json), token,
				expected);
	}

	private String patchPhone(String token, String farmerId, String json, int expected) throws Exception {
		return call(patch(FARMERS + farmerId + "/phone-type").contentType("application/json").content(json), token,
				expected);
	}

	private static String bank(String bankName, String account, String holder) {
		return "{\"bankName\":\"" + bankName + "\",\"accountNumber\":\"" + account + "\",\"accountHolderName\":\""
				+ holder + "\"}";
	}

	private static String phone(String type) {
		return "{\"phoneType\":\"" + type + "\"}";
	}

	private Map<String, Object> row(String farmerId) {
		return new LinkedHashMap<>(jdbcTemplate.queryForMap("SELECT * FROM farmer WHERE farmer_id = ?", farmerId));
	}

	private static void runAs(AuthenticatedPrincipal principal) {
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthentication(principal));
	}

	private void runAsStaff() {
		runAs(new AuthenticatedPrincipal("s1", Role.COLLECTION_CENTER_STAFF, centerX, null));
	}

	// ---- FARMCC.3 / TC-BB-FARMCC-03 -----------------------------------------------------------------------------------------

	// Given a Farmer of Center X with no bank details
	// When eligibility is asked, bank details are added, and eligibility is asked again
	// Then false, then 200 with the masked number only, then true; the raw column starts with v1: and hides the
	//      number, the Farmer id binds it, and the response has no full number, ciphertext or ledger data
	@Test
	void reqFuncFarmcc3_givenFarmerWithoutBankDetails_whenAdded_thenEligibleAndOnlyCiphertextStored()
			throws Exception {
		String farmerId = db.farmer(centerX);
		runAsStaff();
		assertThat(service.isBankEligible(new CenterScope(centerX), farmerId)).isFalse();

		String response = putBank(staffToken(adminX), farmerId, bank("Fake Bank", ACCOUNT, "A. Holder"), 200);

		assertThat((String) JsonPath.read(response, "$.data.farmerId")).isEqualTo(farmerId);
		assertThat((String) JsonPath.read(response, "$.data.bankName")).isEqualTo("Fake Bank");
		assertThat((String) JsonPath.read(response, "$.data.maskedAccountNumber")).isEqualTo("****7890");
		assertThat((String) JsonPath.read(response, "$.data.accountHolderName")).isEqualTo("A. Holder");
		assertThat((Boolean) JsonPath.read(response, "$.data.bankDisbursementEligible")).isTrue();
		String stored = (String) row(farmerId).get("bank_account_number");
		assertThat(response).doesNotContain(ACCOUNT, stored, "v1:", "ledger", "credential");
		assertThat(stored).startsWith("v1:").doesNotContain(ACCOUNT);
		assertThat(protector.reveal(farmerId, stored)).isEqualTo(ACCOUNT);
		// ADR-0015 D19: the bank name and the holder name are ciphertext too, and no column holds the plaintext.
		Map<String, Object> raw = row(farmerId);
		assertThat((String) raw.get("bank_name")).startsWith("v1:");
		assertThat((String) raw.get("bank_account_holder_name")).startsWith("v1:");
		assertThat(PiiFixtures.reveal(farmerId, (String) raw.get("bank_name"))).isEqualTo("Fake Bank");
		assertThat(PiiFixtures.reveal(farmerId, (String) raw.get("bank_account_holder_name"))).isEqualTo("A. Holder");
		assertThat(raw.values().stream().filter(String.class::isInstance).map(String::valueOf))
				.noneMatch(v -> v.contains("Fake Bank") || v.contains("A. Holder"));
		assertThatThrownBy(() -> protector.reveal(db.farmer(centerX), stored)).isInstanceOf(IllegalStateException.class);
		runAsStaff();
		assertThat(service.isBankEligible(new CenterScope(centerX), farmerId)).isTrue();
	}

	// Given a Farmer with bank details
	// When a second PUT sends different values
	// Then all three columns are replaced, and the stored value reveals to the new number
	@Test
	void reqFuncFarmcc3_givenExistingBankDetails_whenPutAgain_thenAllThreeValuesReplaced() throws Exception {
		String farmerId = db.farmer(centerX);
		String x = staffToken(adminX);
		putBank(x, farmerId, bank("First Bank", ACCOUNT, "First Holder"), 200);
		String firstStored = (String) row(farmerId).get("bank_account_number");

		putBank(x, farmerId, bank("Second Bank", "NEW-9876543210", "Second Holder"), 200);

		Map<String, Object> stored = row(farmerId);
		assertThat(PiiFixtures.reveal(farmerId, (String) stored.get("bank_name"))).isEqualTo("Second Bank");
		assertThat(PiiFixtures.reveal(farmerId, (String) stored.get("bank_account_holder_name")))
				.isEqualTo("Second Holder");
		assertThat(stored.get("bank_account_number")).isNotEqualTo(firstStored);
		assertThat(protector.reveal(farmerId, (String) stored.get("bank_account_number"))).isEqualTo("NEW-9876543210");
	}

	// Given a 50-character account number
	// When it is added
	// Then it fits the widened column (the stored value is at most 255 characters)
	@Test
	void reqFuncFarmcc3_givenFiftyCharacterAccountNumber_whenAdded_thenStoredValueFitsColumn() throws Exception {
		String farmerId = db.farmer(centerX);
		putBank(staffToken(adminX), farmerId, bank("Fake Bank", "9".repeat(50), "A. Holder"), 200);
		assertThat(((String) row(farmerId).get("bank_account_number")).length()).isLessThanOrEqualTo(255);
	}

	// Given a Farmer of Center Y with a snapshot, and an unknown id
	// When the Admin of Center X puts bank details for them
	// Then the exact generic 404 for both, and the Farmer of Y is unchanged
	@Test
	void reqFuncFarmcc3_givenOtherCenterOrUnknownFarmer_whenAddingBankDetails_then404AndRowUnchanged()
			throws Exception {
		String atY = db.farmer(centerY);
		Map<String, Object> before = row(atY);
		String x = staffToken(adminX);

		assertThat(putBank(x, atY, bank("Fake Bank", ACCOUNT, "A. Holder"), 404)).isEqualTo(NOT_FOUND);
		assertThat(putBank(x, UUID.randomUUID().toString(), bank("Fake Bank", ACCOUNT, "A. Holder"), 404))
				.isEqualTo(NOT_FOUND);

		assertThat(row(atY)).isEqualTo(before);
	}

	// Given a body with a missing field, a blank field, and an over-long field
	// When bank details are added
	// Then the generic 400 each time, and no column is written (no partial write)
	@Test
	void reqFuncFarmcc3_givenIncompleteBody_whenAddingBankDetails_then400AndNothingWritten() throws Exception {
		String farmerId = db.farmer(centerX);
		Map<String, Object> before = row(farmerId);
		String x = staffToken(adminX);
		for (String json : new String[] { "{\"bankName\":\"Fake Bank\",\"accountNumber\":\"" + ACCOUNT + "\"}",
				bank("Fake Bank", ACCOUNT, "   "), bank("", ACCOUNT, "A. Holder"),
				bank("Fake Bank", "9".repeat(51), "A. Holder"), "{}", "not json" }) {
			assertThat(putBank(x, farmerId, json, 400)).isEqualTo(INVALID);
		}
		assertThat(row(farmerId)).isEqualTo(before);
	}

	// Given no token, a Farmer token, an Aggregator Management token, and a Staff token (TBD-07: same as Admin)
	// When each puts bank details
	// Then 401, 403, 403 and 200; the rejected calls change nothing
	@Test
	void reqFuncAuth6_tbd07_givenEachCaller_whenAddingBankDetails_thenOnlyCenterRolesAllowed() throws Exception {
		String farmerId = db.farmer(centerX);
		Map<String, Object> before = row(farmerId);
		String farmerToken = token("/api/v1/auth/portal/login", "mobileNumber", portalMobile);
		String aggregatorToken = token("/api/v1/auth/aggregator/login", "username", aggregator);

		assertThat(putBank(null, farmerId, bank("B", ACCOUNT, "H"), 401)).isEqualTo(UNAUTHORIZED);
		assertThat(putBank(farmerToken, farmerId, bank("B", ACCOUNT, "H"), 403)).isEqualTo(FORBIDDEN);
		assertThat(putBank(aggregatorToken, farmerId, bank("B", ACCOUNT, "H"), 403)).isEqualTo(FORBIDDEN);
		assertThat(row(farmerId)).isEqualTo(before);

		putBank(staffToken(staffX), farmerId, bank("B", ACCOUNT, "H"), 200);
	}

	// Given the service and repository called directly with the wrong role or scope
	// When eligibility and bank details are requested
	// Then AccessDeniedException (role annotations active; Aggregate and Farmer scopes cannot write)
	@Test
	void reqFuncAuth3_givenWrongRoleOrScope_whenCalledDirectly_thenAccessDenied() {
		String farmerId = db.farmer(centerX);
		CenterScope scopeX = new CenterScope(centerX);
		runAs(new AuthenticatedPrincipal(farmerId, Role.FARMER, null, farmerId));
		assertThatThrownBy(() -> service.isBankEligible(scopeX, farmerId)).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.addBankDetails(scopeX, farmerId, "b", "1", "h"))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.updatePhoneType(scopeX, farmerId, PhoneType.SMARTPHONE))
				.isInstanceOf(AccessDeniedException.class);

		assertThatThrownBy(() -> repository.updateBankDetails(new FarmerScope(farmerId), farmerId, "b", "v1:x", "h"))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> repository.updatePhoneType(new AggregateScope(), farmerId, PhoneType.SMARTPHONE))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> repository.findBankEligibility(new AggregateScope(), farmerId))
				.isInstanceOf(AccessDeniedException.class);
		assertThat(repository.findBankEligibility(new CenterScope(centerY), farmerId)).isEmpty();
		assertThat(repository.findBankEligibility(new FarmerScope(farmerId), farmerId)).contains(false);
	}

	// ---- FARMCC.4 / TC-BB-FARMCC-04 -----------------------------------------------------------------------------------------

	// Given a FEATURE_PHONE Farmer
	// When the phone type is changed to SMARTPHONE, then back, then to the same value
	// Then portal eligibility follows the type, and the same-value PATCH is a 200
	@Test
	void reqFuncFarmcc4_givenFeaturePhoneFarmer_whenChangingType_thenPortalEligibilityFollows() throws Exception {
		String farmerId = db.farmer(centerX);
		String x = staffToken(adminX);

		String up = patchPhone(x, farmerId, phone("SMARTPHONE"), 200);
		assertThat((String) JsonPath.read(up, "$.data.phoneType")).isEqualTo("SMARTPHONE");
		assertThat((Boolean) JsonPath.read(up, "$.data.farmerPortalEligible")).isTrue();
		assertThat(row(farmerId).get("phone_type")).isEqualTo("SMARTPHONE");

		String same = patchPhone(x, farmerId, phone("SMARTPHONE"), 200);
		assertThat(same).isEqualTo(up);

		String down = patchPhone(x, farmerId, phone("FEATURE_PHONE"), 200);
		assertThat((Boolean) JsonPath.read(down, "$.data.farmerPortalEligible")).isFalse();
		assertThat(row(farmerId).get("phone_type")).isEqualTo("FEATURE_PHONE");
	}

	// Given an invalid enum string, a null, a missing field and a body that is not JSON
	// When the phone type is changed
	// Then the generic 400 each time, and the row is unchanged
	@Test
	void reqFuncFarmcc4_givenInvalidBodies_whenChangingType_then400AndUnchanged() throws Exception {
		String farmerId = db.farmer(centerX);
		Map<String, Object> before = row(farmerId);
		String x = staffToken(adminX);
		for (String json : new String[] { phone("LANDLINE"), "{\"phoneType\":null}", "{}", "not json" }) {
			assertThat(patchPhone(x, farmerId, json, 400)).isEqualTo(INVALID);
		}
		assertThat(row(farmerId)).isEqualTo(before);
	}

	// Given a Farmer of Center Y and an unknown id
	// When the Admin of Center X changes the phone type
	// Then the exact generic 404 for both, and the Farmer of Y is unchanged
	@Test
	void reqFuncFarmcc4_givenOtherCenterOrUnknownFarmer_whenChangingType_then404AndUnchanged() throws Exception {
		String atY = db.farmer(centerY);
		Map<String, Object> before = row(atY);
		String x = staffToken(adminX);

		assertThat(patchPhone(x, atY, phone("SMARTPHONE"), 404)).isEqualTo(NOT_FOUND);
		assertThat(patchPhone(x, UUID.randomUUID().toString(), phone("SMARTPHONE"), 404)).isEqualTo(NOT_FOUND);

		assertThat(row(atY)).isEqualTo(before);
	}

	// Given no token, a Farmer token, an Aggregator Management token, and a Staff token
	// When each changes the phone type
	// Then 401, 403, 403 and 200; the rejected calls change nothing
	@Test
	void reqFuncAuth6_tbd07_givenEachCaller_whenChangingPhoneType_thenOnlyCenterRolesAllowed() throws Exception {
		String farmerId = db.farmer(centerX);
		Map<String, Object> before = row(farmerId);
		String farmerToken = token("/api/v1/auth/portal/login", "mobileNumber", portalMobile);
		String aggregatorToken = token("/api/v1/auth/aggregator/login", "username", aggregator);

		assertThat(patchPhone(null, farmerId, phone("SMARTPHONE"), 401)).isEqualTo(UNAUTHORIZED);
		assertThat(patchPhone(farmerToken, farmerId, phone("SMARTPHONE"), 403)).isEqualTo(FORBIDDEN);
		assertThat(patchPhone(aggregatorToken, farmerId, phone("SMARTPHONE"), 403)).isEqualTo(FORBIDDEN);
		assertThat(row(farmerId)).isEqualTo(before);

		patchPhone(staffToken(staffX), farmerId, phone("SMARTPHONE"), 200);
	}

	// Given a Farmer with consent, a ledger balance, bank details and a Portal credential hash
	// When the phone type changes both ways
	// Then only phone_type (and updated_at) can differ: every other column is identical
	@Test
	void reqFuncFarmcc4_givenFullFarmerRow_whenChangingPhoneType_thenNoOtherColumnChanges() throws Exception {
		String farmerId = db.farmerWithPortal(centerX, "0770000001", "FEATURE_PHONE", encoder.encode(PASSWORD));
		jdbcTemplate.update("UPDATE farmer SET ledger_balance = 123.45, consent_signature_captured = TRUE, "
				+ "consent_timestamp = '2026-01-02 03:04:05' WHERE farmer_id = ?", farmerId);
		PiiFixtures.putFarmerText(jdbcTemplate, farmerId, "contact_details", "Near the well");
		String x = staffToken(adminX);
		putBank(x, farmerId, bank("Fake Bank", ACCOUNT, "A. Holder"), 200);
		Map<String, Object> before = row(farmerId);

		patchPhone(x, farmerId, phone("SMARTPHONE"), 200);
		Map<String, Object> after = row(farmerId);
		patchPhone(x, farmerId, phone("FEATURE_PHONE"), 200);
		Map<String, Object> back = row(farmerId);

		for (Map<String, Object> changed : java.util.List.of(after, back)) {
			Map<String, Object> left = new LinkedHashMap<>(before);
			Map<String, Object> right = new LinkedHashMap<>(changed);
			for (String column : new String[] { "phone_type", "updated_at" }) {
				left.remove(column);
				right.remove(column);
			}
			assertThat(right).isEqualTo(left);
		}
		assertThat(before.get("ledger_balance")).isEqualTo(DbFixtures.dec("123.45"));
		assertThat(after.get("phone_type")).isEqualTo("SMARTPHONE");
	}

	// ---- REQ-FUNC-PDPA.9 ------------------------------------------------------------------------------------------

	// Given the body type of the bank details route
	// When its components are listed
	// Then they are exactly bank name, account number and holder name
	@Test
	void reqFuncPdpa9_givenBankDetailsRequest_whenListingComponents_thenExactlyThreeFields() {
		assertThat(java.util.Arrays.stream(BankDetailsRequest.class.getRecordComponents())
				.map(java.lang.reflect.RecordComponent::getName)).containsExactly("bankName", "accountNumber",
						"accountHolderName");
	}

	// Given a Farmer of Center X
	// When the bank details request also carries a fourth property (data the Farmer was never asked for)
	// Then the property is ignored (the route answers 200, as Spring Boot ignores unknown JSON properties by default,
	//      it is NOT a 400), and it is stored nowhere: only the three bank columns (and updated_at) changed
	@Test
	void reqFuncPdpa9_givenExtraPropertyInBankDetails_whenPut_thenIgnoredAndOnlyThreeColumnsChange() throws Exception {
		String farmerId = db.farmer(centerX);
		Map<String, Object> before = row(farmerId);

		putBank(staffToken(adminX), farmerId,
				"{\"bankName\":\"Fake Bank\",\"accountNumber\":\"" + ACCOUNT
						+ "\",\"accountHolderName\":\"A. Holder\",\"nationalId\":\"000000000V\"}",
				200);

		Map<String, Object> after = row(farmerId);
		for (String column : new String[] { "bank_name", "bank_account_number", "bank_account_holder_name",
				"updated_at" }) {
			before.remove(column);
			after.remove(column);
		}
		assertThat(after).isEqualTo(before);
		assertThat(jdbcTemplate.queryForList("SELECT bank_name, bank_account_holder_name FROM farmer "
				+ "WHERE farmer_id = ?", farmerId).toString()).doesNotContain("000000000V");
	}

	// ---- logs ---------------------------------------------------------------------------------------------

	// Given bank details added, rejected for a blank field, refused for another center, and a bad phone type
	// When the captured log is inspected
	// Then neither the account number nor the stored ciphertext appears
	@Test
	void reqNfSec33_givenBankDetailsAndErrorPaths_whenInspectingLog_thenNoAccountNumberOrCiphertext(
			CapturedOutput output) throws Exception {
		String farmerId = db.farmer(centerX);
		String atY = db.farmer(centerY);
		String x = staffToken(adminX);

		putBank(x, farmerId, bank("Fake Bank", ACCOUNT, "A. Holder"), 200);
		putBank(x, farmerId, bank("Fake Bank", ACCOUNT, " "), 400);
		putBank(x, atY, bank("Fake Bank", ACCOUNT, "A. Holder"), 404);
		patchPhone(x, farmerId, phone("LANDLINE"), 400);

		String stored = (String) row(farmerId).get("bank_account_number");
		assertThat(output.getAll()).doesNotContain(ACCOUNT, stored, stored.substring(3));
	}
}
