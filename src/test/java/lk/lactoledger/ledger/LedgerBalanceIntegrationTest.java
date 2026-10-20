package lk.lactoledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * GET /api/v1/farmers/:id/ledger on a real MySQL 8.4 (REQ-FUNC-LEDGER.1): the balance after a real Intake and a
 * confirmed Disbursement decrease. Not @Transactional: steps commit and the class deletes what it created. Fake values
 * only. Traceability (SRS Appendix F): TC-BB-LEDGER-01.
 */
@AutoConfigureMockMvc
class LedgerBalanceIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\","
			+ "\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";

	@Autowired
	private LedgerService service;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@Autowired
	private MockMvc mockMvc;

	private LedgerTestSupport support;
	private TransactionTemplate tx;
	private String center;

	@BeforeEach
	void setUp() {
		support = new LedgerTestSupport(jdbcTemplate);
		tx = new TransactionTemplate(transactionManager);
		center = support.center();
		LedgerTestSupport.actAsStaff(center);
	}

	@AfterEach
	void cleanUp() {
		support.cleanUp();
	}

	private static JwtAuthentication caller(Role role, String centerId) {
		return switch (role) {
			case FARMER -> new JwtAuthentication(new AuthenticatedPrincipal("f1", role, null, "farmer-1"));
			case AGGREGATOR_MANAGEMENT -> new JwtAuthentication(new AuthenticatedPrincipal("a1", role, null, null));
			default -> new JwtAuthentication(new AuthenticatedPrincipal("s1", role, centerId, null));
		};
	}

	private String balance(String farmer, JwtAuthentication caller, int expected) throws Exception {
		return mockMvc.perform(get("/api/v1/farmers/" + farmer + "/ledger").with(authentication(caller)))
				.andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
	}

	/** 100.00 + 50.50 (Intakes) - 30.00 (confirmed Disbursement) = 120.50. */
	private String farmerWithHistory() {
		String farmer = support.farmer(center, "0.00");
		for (String amount : new String[] { "100.00", "50.50" }) {
			String intake = support.intake(farmer, center, amount);
			tx.executeWithoutResult(status -> {
				LockedLedger ledger = service.lockLedger(new CenterScope(center), farmer);
				service.applyIntakeIncrease(ledger, intake, new BigDecimal(amount));
			});
		}
		String disbursement = support.disbursement(farmer, support.staff(center), "CONFIRMED", "30.00");
		tx.executeWithoutResult(status -> {
			LockedLedger ledger = service.lockLedger(new CenterScope(center), farmer);
			service.applyDisbursementDecrease(ledger, disbursement, new BigDecimal("30.00"));
		});
		return farmer;
	}

	// Given a Farmer with real Intakes and a confirmed Disbursement decrease
	// When Staff and then an Admin read the balance
	// Then both get 200 with exactly farmerId and balance 120.50 as a JSON number, in the standard envelope
	@Test
	void reqFuncLedger1_givenRealHistory_whenStaffAndAdminRead_thenExactTwoFieldBody() throws Exception {
		String farmer = farmerWithHistory();

		for (Role role : new Role[] { Role.COLLECTION_CENTER_STAFF, Role.COLLECTION_CENTER_ADMIN }) {
			String json = balance(farmer, caller(role, center), 200);

			assertThat(json).contains("\"balance\":120.50");
			assertThat(json).doesNotContain("\"balance\":\"");
			assertThat((Boolean) JsonPath.read(json, "$.success")).isTrue();
			assertThat((Object) JsonPath.read(json, "$.error")).isNull();
			assertThat((Map<String, Object>) JsonPath.read(json, "$.data")).containsOnlyKeys("farmerId", "balance");
			assertThat((String) JsonPath.read(json, "$.data.farmerId")).isEqualTo(farmer);
		}
	}

	// Given a new Farmer
	// When the balance is read
	// Then 0.00
	@Test
	void reqFuncLedger1_givenNewFarmer_whenRead_thenZero() throws Exception {
		String farmer = support.farmer(center, "0.00");

		assertThat(balance(farmer, caller(Role.COLLECTION_CENTER_STAFF, center), 200)).contains("\"balance\":0.00");
	}

	// Given a Farmer of another Collection Center, and an unknown id
	// When this center's Staff read them
	// Then the same 404 body for both
	@Test
	void reqFuncLedger1_givenOtherCenterOrUnknownFarmer_whenRead_thenIdentical404() throws Exception {
		String foreign = support.farmer(support.center(), "10.00");
		JwtAuthentication staff = caller(Role.COLLECTION_CENTER_STAFF, center);

		assertThat(balance(foreign, staff, 404)).isEqualTo(NOT_FOUND);
		assertThat(balance("no-such-farmer", staff, 404)).isEqualTo(NOT_FOUND);
	}

	// Given a Farmer token, an Aggregator Management token, and no token
	// When each reads the balance
	// Then 403 with the exact text for the tokens, and 401 for none
	@Test
	void reqFuncLedger1_givenWrongRolesOrNoToken_whenRead_then403Or401WithExactBodies() throws Exception {
		String farmer = support.farmer(center, "0.00");

		assertThat(balance(farmer, caller(Role.FARMER, null), 403)).isEqualTo(FORBIDDEN);
		assertThat(balance(farmer, caller(Role.AGGREGATOR_MANAGEMENT, null), 403)).isEqualTo(FORBIDDEN);
		// setUp left a staff caller on this thread, and the authentication() post-processor keeps the last one.
		TestSecurityContextHolder.clearContext();
		String none = mockMvc.perform(get("/api/v1/farmers/" + farmer + "/ledger"))
				.andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
		assertThat(none).isEqualTo(UNAUTHORIZED);
	}

	// Given a Farmer with history
	// When the balance is read twice
	// Then the entry count and the stored balance are identical before and after (read-only), and the route does not
	//      clash with /ledger/audit
	@Test
	void reqFuncLedger1_givenRead_whenCalled_thenNothingChangesAndAuditRouteStillWorks() throws Exception {
		String farmer = farmerWithHistory();
		int entriesBefore = support.entryCount(farmer);
		BigDecimal balanceBefore = support.balance(farmer);

		balance(farmer, caller(Role.COLLECTION_CENTER_STAFF, center), 200);
		balance(farmer, caller(Role.COLLECTION_CENTER_ADMIN, center), 200);

		assertThat(support.entryCount(farmer)).isEqualTo(entriesBefore).isEqualTo(3);
		assertThat(support.balance(farmer)).isEqualByComparingTo(balanceBefore).isEqualByComparingTo("120.50");
		mockMvc.perform(get("/api/v1/farmers/" + farmer + "/ledger/audit")
				.with(authentication(caller(Role.COLLECTION_CENTER_ADMIN, center)))).andExpect(status().isOk());
	}
}
