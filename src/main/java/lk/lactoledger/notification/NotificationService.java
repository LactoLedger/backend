package lk.lactoledger.notification;

import lk.lactoledger.inquiry.InquiryReplySubmittedEvent;
import lk.lactoledger.intake.MilkIntakeRecordedEvent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends one SMS Receipt per committed Milk Intake Record and stores one sms_receipt row (REQ-FUNC-SMS.1, .2, .3, .7,
 * Invariant 3, BR-04, ADR-0007 I3). Also sends Inquiry replies (REQ-FUNC-SMS.4, .6), with no row.
 * <p>
 * Runs after commit on the notification executor, so a gateway problem never touches the committed Intake or Ledger.
 * Every Farmer gets a receipt: there is no phone-type check (REQ-FUNC-SMS.2). The balance comes from the event, never
 * from a Ledger read: this module does not touch the Ledger. The listeners never throw. Logs only fixed words and the
 * opaque intake id or inquiry id (ASSUMPTIONS A6 and A2, ADR-0007 I8). There is no retry here (TBD-09, see
 * {@link SmsDispatchPolicy}).
 */
@Service
public class NotificationService {

	private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

	private final SmsDispatchPolicy policy;
	private final SmsReceiptRepository repository;

	public NotificationService(SmsDispatchPolicy policy, SmsReceiptRepository repository) {
		this.policy = policy;
		this.repository = repository;
	}

	// Package-private: ADR-0005 G4 applies to public service methods only. Called by the event bus, never by a caller.
	@Async("notificationExecutor")
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	void onMilkIntakeRecorded(MilkIntakeRecordedEvent event) {
		try {
			sendAndRecord(event);
		}
		catch (RuntimeException e) {
			log.warn("SMS receipt handling failed, intakeId={}", event.intakeId());
		}
	}

	private void sendAndRecord(MilkIntakeRecordedEvent event) {
		// A cheap guard against a re-delivered event. It does not close a concurrent-duplicate race, which cannot
		// happen because IntakeService publishes the event once; idx_sms_receipt_intake is the backstop.
		if (repository.existsForIntake(event.intakeId())) {
			return;
		}
		SmsDispatchResult result = dispatch(event.mobileNumber(), SmsReceiptMessageFormatter.format(event));
		if (!result.isSuccess()) {
			log.warn("SMS receipt dispatch failed, intakeId={}", event.intakeId());
		}
		repository.insert(toRow(event));
	}

	/**
	 * Sends an Inquiry reply to the Farmer (REQ-FUNC-SMS.4, .6, .7). The reply is already persisted on the Inquiry row
	 * by {@code InquiryService}, so there is no repository and no sms_receipt row. No phone-type check. Logs only
	 * fixed words and the opaque inquiry id (ASSUMPTION A2).
	 */
	@Async("notificationExecutor")
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	void onInquiryReplySubmitted(InquiryReplySubmittedEvent event) {
		try {
			sendReply(event);
		}
		catch (RuntimeException e) {
			log.warn("Inquiry reply SMS handling failed, inquiryId={}", event.inquiryId());
		}
	}

	private void sendReply(InquiryReplySubmittedEvent event) {
		if (!canSend(event)) {
			log.warn("Inquiry reply SMS skipped, nothing to send, inquiryId={}", event.inquiryId());
			return;
		}
		SmsDispatchResult result = dispatch(event.mobileNumber(), InquiryReplyMessageFormatter.format(event.replyText()));
		if (!result.isSuccess()) {
			log.warn("Inquiry reply SMS dispatch failed, inquiryId={}", event.inquiryId());
		}
	}

	private static boolean canSend(InquiryReplySubmittedEvent event) {
		return hasText(event.mobileNumber()) && hasText(event.replyText());
	}

	private static boolean hasText(String value) {
		return value != null && !value.isBlank();
	}

	/** A throwing policy is a failed attempt, never an exception (REQ-FUNC-SMS.7). */
	private SmsDispatchResult dispatch(String mobileNumber, String message) {
		try {
			return policy.dispatch(mobileNumber, message);
		}
		catch (RuntimeException e) {
			return SmsDispatchResult.failure("dispatch error");
		}
	}

	private static SmsReceiptRow toRow(MilkIntakeRecordedEvent event) {
		return new SmsReceiptRow(event.intakeId(), event.farmerId(), event.mobileNumber(), event.volumeLiters(), event.lr(),
				event.fatPercent(), event.snf(), event.accumulatedBalance());
	}
}
