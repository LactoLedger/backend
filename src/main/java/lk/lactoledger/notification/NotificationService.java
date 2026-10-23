package lk.lactoledger.notification;

import lk.lactoledger.intake.MilkIntakeRecordedEvent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends one SMS Receipt per committed Milk Intake Record and stores one sms_receipt row (REQ-FUNC-SMS.1, .2, .3, .7,
 * Invariant 3, BR-04, ADR-0007 I3). Runs after commit on the notification executor, so a gateway problem never
 * touches the committed Intake or Ledger. Every Farmer gets a receipt: there is no phone-type check (REQ-FUNC-SMS.2).
 * The balance comes from the event, never from a Ledger read: this module does not touch the Ledger.
 * The listener never throws. Logs only fixed words and the opaque intake id (ASSUMPTION A6, ADR-0007 I8).
 * There is no retry here (TBD-09, see {@link SmsDispatchPolicy}).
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
		SmsDispatchResult result = dispatch(event);
		if (!result.isSuccess()) {
			log.warn("SMS receipt dispatch failed, intakeId={}", event.intakeId());
		}
		repository.insert(toRow(event));
	}

	/** A throwing policy is a failed attempt: the row is still stored (REQ-FUNC-SMS.7). */
	private SmsDispatchResult dispatch(MilkIntakeRecordedEvent event) {
		try {
			return policy.dispatch(event.mobileNumber(), SmsReceiptMessageFormatter.format(event));
		}
		catch (RuntimeException e) {
			return SmsDispatchResult.failure("dispatch error");
		}
	}

	private static SmsReceiptRow toRow(MilkIntakeRecordedEvent event) {
		return new SmsReceiptRow(event.intakeId(), event.mobileNumber(), event.volumeLiters(), event.lr(),
				event.fatPercent(), event.snf(), event.accumulatedBalance());
	}
}
