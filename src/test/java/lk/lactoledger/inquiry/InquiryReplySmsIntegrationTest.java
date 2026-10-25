package lk.lactoledger.inquiry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.disbursement.DisbursementTestSupport;
import lk.lactoledger.notification.SmsTestSupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The reply to the SMS, end to end on a real MySQL 8.4 with the fake gateway (REQ-FUNC-SMS.4, .5, .6, .7; REQ-FUNC-PORTAL.8)
 * and the same-Inquiry race (ADR-0014 D16). Tokens come from the REAL login endpoints. NOT @Transactional: the AFTER_COMMIT
 * listener only fires on a real commit, so the class deletes what it created. All values are fake.
 * Traceability (SRS Appendix F): TC-BB-PORTAL-08, TC-BB-SMS-04, TC-BB-SMS-06, TC-BB-SMS-07, TC-WB-PORTAL-02.
 */
@AutoConfigureMockMvc
@Import(InquiryReplySmsIntegrationTest.EventCounterConfig.class)
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class InquiryReplySmsIntegrationTest extends AbstractMySqlIntegrationTest {

	/** Counts every InquiryReplySubmittedEvent published in the context (a plain synchronous listener). */
	static class ReplyEventCounter {
		private final ConcurrentLinkedQueue<InquiryReplySubmittedEvent> seen = new ConcurrentLinkedQueue<>();

		@EventListener
		void on(InquiryReplySubmittedEvent event) {
			seen.add(event);
		}

		int count() {
			return seen.size();
		}

		void reset() {
			seen.clear();
		}
	}

	@TestConfiguration
	static class EventCounterConfig {
		@Bean
		ReplyEventCounter replyEventCounter() {
			return new ReplyEventCounter();
		}
	}

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String JSON = "application/json";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private ReplyEventCounter counter;
	@Autowired
	private InquiryService service;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@Autowired
	@Qualifier("notificationExecutor")
	private ThreadPoolTaskExecutor notificationExecutor;

	private final List<String> centers = new ArrayList<>();
	private final List<String> farmers = new ArrayList<>();
	private String centerX;
	private String centerY;
	private String adminX1;
	private String adminX2;
	private String adminXId1;
	private String adminXId2;
	private String adminY;
	private String featureFarmer;
	private String smartFarmer;
	private String featureMobile;
	private String smartMobile;

	@BeforeEach
	void seed() {
		counter.reset();
		DbFixtures db = new DbFixtures(jdbcTemplate);
		String hash = encoder.encode(PASSWORD);
		centerX = db.center();
		centerY = db.center();
		centers.addAll(List.of(centerX, centerY));
		adminX1 = unique("ax1-");
		adminX2 = unique("ax2-");
		adminY = unique("ay-");
		adminXId1 = db.staffWithLogin(centerX, adminX1, "ADMIN", hash);
		adminXId2 = db.staffWithLogin(centerX, adminX2, "ADMIN", hash);
		db.staffWithLogin(centerY, adminY, "ADMIN", hash);
		featureMobile = mobile();
		smartMobile = mobile();
		featureFarmer = db.farmerWithPortal(centerX, featureMobile, "FEATURE_PHONE", null);
		smartFarmer = db.farmerWithPortal(centerX, smartMobile, "SMARTPHONE", hash);
		farmers.addAll(List.of(featureFarmer, smartFarmer));
	}

	@AfterEach
	void cleanUp() {
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		fakeSmsGateway.release();
		DisbursementTestSupport.clearSecurity();
		farmers.forEach(f -> {
			jdbcTemplate.update("DELETE FROM inquiry WHERE farmer_id = ?", f);
			jdbcTemplate.update("DELETE FROM farmer_portal_session WHERE farmer_id = ?", f);
			jdbcTemplate.update("DELETE FROM farmer WHERE farmer_id = ?", f);
		});
		centers.forEach(c -> {
			jdbcTemplate.update("DELETE FROM collection_center_staff WHERE collection_center_id = ?", c);
			jdbcTemplate.update("DELETE FROM collection_center WHERE collection_center_id = ?", c);
		});
	}

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private static String mobile() {
		return "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
	}

	private String inquiryOf(String farmer, String center) {
		String id = new DbFixtures(jdbcTemplate).inquiry(farmer, center);
		jdbcTemplate.update("UPDATE inquiry SET inquiry_text = ? WHERE inquiry_id = ?", "SmsInquiry-" + id, id);
		return id;
	}

	private String adminToken(String username) throws Exception {
		String json = "{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}";
		String body = mockMvc.perform(post("/api/v1/auth/staff/login").contentType(JSON).content(json))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private int reply(String token, String inquiryId, String text, int expected) throws Exception {
		return mockMvc.perform(put("/api/v1/inquiries/" + inquiryId + "/reply").header("Authorization", "Bearer " + token)
				.contentType(JSON).content("{\"replyText\":\"" + text + "\"}")).andExpect(status().is(expected))
				.andReturn().getResponse().getStatus();
	}

	private String replyTextOf(String inquiryId) {
		return jdbcTemplate.queryForObject("SELECT reply_text FROM inquiry WHERE inquiry_id = ?", String.class,
				inquiryId);
	}

	// Given a FEATURE_PHONE Farmer and a SMARTPHONE Farmer, each with an Inquiry
	// When X's Admin replies to each
	// Then each reply is persisted, exactly one event per reply is published, and the gateway receives exactly one SMS
	//      per Farmer, to that Farmer's mobile number, holding the reply text
	@Test
	void reqFuncSms4_reqFuncPortal8_givenAnyPhoneType_whenAdminReplies_thenPersistedOneEventAndOneSmsEach()
			throws Exception {
		String forFeature = inquiryOf(featureFarmer, centerX);
		String forSmart = inquiryOf(smartFarmer, centerX);
		String admin = adminToken(adminX1);

		reply(admin, forFeature, "Payment is on Friday", 200);
		reply(admin, forSmart, "Sample passed", 200);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);

		assertThat(replyTextOf(forFeature)).isEqualTo("Payment is on Friday");
		assertThat(replyTextOf(forSmart)).isEqualTo("Sample passed");
		assertThat(counter.count()).isEqualTo(2);
		assertThat(fakeSmsGateway.calls()).hasSize(2);
		assertThat(fakeSmsGateway.calls()).anySatisfy(c -> {
			assertThat(c.mobileNumber()).isEqualTo(featureMobile);
			assertThat(c.message()).isEqualTo("LactoLedger: Payment is on Friday");
		});
		assertThat(fakeSmsGateway.calls()).anySatisfy(c -> assertThat(c.mobileNumber()).isEqualTo(smartMobile));
	}

	// Given a gateway blocked on a latch
	// When the Admin replies
	// Then the 200 returns and the reply is stored while the gateway call has not completed (SMS.6); after release the
	//      one SMS completes
	@Test
	void reqFuncSms6_givenBlockedGateway_whenAdminReplies_thenResponseDoesNotWaitForSms() throws Exception {
		String inquiry = inquiryOf(smartFarmer, centerX);
		String admin = adminToken(adminX1);
		fakeSmsGateway.block();

		reply(admin, inquiry, "Hello", 200);

		assertThat(fakeSmsGateway.awaitEntered()).isTrue();
		assertThat(replyTextOf(inquiry)).isEqualTo("Hello");
		assertThat(notificationExecutor.getThreadPoolExecutor().getCompletedTaskCount())
				.isLessThan(notificationExecutor.getThreadPoolExecutor().getTaskCount());
		fakeSmsGateway.release();
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(fakeSmsGateway.callCount()).isEqualTo(1);
	}

	// Given a gateway that fails and then one that throws
	// When the Admin replies to two Inquiries
	// Then both replies are 200 and persisted (REQ-FUNC-SMS.7), and a later reply is sent normally
	@Test
	void reqFuncSms7_givenFailingGateway_whenAdminReplies_thenStill200AndPersisted() throws Exception {
		String first = inquiryOf(smartFarmer, centerX);
		String second = inquiryOf(smartFarmer, centerX);
		String third = inquiryOf(smartFarmer, centerX);
		String admin = adminToken(adminX1);

		fakeSmsGateway.fail();
		reply(admin, first, "one", 200);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		fakeSmsGateway.throwing();
		reply(admin, second, "two", 200);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		fakeSmsGateway.succeed();
		reply(admin, third, "three", 200);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);

		assertThat(replyTextOf(first)).isEqualTo("one");
		assertThat(replyTextOf(second)).isEqualTo("two");
		assertThat(replyTextOf(third)).isEqualTo("three");
		assertThat(fakeSmsGateway.callCount()).isEqualTo(3);
	}

	// Given an Inquiry of X, Y's Admin, an unknown id, and a second reply by X's Admin
	// When each replies
	// Then 404, 404 and 409: no event and no SMS beyond the one successful reply
	@Test
	void reqFuncSms4_givenNotFoundAndConflict_whenReply_thenNoEventAndNoSms() throws Exception {
		String inquiry = inquiryOf(smartFarmer, centerX);

		reply(adminToken(adminY), inquiry, "cross-center", 404);
		reply(adminToken(adminY), UUID.randomUUID().toString(), "missing", 404);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(counter.count()).isZero();
		assertThat(fakeSmsGateway.callCount()).isZero();
		assertThat(replyTextOf(inquiry)).isNull();

		String admin = adminToken(adminX1);
		reply(admin, inquiry, "the reply", 200);
		reply(admin, inquiry, "another reply", 409);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);

		assertThat(counter.count()).isEqualTo(1);
		assertThat(fakeSmsGateway.callCount()).isEqualTo(1);
		assertThat(replyTextOf(inquiry)).isEqualTo("the reply");
	}

	// Given a reply made inside an outer transaction that then fails
	// When the transaction rolls back
	// Then the reply is not stored, and neither an SMS nor (after the rollback) any lasting effect remains
	@Test
	void reqFuncSms6_givenRolledBackReply_whenSettled_thenNotStoredAndNoSms() {
		String inquiry = inquiryOf(smartFarmer, centerX);
		DisbursementTestSupport.actAsAdmin(adminXId1, centerX);

		assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			service.reply(new CenterScope(centerX), inquiry, "never sent");
			throw new IllegalStateException("simulated failure after the reply");
		})).isInstanceOf(IllegalStateException.class);

		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(replyTextOf(inquiry)).isNull();
		assertThat(fakeSmsGateway.callCount()).isZero();
	}

	// Given replies, a 404 and a 409 with distinctive reply text
	// When the captured log is inspected (including the async listener)
	// Then no reply text, Inquiry text or mobile number appears
	@Test
	void reqNfSec33_givenReplyFlows_whenInspectingLog_thenNothingSensitive(CapturedOutput output) throws Exception {
		String inquiry = inquiryOf(smartFarmer, centerX);
		String admin = adminToken(adminX1);
		fakeSmsGateway.fail();

		reply(admin, inquiry, "SecretReplyText-55cd", 200);
		reply(admin, inquiry, "SecretReplyText-55cd", 409);
		reply(adminToken(adminY), inquiry, "SecretReplyText-55cd", 404);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);

		assertThat(output.getAll()).doesNotContain("SecretReplyText-55cd", "SmsInquiry-", smartMobile, featureMobile,
				PASSWORD, admin, "Bearer");
	}

	// Given one OPEN Inquiry and two Admins of the same center holding a barrier
	// When both reply at the same moment, over several rounds
	// Then exactly one gets 200 and one gets 409, the stored reply is the winner's, and exactly one event and one SMS
	//      result per round
	@Test
	void reqFuncPortal8_tcWbPortal02_givenTwoAdminsRacing_whenBothReply_thenExactlyOneWinsAndOneEvent()
			throws Exception {
		for (int round = 0; round < 4; round++) {
			String inquiry = inquiryOf(smartFarmer, centerX);
			counter.reset();
			fakeSmsGateway.reset();
			CyclicBarrier start = new CyclicBarrier(2);
			ExecutorService pool = Executors.newFixedThreadPool(2);
			try {
				List<Future<Object>> futures = new ArrayList<>();
				futures.add(pool.submit(() -> raceReply(start, adminXId1, inquiry, "reply-from-one")));
				futures.add(pool.submit(() -> raceReply(start, adminXId2, inquiry, "reply-from-two")));
				List<Object> results = new ArrayList<>();
				for (Future<Object> future : futures) {
					try {
						results.add(future.get(60, TimeUnit.SECONDS));
					}
					catch (ExecutionException e) {
						results.add(e.getCause());
					}
				}
				assertThat(results.stream().filter(InquiryRow.class::isInstance)).as("round " + round).hasSize(1);
				assertThat(results.stream().filter(InquiryAlreadyRepliedException.class::isInstance)).hasSize(1);
				InquiryRow winner = (InquiryRow) results.stream().filter(InquiryRow.class::isInstance).findFirst()
						.orElseThrow();
				assertThat(replyTextOf(inquiry)).isEqualTo(winner.replyText());
				SmsTestSupport.awaitExecutorIdle(notificationExecutor);
				assertThat(counter.count()).isEqualTo(1);
				assertThat(fakeSmsGateway.callCount()).isEqualTo(1);
			}
			finally {
				pool.shutdownNow();
			}
		}
	}

	/** Own security context per thread, as in the other concurrency tests; returns the row or the exception. */
	private Object raceReply(CyclicBarrier start, String staffId, String inquiry, String text) throws Exception {
		DisbursementTestSupport.actAsAdmin(staffId, centerX);
		try {
			start.await(60, TimeUnit.SECONDS);
			return service.reply(new CenterScope(centerX), inquiry, text);
		}
		catch (RuntimeException failed) {
			return failed;
		}
		finally {
			DisbursementTestSupport.clearSecurity();
		}
	}
}
