package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import lk.lactoledger.intake.MilkIntakeRecordedEvent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;

/** The listener's behaviour with mocks (REQ-FUNC-SMS.1, .2, .7; Invariant 3). Traceability: TC-WB-SMS-01. */
class NotificationServiceTest {

	private static final String NUMBER = "0771234567";
	private static final MilkIntakeRecordedEvent EVENT = new MilkIntakeRecordedEvent("intake-1", "farmer-1", NUMBER,
			new BigDecimal("10.00"), new BigDecimal("30.00"), new BigDecimal("4.00"), new BigDecimal("9.10"),
			new BigDecimal("1120.60"), Instant.parse("2026-10-24T00:00:00Z"));

	private final SmsDispatchPolicy policy = mock(SmsDispatchPolicy.class);
	private final SmsReceiptRepository repository = mock(SmsReceiptRepository.class);
	private final NotificationService service = new NotificationService(policy, repository);
	private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
	private final Logger logger = (Logger) LoggerFactory.getLogger(NotificationService.class);

	@BeforeEach
	void attachAppender() {
		logs.start();
		logger.addAppender(logs);
	}

	@AfterEach
	void detachAppender() {
		logger.detachAppender(logs);
	}

	private List<String> messages() {
		return logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
	}

	// Given a successful dispatch
	// When the event arrives
	// Then the dispatch happens first, then the insert, with the event's values (balance from the event)
	@Test
	void reqFuncSms1_givenSuccess_whenEventArrives_thenDispatchThenInsertWithEventValues() {
		when(policy.dispatch(anyString(), anyString())).thenReturn(SmsDispatchResult.success());

		service.onMilkIntakeRecorded(EVENT);

		InOrder order = inOrder(repository, policy);
		order.verify(repository).existsForIntake("intake-1");
		order.verify(policy).dispatch(NUMBER, SmsReceiptMessageFormatter.format(EVENT));
		ArgumentCaptor<SmsReceiptRow> row = ArgumentCaptor.forClass(SmsReceiptRow.class);
		order.verify(repository).insert(row.capture());
		assertThat(row.getValue()).isEqualTo(new SmsReceiptRow("intake-1", NUMBER, EVENT.volumeLiters(), EVENT.lr(),
				EVENT.fatPercent(), EVENT.snf(), EVENT.accumulatedBalance()));
		assertThat(messages()).isEmpty();
	}

	// Given a failed dispatch result
	// When the event arrives
	// Then the row is still inserted and one fixed warning is logged
	@Test
	void reqFuncSms7_givenFailureResult_whenEventArrives_thenRowStillInsertedAndFixedWarning() {
		when(policy.dispatch(anyString(), anyString())).thenReturn(SmsDispatchResult.failure(NUMBER));

		service.onMilkIntakeRecorded(EVENT);

		verify(repository).insert(any(SmsReceiptRow.class));
		assertThat(messages()).containsExactly("SMS receipt dispatch failed, intakeId=intake-1");
	}

	// Given a policy that throws
	// When the event arrives
	// Then nothing propagates, the row is still inserted and no log line holds the number or the message
	@Test
	void reqFuncSms7_givenPolicyThrows_whenEventArrives_thenNoExceptionRowInsertedAndFixedLogOnly() {
		when(policy.dispatch(anyString(), anyString())).thenThrow(new IllegalStateException("secret " + NUMBER));

		service.onMilkIntakeRecorded(EVENT);

		verify(repository).insert(any(SmsReceiptRow.class));
		assertThat(messages()).containsExactly("SMS receipt dispatch failed, intakeId=intake-1");
		assertThat(logs.list).allSatisfy(e -> assertThat(e.getThrowableProxy()).isNull());
	}

	// Given a repository insert that throws
	// When the event arrives
	// Then nothing propagates and one fixed warning is logged
	@Test
	void reqFuncSms7_givenInsertThrows_whenEventArrives_thenNoExceptionAndFixedWarning() {
		when(policy.dispatch(anyString(), anyString())).thenReturn(SmsDispatchResult.success());
		when(repository.insert(any(SmsReceiptRow.class))).thenThrow(new IllegalStateException(NUMBER));

		service.onMilkIntakeRecorded(EVENT);

		assertThat(messages()).containsExactly("SMS receipt handling failed, intakeId=intake-1");
	}

	// Given a receipt that already exists for the Intake
	// When the event arrives again
	// Then nothing is dispatched and nothing is inserted (Invariant 3)
	@Test
	void reqFuncSms1_givenExistingReceipt_whenEventRedelivered_thenNoDispatchNoInsert() {
		when(repository.existsForIntake("intake-1")).thenReturn(true);

		service.onMilkIntakeRecorded(EVENT);

		verifyNoInteractions(policy);
		verify(repository, never()).insert(any(SmsReceiptRow.class));
	}

	// Given the service constructor
	// When its parameter types are read
	// Then only the dispatch policy and the receipt repository appear: no phone type, Farmer or Ledger dependency
	@Test
	void reqFuncSms2_givenConstructor_whenParametersRead_thenOnlyPolicyAndRepository() {
		assertThat(NotificationService.class.getConstructors()[0].getParameterTypes())
				.containsExactly(SmsDispatchPolicy.class, SmsReceiptRepository.class);
	}
}
