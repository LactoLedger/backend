package lk.lactoledger.intake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.notification.SmsTestSupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Idempotency of POST /api/v1/intakes on a real MySQL 8.4 with the real service, repositories and SMS dispatch
 * (REQ-NF-RELY-5.2, Invariant 3; ADR-0019). Deliberately NOT @Transactional (the service runs its own transactions and
 * AFTER_COMMIT listeners need real commits); rows are removed in @AfterEach. Fake values only.
 * Hand calculation (same as IntakeIntegrationTest): volume 10, LR 30, Fat 4.0 -> payout 1020.60; volume 10 is the
 * same value as 10.00. Traceability (SRS Appendix F): TC-RELY-02.
 */
@AutoConfigureMockMvc
class IntakeIdempotencyIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final int THREADS = 12;
	private static final int TIMEOUT_SECONDS = 60;
	private static final String KEY_REQUIRED = "Idempotency-Key header is required";
	private static final String KEY_REUSED = "Idempotency-Key was already used with a different request";

	/**
	 * A synchronous listener that fails inside the Intake transaction, only while armed. It is added to the running
	 * context in @BeforeEach instead of being declared as a test configuration, because a test configuration would
	 * create one more cached Spring context (and one more connection pool) in the shared MySQL container. Inert while
	 * FAILURES_LEFT is 0, so the other test classes that share the context are not affected.
	 */
	static class FaultListener implements ApplicationListener<PayloadApplicationEvent<?>> {
		static final AtomicInteger FAILURES_LEFT = new AtomicInteger();
		static volatile long delayMillis;

		@Override
		public void onApplicationEvent(PayloadApplicationEvent<?> event) {
			if (event.getPayload() instanceof MilkIntakeRecordedEvent && FAILURES_LEFT.getAndUpdate(n -> n > 0 ? n - 1 : 0) > 0) {
				sleep(delayMillis);
				throw new IllegalStateException("injected failure after the key was claimed");
			}
		}

		private static void sleep(long millis) {
			try {
				Thread.sleep(millis);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private static final FaultListener FAULT_LISTENER = new FaultListener();

	@Autowired
	private ConfigurableApplicationContext context;

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	@Qualifier("notificationExecutor")
	private ThreadPoolTaskExecutor notificationExecutor;

	private IntakeTestSupport support;
	private String center;

	@BeforeEach
	void setUp() {
		support = new IntakeTestSupport(jdbcTemplate, notificationExecutor);
		center = support.center();
		context.addApplicationListener(FAULT_LISTENER);
		FaultListener.FAILURES_LEFT.set(0);
	}

	@AfterEach
	void cleanUp() {
		FaultListener.FAILURES_LEFT.set(0);
		support.cleanUp();
	}

	private static String body(String farmerId, String centerId, String volume) {
		return "{\"farmerId\":\"" + farmerId + "\",\"collectionCenterId\":\"" + centerId + "\",\"volumeLiters\":"
				+ volume + ",\"lr\":30,\"fatPercent\":4.0}";
	}

	private MvcResult send(String key, String body, String callerCenter) throws Exception {
		var request = post("/api/v1/intakes").contentType("application/json").content(body)
				.with(authentication(IntakeTestSupport.staffOf(callerCenter)));
		return mockMvc.perform(key == null ? request : request.header("Idempotency-Key", key)).andReturn();
	}

	private static String newKey() {
		return UUID.randomUUID().toString();
	}

	private int keyRows(String key) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM intake_idempotency_key WHERE idempotency_key = ?",
				Integer.class, key);
	}

	private void assertExactlyOneIntake(String farmer) {
		assertThat(support.intakeCount(farmer)).isEqualTo(1);
		assertThat(support.entryCount(farmer)).isEqualTo(1);
		assertThat(support.balance(farmer)).isEqualByComparingTo("1120.60");
		SmsTestSupport.awaitReceipts(jdbcTemplate, farmer, 1);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(SmsTestSupport.receiptCount(jdbcTemplate, farmer)).isEqualTo(1);
		assertThat(fakeSmsGateway.callCount()).isEqualTo(1);
	}

	// Given a registered Farmer with balance 100.00 and an Intake posted with a key
	// When the same key and the same body are posted again, once with the same numbers written differently (10.00)
	// Then the first is 201 and each replay is 200 with the identical record; there is one Intake, one ledger entry,
	//      one balance change (100.00 + 1020.60) and one SMS
	@Test
	void reqNfRely52_givenSameKeyAndSameBody_whenReplayed_then200OriginalAndNothingNew() throws Exception {
		String farmer = support.registeredFarmer(center, "100.00");
		String key = newKey();

		MvcResult first = send(key, body(farmer, center, "10"), center);
		MvcResult replay = send(key, body(farmer, center, "10"), center);
		MvcResult sameValue = send(key.toUpperCase(), body(farmer, center, "10.00"), center);

		assertThat(first.getResponse().getStatus()).isEqualTo(201);
		assertThat(replay.getResponse().getStatus()).isEqualTo(200);
		assertThat(sameValue.getResponse().getStatus()).isEqualTo(200);
		String original = first.getResponse().getContentAsString();
		assertThat(replay.getResponse().getContentAsString()).isEqualTo(original);
		assertThat(sameValue.getResponse().getContentAsString()).isEqualTo(original);
		assertThat((String) JsonPath.read(original, "$.data.intakeId")).isNotBlank();
		assertExactlyOneIntake(farmer);
	}

	// Given an Intake posted with a key
	// When the same key is posted with a different volume, a different Farmer, or a different LR
	// Then each is 409 with the fixed text, and nothing changes
	@Test
	void reqNfRely52_givenSameKeyAndDifferentBody_whenPosted_then409AndNothingNew() throws Exception {
		String farmer = support.registeredFarmer(center, "100.00");
		String other = support.registeredFarmer(center, "0.00");
		String key = newKey();
		assertThat(send(key, body(farmer, center, "10"), center).getResponse().getStatus()).isEqualTo(201);

		for (String changed : List.of(body(farmer, center, "11"), body(other, center, "10"),
				body(farmer, center, "10").replace("\"lr\":30", "\"lr\":31"))) {
			MvcResult result = send(key, changed, center);
			assertThat(result.getResponse().getStatus()).isEqualTo(409);
			assertThat((String) JsonPath.read(result.getResponse().getContentAsString(), "$.error"))
					.isEqualTo(KEY_REUSED);
		}

		assertExactlyOneIntake(farmer);
		assertThat(support.intakeCount(other)).isZero();
	}

	// Given a valid body
	// When the key is missing, or present but malformed
	// Then 400 with "Idempotency-Key header is required" or "Invalid request", and nothing is written or claimed
	@Test
	void reqNfRely52_givenMissingOrMalformedKey_whenPosted_then400AndNothingWritten() throws Exception {
		String farmer = support.registeredFarmer(center, "100.00");

		MvcResult missing = send(null, body(farmer, center, "10"), center);
		assertThat(missing.getResponse().getStatus()).isEqualTo(400);
		assertThat((String) JsonPath.read(missing.getResponse().getContentAsString(), "$.error"))
				.isEqualTo(KEY_REQUIRED);
		for (String bad : List.of("", "key-1", "not-a-uuid-at-all-not-a-uuid-at-all!!")) {
			MvcResult result = send(bad, body(farmer, center, "10"), center);
			assertThat(result.getResponse().getStatus()).as(bad).isEqualTo(400);
			assertThat((String) JsonPath.read(result.getResponse().getContentAsString(), "$.error")).as(bad)
					.isEqualTo("Invalid request");
		}

		assertThat(support.intakeCount(farmer)).isZero();
		assertThat(support.entryCount(farmer)).isZero();
		assertThat(jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM intake_idempotency_key WHERE collection_center_id = ?", Integer.class, center))
				.isZero();
	}

	// Given two Collection Centers that use the same key
	// When each posts its own Intake, then each replays
	// Then both first posts are 201 with different Intakes, each replay is 200 with its own center's record, and
	//      neither center ever sees the other's record
	@Test
	void reqNfRely52_givenSameKeyInTwoCenters_whenPosted_thenIndependentKeys() throws Exception {
		String otherCenter = support.center();
		String farmer = support.registeredFarmer(center, "0.00");
		String otherFarmer = support.registeredFarmer(otherCenter, "0.00");
		String key = newKey();

		MvcResult a = send(key, body(farmer, center, "10"), center);
		MvcResult b = send(key, body(otherFarmer, otherCenter, "10"), otherCenter);
		MvcResult aReplay = send(key, body(farmer, center, "10"), center);
		MvcResult bReplay = send(key, body(otherFarmer, otherCenter, "10"), otherCenter);

		assertThat(a.getResponse().getStatus()).isEqualTo(201);
		assertThat(b.getResponse().getStatus()).isEqualTo(201);
		assertThat(aReplay.getResponse().getStatus()).isEqualTo(200);
		assertThat(bReplay.getResponse().getStatus()).isEqualTo(200);
		assertThat((String) JsonPath.read(a.getResponse().getContentAsString(), "$.data.intakeId"))
				.isNotEqualTo((String) JsonPath.read(b.getResponse().getContentAsString(), "$.data.intakeId"));
		assertThat(aReplay.getResponse().getContentAsString()).isEqualTo(a.getResponse().getContentAsString());
		assertThat(bReplay.getResponse().getContentAsString()).isEqualTo(b.getResponse().getContentAsString());
		assertThat(keyRows(key)).isEqualTo(2);
		assertThat(support.intakeCount(farmer)).isEqualTo(1);
		assertThat(support.intakeCount(otherFarmer)).isEqualTo(1);
	}

	// Given a key whose first requests fail (no consent; then an invalid measurement)
	// When the same key is used for a valid request after the cause is fixed
	// Then the failures left no key behind and the valid request is a normal 201 (a failed request does not consume
	//      the key), and the next request with that key is a replay
	@Test
	void reqNfRely52_givenFailedRequests_whenSameKeyReused_thenKeyWasNotConsumed() throws Exception {
		String farmer = support.farmerWithoutConsent(center);
		String key = newKey();

		assertThat(send(key, body(farmer, center, "10"), center).getResponse().getStatus()).isEqualTo(404);
		assertThat(send(key, body(farmer, center, "0"), center).getResponse().getStatus()).isEqualTo(400);
		assertThat(keyRows(key)).isZero();
		assertThat(support.intakeCount(farmer)).isZero();
		jdbcTemplate.update("UPDATE farmer SET consent_signature_captured = TRUE, consent_timestamp = ? "
				+ "WHERE farmer_id = ?", LocalDateTime.now(), farmer);

		MvcResult created = send(key, body(farmer, center, "10"), center);
		MvcResult replay = send(key, body(farmer, center, "10"), center);

		assertThat(created.getResponse().getStatus()).isEqualTo(201);
		assertThat(replay.getResponse().getStatus()).isEqualTo(200);
		assertThat(keyRows(key)).isEqualTo(1);
		assertThat(support.intakeCount(farmer)).isEqualTo(1);
	}

	// Given a failure AFTER the key was claimed, the Intake inserted and the Ledger increased (a listener throws inside
	//       the transaction)
	// When the request is posted
	// Then 500, and the key, the Intake, the ledger entry and the balance are all rolled back, no SMS is sent, and the
	//      same key then succeeds with a 201
	@Test
	void reqNfRely52_givenFailureAfterClaim_whenPosted_thenKeyIntakeEntryAndBalanceRolledBack() throws Exception {
		String farmer = support.registeredFarmer(center, "100.00");
		String key = newKey();
		FaultListener.delayMillis = 0;
		FaultListener.FAILURES_LEFT.set(1);

		MvcResult failed = send(key, body(farmer, center, "10"), center);

		assertThat(failed.getResponse().getStatus()).isEqualTo(500);
		assertThat(keyRows(key)).isZero();
		assertThat(support.intakeCount(farmer)).isZero();
		assertThat(support.entryCount(farmer)).isZero();
		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(fakeSmsGateway.callCount()).isZero();

		MvcResult retry = send(key, body(farmer, center, "10"), center);

		assertThat(retry.getResponse().getStatus()).isEqualTo(201);
		assertExactlyOneIntake(farmer);
	}

	/** Runs the same request on THREADS threads at once and returns the statuses. */
	private List<MvcResult> parallel(String key, String body) throws Exception {
		CyclicBarrier start = new CyclicBarrier(THREADS);
		ExecutorService pool = Executors.newFixedThreadPool(THREADS);
		try {
			List<Future<MvcResult>> futures = new ArrayList<>();
			for (int i = 0; i < THREADS; i++) {
				futures.add(pool.submit(() -> {
					start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
					return send(key, body, center);
				}));
			}
			List<MvcResult> results = new ArrayList<>();
			for (Future<MvcResult> future : futures) {
				results.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
			}
			return results;
		}
		finally {
			pool.shutdownNow();
		}
	}

	private static long count(List<MvcResult> results, int status) {
		return results.stream().filter(r -> r.getResponse().getStatus() == status).count();
	}

	// Given 12 requests with ONE key and one body, all started together
	// When they run
	// Then exactly one is 201 and eleven are 200 with the same record, and there is exactly 1 Intake, 1 ledger entry,
	//      1 SMS and one balance change; no deadlock, no 500
	@Test
	void reqNfRely52_given12ParallelRequestsWithOneKey_whenRun_thenExactlyOneIntakeEntryAndSms() throws Exception {
		String farmer = support.registeredFarmer(center, "100.00");
		String key = newKey();

		List<MvcResult> results = parallel(key, body(farmer, center, "10"));

		assertThat(count(results, 201)).isEqualTo(1);
		assertThat(count(results, 200)).isEqualTo(THREADS - 1);
		String original = results.stream().filter(r -> r.getResponse().getStatus() == 201).findFirst().orElseThrow()
				.getResponse().getContentAsString();
		assertThat(results).allSatisfy(r -> assertThat(r.getResponse().getContentAsString()).isEqualTo(original));
		assertExactlyOneIntake(farmer);
	}

	// Given 12 requests with one key where the request that wins the claim FAILS after it (rolls back) while the others
	//       are waiting on the key
	// When they run
	// Then nothing hangs; exactly the injected failure is a 500 (it is not retried: it is not a lock failure); the
	//      others end as one 201 and the rest 200, and there is exactly 1 Intake, 1 ledger entry and 1 SMS. A deadlock
	//      among the waiters, if InnoDB reports one, is absorbed by the single whole-attempt retry (ADR-0019 D5)
	@Test
	void reqNfRely52_given12ParallelRequestsAndFailingWinner_whenRun_thenNoHangAndExactlyOneIntake()
			throws Exception {
		String farmer = support.registeredFarmer(center, "100.00");
		String key = newKey();
		FaultListener.delayMillis = 1500;
		FaultListener.FAILURES_LEFT.set(1);

		List<MvcResult> results = parallel(key, body(farmer, center, "10"));

		assertThat(count(results, 500)).as("only the injected failure").isEqualTo(1);
		assertThat(count(results, 201)).isEqualTo(1);
		assertThat(count(results, 200)).isEqualTo(THREADS - 2);
		assertExactlyOneIntake(farmer);
		assertThat(keyRows(key)).isEqualTo(1);
	}
}
