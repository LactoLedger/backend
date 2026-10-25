package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.inquiry.InquiryReplySubmittedEvent;
import lk.lactoledger.intake.IntakeTestSupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Async Inquiry-reply SMS after the reply commits, on a real MySQL 8.4 with the fake gateway (REQ-FUNC-SMS.4, .6, .7).
 * {@code InquiryService} is the real publisher of the event; {@link #reply} is a test-only helper that sets the reply
 * columns and publishes the event in one transaction, so the dispatch can be tested without the HTTP layer.
 * {@code InquiryReplySmsIntegrationTest} covers the real reply path. Not @Transactional: a rolled-back test never fires
 * AFTER_COMMIT listeners.
 * Traceability (SRS Appendix F): TC-BB-SMS-04, TC-BB-SMS-06, TC-BB-SMS-07.
 */
class InquiryReplyDispatchIntegrationTest extends AbstractMySqlIntegrationTest {

	@Autowired
	private PlatformTransactionManager transactionManager;
	@Autowired
	private ApplicationEventPublisher publisher;
	@Autowired
	@Qualifier("notificationExecutor")
	private ThreadPoolTaskExecutor notificationExecutor;

	private IntakeTestSupport support;
	private DbFixtures fixtures;
	private String center;

	@BeforeEach
	void setUp() {
		support = new IntakeTestSupport(jdbcTemplate, notificationExecutor);
		fixtures = new DbFixtures(jdbcTemplate);
		center = support.center();
	}

	@AfterEach
	void cleanUp() {
		fakeSmsGateway.release();
		support.cleanUp();
	}

	private String inquiryOf(String farmer) {
		return fixtures.inquiry(farmer, center);
	}

	/** Test helper in place of {@code InquiryService.reply}: persist the reply and publish the event in ONE transaction. */
	private void reply(String inquiryId, String farmer, String text, boolean rollback) {
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			jdbcTemplate.update("UPDATE inquiry SET reply_text = ?, reply_timestamp = ? WHERE inquiry_id = ?", text,
					LocalDateTime.now(), inquiryId);
			publisher.publishEvent(new InquiryReplySubmittedEvent(inquiryId, farmer, support.mobileOf(farmer), text));
			if (rollback) {
				throw new IllegalStateException("simulated failure in the reply transaction");
			}
		});
	}

	private String replyTextOf(String inquiryId) {
		return jdbcTemplate.queryForObject("SELECT reply_text FROM inquiry WHERE inquiry_id = ?", String.class,
				inquiryId);
	}

	private int receipts() {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sms_receipt", Integer.class);
	}

	// Given a FEATURE_PHONE Farmer and a SMARTPHONE Farmer, each with an Inquiry
	// When a reply is persisted and published in one committed transaction
	// Then the reply columns are persisted, the gateway gets exactly one message per Farmer holding the reply text, and
	//      no sms_receipt row is added
	@Test
	void reqFuncSms4_givenRepliesToAnyPhoneType_whenCommitted_thenPersistedAndSentWithoutReceiptRow() {
		String feature = support.registeredFarmer(center, "0.00");
		String smart = support.registeredFarmer(center, "0.00");
		jdbcTemplate.update("UPDATE farmer SET phone_type = 'SMARTPHONE' WHERE farmer_id = ?", smart);
		String inquiryA = inquiryOf(feature);
		String inquiryB = inquiryOf(smart);
		int receiptsBefore = receipts();

		reply(inquiryA, feature, "Your payment is on Friday", false);
		reply(inquiryB, smart, "Your sample passed", false);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);

		assertThat(replyTextOf(inquiryA)).isEqualTo("Your payment is on Friday");
		assertThat(jdbcTemplate.queryForObject("SELECT reply_timestamp FROM inquiry WHERE inquiry_id = ?",
				LocalDateTime.class, inquiryB)).isNotNull();
		assertThat(fakeSmsGateway.calls()).hasSize(2);
		assertThat(fakeSmsGateway.calls()).anySatisfy(c -> {
			assertThat(c.mobileNumber()).isEqualTo(support.mobileOf(feature));
			assertThat(c.message()).isEqualTo("LactoLedger: Your payment is on Friday");
		});
		assertThat(fakeSmsGateway.calls()).anySatisfy(c -> assertThat(c.mobileNumber())
				.isEqualTo(support.mobileOf(smart)));
		assertThat(receipts()).isEqualTo(receiptsBefore);
	}

	// Given a gateway blocked on a latch
	// When the reply transaction commits
	// Then it returns while the gateway call has not completed; after release the call completes
	@Test
	void reqFuncSms6_givenBlockedGateway_whenReplyCommits_thenCommitReturnsBeforeGatewayCompletes() throws Exception {
		String farmer = support.registeredFarmer(center, "0.00");
		String inquiry = inquiryOf(farmer);
		fakeSmsGateway.block();

		reply(inquiry, farmer, "Hello", false);

		assertThat(fakeSmsGateway.awaitEntered()).isTrue();
		assertThat(replyTextOf(inquiry)).isEqualTo("Hello");
		assertThat(notificationExecutor.getThreadPoolExecutor().getCompletedTaskCount())
				.isLessThan(notificationExecutor.getThreadPoolExecutor().getTaskCount());
		fakeSmsGateway.release();
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(fakeSmsGateway.callCount()).isEqualTo(1);
	}

	// Given a gateway that returns a failure, and then one that throws
	// When replies are committed
	// Then each transaction commits, the reply columns stay, nothing reaches the publisher, and the next reply is sent
	@Test
	void reqFuncSms7_givenFailureThenException_whenReplyCommits_thenReplyKeptAndNextDispatched() {
		String farmer = support.registeredFarmer(center, "0.00");
		String first = inquiryOf(farmer);
		String second = inquiryOf(farmer);
		String third = inquiryOf(farmer);

		fakeSmsGateway.fail();
		reply(first, farmer, "one", false);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		fakeSmsGateway.throwing();
		reply(second, farmer, "two", false);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		fakeSmsGateway.succeed();
		reply(third, farmer, "three", false);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);

		assertThat(replyTextOf(first)).isEqualTo("one");
		assertThat(replyTextOf(second)).isEqualTo("two");
		assertThat(replyTextOf(third)).isEqualTo("three");
		assertThat(fakeSmsGateway.callCount()).isEqualTo(3);
	}

	// Given a reply transaction that rolls back after publishing
	// When the executor has settled
	// Then no gateway call happens and the reply is not stored
	@Test
	void reqFuncSms6_givenRolledBackReply_whenSettled_thenNoGatewayCall() {
		String farmer = support.registeredFarmer(center, "0.00");
		String inquiry = inquiryOf(farmer);

		assertThatThrownBy(() -> reply(inquiry, farmer, "never sent", true)).isInstanceOf(IllegalStateException.class);

		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(fakeSmsGateway.callCount()).isZero();
		assertThat(replyTextOf(inquiry)).isNull();
	}
}
