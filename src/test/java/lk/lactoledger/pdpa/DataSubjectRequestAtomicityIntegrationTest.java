package lk.lactoledger.pdpa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.notification.SmsReceiptErasure;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * The two cases that need real commits (ADR-0015 D5, D6): an erasure whose last step fails leaves the request OPEN and the
 * Farmer row unchanged, and two concurrent creates for the same Farmer give exactly one request. Not @Transactional
 * on purpose, so this class deletes what it created. Service level: the caller is a principal in the security context.
 * Traceability (SRS Appendix F): TC-WB-PDPA-03, TC-BB-PDPA-11.
 */
class DataSubjectRequestAtomicityIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final int ROUNDS = 15;

	@Autowired
	private DataSubjectRequestService service;
	@MockitoSpyBean
	private SmsReceiptErasure receipts;

	private final List<String> farmers = new ArrayList<>();
	private String center;
	private String admin;

	@AfterEach
	void cleanUp() {
		SecurityContextHolder.clearContext();
		reset(receipts);
		for (String farmer : farmers) {
			jdbcTemplate.update("DELETE FROM data_subject_request WHERE farmer_id = ?", farmer);
			jdbcTemplate.update("DELETE FROM farmer_portal_session WHERE farmer_id = ?", farmer);
			jdbcTemplate.update("DELETE r FROM sms_receipt r JOIN milk_intake_record i ON i.intake_id = r.intake_id "
					+ "WHERE i.farmer_id = ?", farmer);
			jdbcTemplate.update("DELETE FROM milk_intake_record WHERE farmer_id = ?", farmer);
			jdbcTemplate.update("DELETE FROM farmer WHERE farmer_id = ?", farmer);
		}
		if (center != null) {
			jdbcTemplate.update("DELETE FROM collection_center_staff WHERE collection_center_id = ?", center);
			jdbcTemplate.update("DELETE FROM collection_center WHERE collection_center_id = ?", center);
		}
	}

	private DbFixtures seedCenter() {
		DbFixtures db = new DbFixtures(jdbcTemplate);
		center = db.center();
		admin = db.staffWithUsername(center, "adm-" + UUID.randomUUID().toString().substring(0, 8));
		return db;
	}

	private void actAsAdmin() {
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthentication(
				new AuthenticatedPrincipal(admin, Role.COLLECTION_CENTER_ADMIN, center, null)));
	}

	// Given an OPEN ERASURE request for a Farmer with a receipt and a Portal session, and a last step that fails
	// When the request is fulfilled
	// Then the call fails, the request is still OPEN with no resolution, the Farmer row (number, hash, erased_at) and
	//      the Portal session are as before; with the failure gone, the same request can be fulfilled
	@Test
	void reqFuncPdpa3_givenFailingLastStep_whenFulfillingErasure_thenRequestStaysOpenAndFarmerUnchanged() {
		DbFixtures db = seedCenter();
		String farmer = db.farmerWithPortal(center, "0771234567", "SMARTPHONE", "$2a$04$fakehashfakehashfakehashfake");
		farmers.add(farmer);
		db.smsReceipt(db.intake(farmer, center));
		jdbcTemplate.update("INSERT INTO farmer_portal_session (session_id, farmer_id, session_token, expires_at) "
				+ "VALUES (?, ?, 'fingerprint', ?)", DbFixtures.id(), farmer, LocalDateTime.of(2030, 1, 1, 0, 0));
		actAsAdmin();
		CallerScope scope = new CenterScope(center);
		String requestId = service.create(scope, admin, farmer, DataSubjectRequestType.ERASURE).requestId();
		Map<String, Object> farmerBefore = jdbcTemplate.queryForMap("SELECT * FROM farmer WHERE farmer_id = ?", farmer);
		doThrow(new IllegalStateException("forced failure")).when(receipts).replaceNumbers(any(), any(), any());

		assertThatThrownBy(() -> service.fulfil(scope, admin, requestId)).isInstanceOf(IllegalStateException.class);

		Map<String, Object> request = jdbcTemplate.queryForMap(
				"SELECT * FROM data_subject_request WHERE request_id = ?", requestId);
		assertThat(request.get("status")).isEqualTo("OPEN");
		assertThat(request.get("resolved_at")).isNull();
		assertThat(request.get("resolved_by_staff_id")).isNull();
		assertThat(jdbcTemplate.queryForMap("SELECT * FROM farmer WHERE farmer_id = ?", farmer)).isEqualTo(farmerBefore);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM farmer_portal_session WHERE farmer_id = ?",
				Integer.class, farmer)).isEqualTo(1);

		reset(receipts);
		service.fulfil(scope, admin, requestId);
		assertThat(jdbcTemplate.queryForObject("SELECT status FROM data_subject_request WHERE request_id = ?",
				String.class, requestId)).isEqualTo("FULFILLED");
		assertThat(jdbcTemplate.queryForObject("SELECT erased_at IS NOT NULL FROM farmer WHERE farmer_id = ?",
				Boolean.class, farmer)).isTrue();
	}

	// Given a Farmer and two callers racing to log an ACCESS request (repeated for several Farmers)
	// When both create at the same moment
	// Then exactly one request is created and the other gets "Request already open"
	@Test
	void reqFuncPdpa3_givenTwoParallelCreates_whenRacing_thenExactlyOneRequest() throws Exception {
		DbFixtures db = seedCenter();
		CallerScope scope = new CenterScope(center);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < ROUNDS; round++) {
				String farmer = db.farmer(center);
				farmers.add(farmer);
				CyclicBarrier start = new CyclicBarrier(2);
				Future<Boolean> first = pool.submit(create(start, scope, farmer));
				Future<Boolean> second = pool.submit(create(start, scope, farmer));

				assertThat(first.get() ^ second.get()).as("exactly one success in round %d", round).isTrue();
				assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM data_subject_request WHERE farmer_id = ?",
						Integer.class, farmer)).isEqualTo(1);
			}
		}
		finally {
			pool.shutdownNow();
		}
	}

	/** True when the create succeeded, false when it was refused as already open. */
	private Callable<Boolean> create(CyclicBarrier start, CallerScope scope, String farmer) {
		return () -> {
			actAsAdmin();
			try {
				start.await();
				service.create(scope, admin, farmer, DataSubjectRequestType.ACCESS);
				return true;
			}
			catch (RequestAlreadyOpenException refused) {
				return false;
			}
			finally {
				SecurityContextHolder.clearContext();
			}
		};
	}
}
