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
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.PiiFixtures;
import lk.lactoledger.notification.TextitProperties;
import lk.lactoledger.notification.SmsTestSupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Async SMS Receipt dispatch after an Intake commits, on a real MySQL 8.4 with the fake gateway (REQ-FUNC-SMS.1, .2,
 * .3, .7, REQ-NF-PERF-1.2, Invariant 3). Not @Transactional: a rolled-back test never fires AFTER_COMMIT listeners.
 * Traceability (SRS Appendix F): TC-BB-SMS-01, -02, -03, -07, TC-WB-SMS-01, -02.
 */
@AutoConfigureMockMvc
class SmsReceiptDispatchIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final int THREADS = 12;
	private static final int TIMEOUT_SECONDS = 60;

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private IntakeService service;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@Autowired
	private ApplicationEventPublisher publisher;
	@Autowired
	private TextitProperties properties;
	@Autowired
	@Qualifier("notificationExecutor")
	private ThreadPoolTaskExecutor notificationExecutor;

	private IntakeTestSupport support;
	private String center;

	@BeforeEach
	void setUp() {
		support = new IntakeTestSupport(jdbcTemplate, notificationExecutor);
		center = support.center();
	}

	@AfterEach
	void cleanUp() {
		fakeSmsGateway.release();
		support.cleanUp();
	}

	private MvcResult postIntake(String farmerId) throws Exception {
		String body = "{\"farmerId\":\"" + farmerId + "\",\"collectionCenterId\":\"" + center
				+ "\",\"volumeLiters\":10,\"lr\":30,\"fatPercent\":4.0}";
		return mockMvc.perform(post("/api/v1/intakes").header("Idempotency-Key", java.util.UUID.randomUUID().toString()).contentType("application/json").content(body)
				.with(authentication(IntakeTestSupport.staffOf(center)))).andReturn();
	}

	private String intakeIdOf(MvcResult result) throws Exception {
		return JsonPath.read(result.getResponse().getContentAsString(), "$.data.intakeId");
	}

	// Given a registered Farmer with balance 100.00
	// When one Intake is posted
	// Then the gateway is called once with the Farmer's number and one sms_receipt row holds the Intake's values and
	//      the balance right after it; and a second delivery of the same event creates no second send and no row
	@Test
	void reqFuncSms1_givenOneIntake_whenPosted_thenOneSendAndOneRow() throws Exception {
		String farmer = support.registeredFarmer(center, "100.00");

		MvcResult result = postIntake(farmer);

		assertThat(result.getResponse().getStatus()).isEqualTo(201);
		SmsTestSupport.awaitReceipts(jdbcTemplate, farmer, 1);
		String intakeId = intakeIdOf(result);
		assertThat(fakeSmsGateway.calls()).hasSize(1);
		assertThat(fakeSmsGateway.calls().get(0).mobileNumber()).isEqualTo(support.mobileOf(farmer));
		assertThat(fakeSmsGateway.calls().get(0).message()).startsWith("LactoLedger: Milk received 10.00L, LR 30.00")
				.contains("Balance Rs 1120.60");
		Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM sms_receipt WHERE intake_id = ?", intakeId);
		// ADR-0015 D1: the receipt keeps an encrypted copy of the number, bound to the Farmer id.
		assertThat((String) row.get("farmer_mobile_number")).startsWith("v1:").doesNotContain(support.mobileOf(farmer));
		assertThat(PiiFixtures.reveal(farmer, (String) row.get("farmer_mobile_number")))
				.isEqualTo(support.mobileOf(farmer));
		assertThat((BigDecimal) row.get("volume_liters")).isEqualByComparingTo("10.00");
		assertThat((BigDecimal) row.get("lr_clr")).isEqualByComparingTo("30.00");
		assertThat((BigDecimal) row.get("fat_percent")).isEqualByComparingTo("4.00");
		assertThat((BigDecimal) row.get("snf_percent")).isEqualByComparingTo("9.10");
		assertThat((BigDecimal) row.get("accumulated_ledger_balance")).isEqualByComparingTo("1120.60");
		assertThat((LocalDateTime) row.get("delivery_timestamp")).isBetween(
				LocalDateTime.now(ZoneOffset.UTC).minusMinutes(2), LocalDateTime.now(ZoneOffset.UTC).plusMinutes(2));

		MilkIntakeRecordedEvent again = new MilkIntakeRecordedEvent(intakeId, farmer, support.mobileOf(farmer),
				new BigDecimal("10.00"), new BigDecimal("30.00"), new BigDecimal("4.00"), new BigDecimal("9.10"),
				new BigDecimal("1120.60"), Instant.now());
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> publisher.publishEvent(again));
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(fakeSmsGateway.callCount()).isEqualTo(1);
		assertThat(SmsTestSupport.receiptCount(jdbcTemplate, farmer)).isEqualTo(1);
	}

	// Given a FEATURE_PHONE Farmer and a SMARTPHONE Farmer, neither with Farmer Portal access
	// When each has an Intake
	// Then both get a dispatch
	@Test
	void reqFuncSms2_givenFeatureAndSmartphoneFarmers_whenIntakesPosted_thenBothDispatched() throws Exception {
		String feature = support.registeredFarmer(center, "0.00");
		String smart = support.registeredFarmer(center, "0.00");
		jdbcTemplate.update("UPDATE farmer SET phone_type = 'SMARTPHONE' WHERE farmer_id = ?", smart);

		postIntake(feature);
		postIntake(smart);

		SmsTestSupport.awaitReceipts(jdbcTemplate, feature, 1);
		SmsTestSupport.awaitReceipts(jdbcTemplate, smart, 1);
		assertThat(fakeSmsGateway.calls()).extracting(c -> c.mobileNumber())
				.containsExactlyInAnyOrder(support.mobileOf(feature), support.mobileOf(smart));
	}

	// Given a fake gateway that blocks on a latch
	// When an Intake is posted
	// Then 201 comes back while the gateway call has not completed, and the row appears only after release
	@Test
	void reqFuncSms3_givenBlockedGateway_whenPosted_thenResponseBeforeGatewayCompletes() throws Exception {
		String farmer = support.registeredFarmer(center, "0.00");
		fakeSmsGateway.block();

		MvcResult result = postIntake(farmer);

		assertThat(result.getResponse().getStatus()).isEqualTo(201);
		assertThat(fakeSmsGateway.awaitEntered()).isTrue();
		assertThat(SmsTestSupport.receiptCount(jdbcTemplate, farmer)).isZero();
		fakeSmsGateway.release();
		SmsTestSupport.awaitReceipts(jdbcTemplate, farmer, 1);
	}

	// Given a gateway that returns a failure, and then one that throws
	// When Intakes are posted
	// Then each POST is 201, the Intake exists, the Ledger rose by the payout, a row exists, and the executor still
	//      dispatches the next Intake (REQ-FUNC-SMS.7)
	@Test
	void reqFuncSms7_givenFailureThenException_whenPosted_thenIntakeAndLedgerKeptAndNextDispatched() throws Exception {
		String farmer = support.registeredFarmer(center, "100.00");

		fakeSmsGateway.fail();
		MvcResult first = postIntake(farmer);
		SmsTestSupport.awaitReceipts(jdbcTemplate, farmer, 1);
		LocalDateTime delivered = jdbcTemplate.queryForObject("SELECT delivery_timestamp FROM sms_receipt "
				+ "WHERE intake_id = ?", LocalDateTime.class, intakeIdOf(first));
		fakeSmsGateway.throwing();
		MvcResult second = postIntake(farmer);
		SmsTestSupport.awaitReceipts(jdbcTemplate, farmer, 2);
		fakeSmsGateway.succeed();
		MvcResult third = postIntake(farmer);
		SmsTestSupport.awaitReceipts(jdbcTemplate, farmer, 3);

		assertThat(List.of(first, second, third)).allSatisfy(r -> assertThat(r.getResponse().getStatus()).isEqualTo(201));
		assertThat(delivered).isNotNull();
		assertThat(support.intakeCount(farmer)).isEqualTo(3);
		assertThat(support.balance(farmer)).isEqualByComparingTo("3161.80");
		assertThat(fakeSmsGateway.callCount()).isEqualTo(3);
	}

	// Given an outer transaction that rolls back after the service returns
	// When the executor has settled
	// Then no gateway call and no row exist
	@Test
	void reqFuncSms1_givenRolledBackIntake_whenSettled_thenNoSendAndNoRow() {
		String farmer = support.registeredFarmer(center, "20.00");
		IntakeTestSupport.actAsStaff(center);

		assertThatThrownBy(() -> new TransactionTemplate(transactionManager).execute(status -> {
			service.record(new CenterScope(center), IdempotencyKey.parse(java.util.UUID.randomUUID().toString()), new IntakeRequest(farmer, center, new BigDecimal("10"),
					new BigDecimal("30"), new BigDecimal("4.0")));
			throw new IllegalStateException("simulated failure after the service returned");
		})).isInstanceOf(IllegalStateException.class);

		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(fakeSmsGateway.callCount()).isZero();
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sms_receipt", Integer.class)).isZero();
	}

	// Given the configured timeouts
	// When connect and read are added
	// Then one attempt is bounded by 5 seconds (REQ-NF-PERF-1.1, TC-PERF-01). This bounds one attempt only; real
	//      latency needs a measurement against the real gateway (TBD-15)
	@Test
	void reqNfPerf11_givenConfiguredTimeouts_whenAdded_thenOneAttemptWithinFiveSeconds() {
		assertThat(properties.connectTimeoutMillis() + properties.readTimeoutMillis()).isLessThanOrEqualTo(5000);
	}

	// Given 12 parallel Intakes for one Farmer
	// When they all start together
	// Then there are exactly 12 gateway calls and 12 rows
	@Test
	void reqFuncSms1_givenParallelIntakes_whenRecorded_thenOneSendAndOneRowEach() throws Exception {
		String farmer = support.registeredFarmer(center, "100.00");
		CyclicBarrier start = new CyclicBarrier(THREADS);
		ExecutorService pool = Executors.newFixedThreadPool(THREADS);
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
				future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
			}
		}
		finally {
			pool.shutdownNow();
		}

		SmsTestSupport.awaitReceipts(jdbcTemplate, farmer, THREADS);
		assertThat(fakeSmsGateway.callCount()).isEqualTo(THREADS);
	}
}
