package lk.lactoledger.intake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * POST /api/v1/intakes on a real MySQL 8.4 with the real service and repository (REQ-FUNC-PRICE.6, .7, .8,
 * REQ-FUNC-LEDGER.2, .7, REQ-FUNC-SMS.1, REQ-NF-PERF-1.2; ADR-0007). Deliberately NOT @Transactional: a rolled-back
 * test transaction never fires AFTER_COMMIT listeners, so the event assertions would be meaningless. Rows are
 * committed and deleted in @AfterEach. Fake values only.
 * Hand calculation (PRICING_* test values): LR 30, Fat 4.0, volume 10 -> NF = 7.5 + 0.88 + 0.72 = 9.1000, SNF =
 * 7.5 + 0.88 + 0.72 = 9.10, fat tier 4.0 x1.08, SNF tier 9.0 x1.05, payout = 10 x 90.00 x 1.08 x 1.05 = 1020.60.
 * Traceability (SRS Appendix F): TC-BB-PRICE-06, -07, -08, TC-BB-LEDGER-02, TC-BB-LEDGER-06, TC-PERF-02.
 */
@AutoConfigureMockMvc
class IntakeIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String MEASUREMENT = "Invalid or missing intake measurement";
	private static final int THREADS = 12;
	private static final int TIMEOUT_SECONDS = 60;

	/** Records every MilkIntakeRecordedEvent that is delivered after a commit. */
	static class RecordingListener {
		final List<MilkIntakeRecordedEvent> delivered = Collections.synchronizedList(new ArrayList<>());

		@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
		void on(MilkIntakeRecordedEvent event) {
			delivered.add(event);
		}
	}

	/** Test-only async listener (REQ-NF-PERF-1.2): blocks on a latch, but only while armed. */
	static class BlockingAsyncListener {
		// Static: the @Async bean is a CGLIB proxy, whose own fields are never populated.
		static final AtomicBoolean ARMED = new AtomicBoolean();
		static volatile CountDownLatch started = new CountDownLatch(1);
		static volatile CountDownLatch release = new CountDownLatch(1);
		static volatile CountDownLatch finished = new CountDownLatch(1);

		static void arm() {
			started = new CountDownLatch(1);
			release = new CountDownLatch(1);
			finished = new CountDownLatch(1);
			ARMED.set(true);
		}

		@Async
		@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
		void on(MilkIntakeRecordedEvent event) throws InterruptedException {
			if (!ARMED.get()) {
				return;
			}
			started.countDown();
			release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
			finished.countDown();
		}
	}

	@TestConfiguration
	@EnableAsync
	static class ListenerConfig {
		@Bean
		RecordingListener recordingListener() {
			return new RecordingListener();
		}

		@Bean
		BlockingAsyncListener blockingAsyncListener() {
			return new BlockingAsyncListener();
		}
	}

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private IntakeService service;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@Autowired
	private IntakeRepository repository;
	@Autowired
	private RecordingListener recorder;
	@Autowired
	@Qualifier("notificationExecutor")
	private ThreadPoolTaskExecutor notificationExecutor;

	private IntakeTestSupport support;
	private String center;

	@BeforeEach
	void setUp() {
		support = new IntakeTestSupport(jdbcTemplate, notificationExecutor);
		center = support.center();
		recorder.delivered.clear();
		BlockingAsyncListener.ARMED.set(false);
	}

	@AfterEach
	void cleanUp() {
		support.cleanUp();
	}

	private static String body(String farmerId, String centerId, String volume, String lr, String fat) {
		return "{\"farmerId\":" + quote(farmerId) + ",\"collectionCenterId\":" + quote(centerId)
				+ ",\"volumeLiters\":" + volume + ",\"lr\":" + lr + ",\"fatPercent\":" + fat + "}";
	}

	private static String quote(String value) {
		return value == null ? "null" : "\"" + value + "\"";
	}

	private MvcResult send(String body, String callerCenter) throws Exception {
		return mockMvc.perform(post("/api/v1/intakes").header("Idempotency-Key", java.util.UUID.randomUUID().toString()).contentType("application/json").content(body)
				.with(authentication(IntakeTestSupport.staffOf(callerCenter)))).andReturn();
	}

	// Given a registered Farmer with balance 100.00 and the worked example (volume 10, LR 30, Fat 4.0)
	// When the Intake is posted
	// Then 201 with JSON numbers; the balance is exactly 100.00 + 1020.60; one INTAKE_INCREASE entry with the Intake id
	//      and the right resulting balance; the stored record has the B.4 columns and a server timestamp; and exactly
	//      one event is delivered after commit with the right content
	@Test
	void reqFuncPrice8_givenRegisteredFarmer_whenPosted_thenRecordLedgerAndExactlyOneEvent() throws Exception {
		String farmer = support.registeredFarmer(center, "100.00");

		MvcResult result = send(body(farmer, center, "10", "30", "4.0"), center);

		String json = result.getResponse().getContentAsString();
		assertThat(result.getResponse().getStatus()).isEqualTo(201);
		assertThat(json).contains("\"volumeLiters\":10.00", "\"lr\":30.00", "\"fatPercent\":4.00", "\"snf\":9.10",
				"\"nf\":9.1000", "\"payoutAmount\":1020.60");
		String intakeId = JsonPath.read(json, "$.data.intakeId");
		assertThat((String) JsonPath.read(json, "$.data.farmerId")).isEqualTo(farmer);
		assertThat((String) JsonPath.read(json, "$.data.collectionCenterId")).isEqualTo(center);

		assertThat(support.balance(farmer)).isEqualByComparingTo("1120.60");
		Map<String, Object> entry = jdbcTemplate.queryForMap("SELECT * FROM ledger_entry WHERE farmer_id = ?", farmer);
		assertThat(entry.get("event_type")).isEqualTo("INTAKE_INCREASE");
		assertThat(entry.get("source_intake_id")).isEqualTo(intakeId);
		assertThat(entry.get("source_disbursement_id")).isNull();
		assertThat((BigDecimal) entry.get("amount")).isEqualByComparingTo("1020.60");
		assertThat((BigDecimal) entry.get("resulting_balance")).isEqualByComparingTo("1120.60");

		Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM milk_intake_record WHERE intake_id = ?",
				intakeId);
		assertThat(row.keySet()).containsExactlyInAnyOrder("intake_id", "farmer_id", "collection_center_id",
				"volume_liters", "lr_clr", "fat_percent", "snf_percent", "nf_value", "payout_amount",
				"intake_timestamp");
		assertThat(row.get("farmer_id")).isEqualTo(farmer);
		assertThat(row.get("collection_center_id")).isEqualTo(center);
		assertThat((BigDecimal) row.get("volume_liters")).isEqualByComparingTo("10.00");
		assertThat((BigDecimal) row.get("lr_clr")).isEqualByComparingTo("30.00");
		assertThat((BigDecimal) row.get("fat_percent")).isEqualByComparingTo("4.00");
		assertThat((BigDecimal) row.get("snf_percent")).isEqualByComparingTo("9.10");
		assertThat((BigDecimal) row.get("nf_value")).isEqualByComparingTo("9.1000");
		assertThat((BigDecimal) row.get("payout_amount")).isEqualByComparingTo("1020.60");
		LocalDateTime stored = (LocalDateTime) row.get("intake_timestamp");
		Instant responded = Instant.parse(JsonPath.read(json, "$.data.intakeTimestamp"));
		assertThat(json).containsPattern("\"intakeTimestamp\":\"[0-9T:-]+Z\"");
		assertThat(stored).isEqualTo(LocalDateTime.ofInstant(responded, ZoneOffset.UTC));
		assertThat(stored).isBetween(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(2),
				LocalDateTime.now(ZoneOffset.UTC).plusMinutes(2));

		assertThat(recorder.delivered).hasSize(1);
		MilkIntakeRecordedEvent event = recorder.delivered.get(0);
		assertThat(event.intakeId()).isEqualTo(intakeId);
		assertThat(event.farmerId()).isEqualTo(farmer);
		assertThat(event.mobileNumber()).isEqualTo(support.mobileOf(farmer));
		assertThat(event.volumeLiters()).isEqualByComparingTo("10.00");
		assertThat(event.lr()).isEqualByComparingTo("30.00");
		assertThat(event.fatPercent()).isEqualByComparingTo("4.00");
		assertThat(event.snf()).isEqualByComparingTo("9.10");
		assertThat(event.accumulatedBalance()).isEqualByComparingTo("1120.60");
		assertThat(event.intakeTimestamp()).isEqualTo(responded);
	}

	// Given a registered Farmer, a Farmer without consent, another center's Farmer, and bad requests
	// When each rejected request is posted
	// Then the status and message are right, and there are zero new Intakes, zero ledger entries, an unchanged balance
	//      and zero events
	@Test
	void reqFuncPrice7_givenRejectedRequests_whenPosted_thenNothingWrittenAndNoEvent() throws Exception {
		String farmer = support.registeredFarmer(center, "50.00");
		String noConsent = support.farmerWithoutConsent(center);
		String otherCenter = support.center();
		String foreign = support.registeredFarmer(otherCenter, "70.00");

		record Rejected(String body, String caller, int status, String message) {
		}
		List<Rejected> cases = List.of(
				new Rejected(body(farmer, center, "0", "30", "4.0"), center, 400, MEASUREMENT),
				new Rejected(body(farmer, center, "-1", "30", "4.0"), center, 400, MEASUREMENT),
				new Rejected(body(farmer, center, "10", "-1", "4.0"), center, 400, MEASUREMENT),
				new Rejected(body(farmer, center, "10", "30", "100.01"), center, 400, MEASUREMENT),
				new Rejected(body(farmer, center, "10", "30", "-0.5"), center, 400, MEASUREMENT),
				new Rejected(body(farmer, center, "10.005", "30", "4.0"), center, 400, MEASUREMENT),
				new Rejected(body(farmer, center, "\"abc\"", "30", "4.0"), center, 400, MEASUREMENT),
				new Rejected(body(farmer, center, "10", "null", "4.0"), center, 400, MEASUREMENT),
				new Rejected("{broken", center, 400, MEASUREMENT),
				new Rejected(body("", center, "10", "30", "4.0"), center, 400, "Invalid request"),
				new Rejected(body(farmer, otherCenter, "10", "30", "4.0"), center, 403,
						"Insufficient privileges for this action"),
				new Rejected(body("no-such-farmer", center, "10", "30", "4.0"), center, 404,
						"Farmer not found or registration incomplete"),
				new Rejected(body(foreign, otherCenter, "10", "30", "4.0"), center, 403,
						"Insufficient privileges for this action"),
				new Rejected(body(foreign, center, "10", "30", "4.0"), center, 404,
						"Farmer not found or registration incomplete"),
				new Rejected(body(noConsent, center, "10", "30", "4.0"), center, 404,
						"Farmer not found or registration incomplete"));
		for (Rejected c : cases) {
			MvcResult result = send(c.body(), c.caller());
			assertThat(result.getResponse().getStatus()).as(c.body()).isEqualTo(c.status());
			String json = result.getResponse().getContentAsString();
			assertThat((String) JsonPath.read(json, "$.error")).as(c.body()).isEqualTo(c.message());
			assertThat((Boolean) JsonPath.read(json, "$.success")).isFalse();
		}

		for (String id : List.of(farmer, noConsent, foreign)) {
			assertThat(support.intakeCount(id)).isZero();
			assertThat(support.entryCount(id)).isZero();
		}
		assertThat(support.balance(farmer)).isEqualByComparingTo("50.00");
		assertThat(support.balance(foreign)).isEqualByComparingTo("70.00");
		assertThat(recorder.delivered).isEmpty();
	}

	// Given an outer transaction around the service call
	// When something fails after the service returns
	// Then the Intake, the entry and the balance change roll back, and NO event is delivered
	@Test
	void reqFuncPrice8_givenFailureAfterServiceReturns_whenOuterTransactionRollsBack_thenNothingKeptNoEvent() {
		String farmer = support.registeredFarmer(center, "20.00");
		IntakeTestSupport.actAsStaff(center);
		TransactionTemplate tx = new TransactionTemplate(transactionManager);

		assertThatThrownBy(() -> tx.execute(status -> {
			service.record(new CenterScope(center), IdempotencyKey.parse(java.util.UUID.randomUUID().toString()),
					new IntakeRequest(farmer, center, new BigDecimal("10"), new BigDecimal("30"), new BigDecimal("4.0")));
			throw new IllegalStateException("simulated failure after the service returned");
		})).isInstanceOf(IllegalStateException.class);

		assertThat(support.intakeCount(farmer)).isZero();
		assertThat(support.entryCount(farmer)).isZero();
		assertThat(support.balance(farmer)).isEqualByComparingTo("20.00");
		assertThat(recorder.delivered).isEmpty();
	}

	// Given 12 parallel Intakes for the SAME Farmer, each through the service in its own transaction
	// When they all start together
	// Then there is no deadlock or error, the balance is the initial plus every payout, there are 12 Intakes, 12
	//      entries and 12 events, and the resulting balances form one unbroken chain
	@Test
	void reqFuncLedger2_givenParallelIntakesForOneFarmer_whenRecording_thenConsistentAndNoDeadlock()
			throws Exception {
		String farmer = support.registeredFarmer(center, "100.00");
		CyclicBarrier start = new CyclicBarrier(THREADS);
		ExecutorService pool = Executors.newFixedThreadPool(THREADS);
		BigDecimal payouts = BigDecimal.ZERO;
		try {
			List<Future<IntakeResponse>> futures = new ArrayList<>();
			for (int i = 1; i <= THREADS; i++) {
				IntakeRequest request = new IntakeRequest(farmer, center, new BigDecimal(i + ".50"),
						new BigDecimal("30"), new BigDecimal("4.0"));
				futures.add(pool.submit(() -> {
					IntakeTestSupport.actAsStaff(center);
					try {
						start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
						return service.record(new CenterScope(center), IdempotencyKey.parse(java.util.UUID.randomUUID().toString()), request).response();
					}
					finally {
						IntakeTestSupport.clearSecurity();
					}
				}));
			}
			for (Future<IntakeResponse> future : futures) {
				payouts = payouts.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS).payoutAmount());
			}
		}
		finally {
			pool.shutdownNow();
		}

		assertThat(support.balance(farmer)).isEqualByComparingTo(new BigDecimal("100.00").add(payouts));
		assertThat(support.intakeCount(farmer)).isEqualTo(THREADS);
		assertThat(support.entryCount(farmer)).isEqualTo(THREADS);
		assertThat(recorder.delivered).hasSize(THREADS);
		List<Map<String, Object>> entries = jdbcTemplate
				.queryForList("SELECT amount, resulting_balance FROM ledger_entry WHERE farmer_id = ?", farmer);
		Set<BigDecimal> results = new HashSet<>();
		Set<BigDecimal> starts = new HashSet<>();
		for (Map<String, Object> entry : entries) {
			BigDecimal result = (BigDecimal) entry.get("resulting_balance");
			assertThat(results.add(result)).as("distinct resulting balance").isTrue();
			assertThat(starts.add(result.subtract((BigDecimal) entry.get("amount")))).as("no forked chain").isTrue();
		}
		Set<BigDecimal> possibleStarts = new HashSet<>(results);
		possibleStarts.add(new BigDecimal("100.00"));
		assertThat(possibleStarts).containsAll(starts);
		assertThat(starts).contains(new BigDecimal("100.00"));
	}

	// Given an async AFTER_COMMIT listener that blocks on a latch
	// When an Intake is posted
	// Then the HTTP response is already back while the listener is still blocked, and it finishes only when released
	@Test
	void reqNfPerf12_givenBlockedAsyncListener_whenPosted_thenResponseReturnsBeforeListenerFinishes()
			throws Exception {
		String farmer = support.registeredFarmer(center, "0.00");
		BlockingAsyncListener.arm();

		MvcResult result = send(body(farmer, center, "10", "30", "4.0"), center);

		assertThat(result.getResponse().getStatus()).isEqualTo(201);
		assertThat(BlockingAsyncListener.started.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
		assertThat(BlockingAsyncListener.finished.getCount()).as("listener still blocked after the response").isEqualTo(1);
		BlockingAsyncListener.release.countDown();
		assertThat(BlockingAsyncListener.finished.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
	}

	// Given the Intake repository called directly
	// When the scope is a Farmer or Aggregate scope, or the Farmer is outside the center
	// Then it refuses (AccessDenied) or finds nothing (ResourceNotFound), and no row is inserted
	@Test
	void reqFuncAuth3_givenWrongScope_whenInsertingIntake_thenRefusedAndNothingInserted() {
		String farmer = support.registeredFarmer(center, "0.00");
		String otherCenter = support.center();
		NewIntake intake = new NewIntake(farmer, new BigDecimal("10.00"), new BigDecimal("30.00"),
				new BigDecimal("4.00"), new BigDecimal("9.10"), new BigDecimal("9.1000"), new BigDecimal("1020.60"),
				Instant.now());

		assertThatThrownBy(() -> repository.insert(new lk.lactoledger.auth.CallerScope.FarmerScope(farmer), intake))
				.isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
		assertThatThrownBy(() -> repository.insert(new lk.lactoledger.auth.CallerScope.AggregateScope(), intake))
				.isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
		assertThatThrownBy(() -> repository.insert(new CenterScope(otherCenter), intake))
				.isInstanceOf(lk.lactoledger.common.ResourceNotFoundException.class);
		assertThat(support.intakeCount(farmer)).isZero();
	}

	// Given an Instant just before midnight UTC
	// When the repository stores it
	// Then the DATETIME column holds the UTC wall clock of that Instant, whatever the JVM default zone is
	@Test
	void reqFuncPrice6_givenInstantNearMidnightUtc_whenInserting_thenStoredAsUtcWallClock() {
		String farmer = support.registeredFarmer(center, "0.00");
		Instant instant = Instant.parse("2026-10-18T23:59:59Z");
		String intakeId = repository.insert(new CenterScope(center), new NewIntake(farmer, new BigDecimal("10.00"),
				new BigDecimal("30.00"), new BigDecimal("4.00"), new BigDecimal("9.10"), new BigDecimal("9.1000"),
				new BigDecimal("1020.60"), instant));

		LocalDateTime stored = jdbcTemplate.queryForObject(
				"SELECT intake_timestamp FROM milk_intake_record WHERE intake_id = ?", LocalDateTime.class, intakeId);
		assertThat(stored).isEqualTo(LocalDateTime.of(2026, 10, 18, 23, 59, 59));
	}
}
