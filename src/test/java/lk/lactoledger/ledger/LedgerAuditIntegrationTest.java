package lk.lactoledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;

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
 * GET /api/v1/farmers/:id/ledger/audit on a real MySQL 8.4 (REQ-FUNC-LEDGER.7): history is built through the real
 * services, then replayed over HTTP. Not @Transactional: steps commit and the class deletes what it created. Fake values
 * only. Traceability (SRS Appendix F): TC-BB-LEDGER-06.
 */
@AutoConfigureMockMvc
class LedgerAuditIntegrationTest extends AbstractMySqlIntegrationTest {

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

	private String audit(String farmer, JwtAuthentication caller, int expected) throws Exception {
		return mockMvc.perform(get("/api/v1/farmers/" + farmer + "/ledger/audit").with(authentication(caller)))
				.andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
	}

	private void intake(String farmer, String amount) {
		String intake = support.intake(farmer, center, amount);
		tx.executeWithoutResult(status -> {
			LockedLedger ledger = service.lockLedger(new CenterScope(center), farmer);
			service.applyIntakeIncrease(ledger, intake, new BigDecimal(amount));
		});
	}

	private void decrease(String farmer, String amount) {
		String disbursement = support.disbursement(farmer, support.staff(center), "CONFIRMED", amount);
		tx.executeWithoutResult(status -> {
			LockedLedger ledger = service.lockLedger(new CenterScope(center), farmer);
			service.applyDisbursementDecrease(ledger, disbursement, new BigDecimal(amount));
		});
	}

	private String farmerWithHistory() {
		String farmer = support.farmer(center, "0.00");
		intake(farmer, "100.00");
		intake(farmer, "50.50");
		decrease(farmer, "30.00");
		return farmer;
	}

	// Given real Intakes and a confirmed Disbursement decrease run through the services
	// When the Admin audits the Farmer
	// Then 200, replayed equals stored equals 120.50 as JSON numbers, consistent, in the standard envelope
	@Test
	void reqFuncLedger7_givenRealHistory_whenAdminAudits_thenConsistentAndEqualToExpected() throws Exception {
		String farmer = farmerWithHistory();

		String json = audit(farmer, caller(Role.COLLECTION_CENTER_ADMIN, center), 200);

		assertThat(json).contains("\"replayedBalance\":120.50", "\"storedBalance\":120.50", "\"consistent\":true");
		assertThat((Boolean) JsonPath.read(json, "$.success")).isTrue();
		assertThat((Object) JsonPath.read(json, "$.error")).isNull();
		assertThat((java.util.Map<String, Object>) JsonPath.read(json, "$.data")).containsOnlyKeys("replayedBalance",
				"storedBalance", "consistent");
		assertThat(support.balance(farmer)).isEqualByComparingTo("120.50");
	}

	// Given a stored balance corrupted directly in the database
	// When the Admin audits the Farmer
	// Then still 200, consistent = false, and the replayed value is unchanged
	@Test
	void reqFuncLedger7_givenCorruptedStoredBalance_whenAdminAudits_then200InconsistentReplayUnchanged()
			throws Exception {
		String farmer = farmerWithHistory();
		jdbcTemplate.update("UPDATE farmer SET ledger_balance = 999.99 WHERE farmer_id = ?", farmer);

		String json = audit(farmer, caller(Role.COLLECTION_CENTER_ADMIN, center), 200);

		assertThat(json).contains("\"replayedBalance\":120.50", "\"storedBalance\":999.99", "\"consistent\":false");
	}

	// Given a new Farmer with no entries
	// When the Admin audits the Farmer
	// Then 0.00 / 0.00 / consistent
	@Test
	void reqFuncLedger7_givenNewFarmer_whenAdminAudits_thenZeroZeroConsistent() throws Exception {
		String farmer = support.farmer(center, "0.00");

		String json = audit(farmer, caller(Role.COLLECTION_CENTER_ADMIN, center), 200);

		assertThat(json).contains("\"replayedBalance\":0.00", "\"storedBalance\":0.00", "\"consistent\":true");
	}

	// Given a Farmer of another Collection Center, and an unknown id
	// When this center's Admin audits them
	// Then the same 404 body for both
	@Test
	void reqFuncLedger7_givenOtherCenterOrUnknownFarmer_whenAdminAudits_thenIdentical404() throws Exception {
		String otherCenter = support.center();
		String foreign = support.farmer(otherCenter, "0.00");
		JwtAuthentication admin = caller(Role.COLLECTION_CENTER_ADMIN, center);

		assertThat(audit(foreign, admin, 404)).isEqualTo(NOT_FOUND);
		assertThat(audit("no-such-farmer", admin, 404)).isEqualTo(NOT_FOUND);
		assertThat(audit(foreign, caller(Role.COLLECTION_CENTER_ADMIN, otherCenter), 200)).contains("\"consistent\":true");
	}

	// Given a Staff, a Farmer and an Aggregator Management token, and no token
	// When each calls the endpoint
	// Then 403 with the exact text for the three tokens, and 401 for none
	@Test
	void reqFuncLedger7_givenWrongRolesOrNoToken_whenAuditing_then403Or401WithExactBodies() throws Exception {
		String farmer = support.farmer(center, "0.00");

		assertThat(audit(farmer, caller(Role.COLLECTION_CENTER_STAFF, center), 403)).isEqualTo(FORBIDDEN);
		assertThat(audit(farmer, caller(Role.FARMER, null), 403)).isEqualTo(FORBIDDEN);
		assertThat(audit(farmer, caller(Role.AGGREGATOR_MANAGEMENT, null), 403)).isEqualTo(FORBIDDEN);
		// setUp left a staff caller on this thread, and the authentication() post-processor keeps the last one.
		TestSecurityContextHolder.clearContext();
		String none = mockMvc.perform(get("/api/v1/farmers/" + farmer + "/ledger/audit"))
				.andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
		assertThat(none).isEqualTo(UNAUTHORIZED);
	}

	// Given a Farmer with history
	// When the audit is called, including on a corrupted balance
	// Then the entry count and the stored balance are identical before and after (read-only)
	@Test
	void reqFuncLedger7_givenAudit_whenCalled_thenNothingChanges() throws Exception {
		String farmer = farmerWithHistory();
		jdbcTemplate.update("UPDATE farmer SET ledger_balance = 7.00 WHERE farmer_id = ?", farmer);
		int entriesBefore = support.entryCount(farmer);
		BigDecimal balanceBefore = support.balance(farmer);

		audit(farmer, caller(Role.COLLECTION_CENTER_ADMIN, center), 200);
		audit(farmer, caller(Role.COLLECTION_CENTER_ADMIN, center), 200);

		assertThat(support.entryCount(farmer)).isEqualTo(entriesBefore).isEqualTo(3);
		assertThat(support.balance(farmer)).isEqualByComparingTo(balanceBefore).isEqualByComparingTo("7.00");
	}
}
