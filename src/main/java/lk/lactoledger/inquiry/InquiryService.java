package lk.lactoledger.inquiry;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.auth.RequiresFarmer;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerCCService;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Write side of Inquiries (REQ-FUNC-PORTAL.6, .8; REQ-FUNC-SMS.4 to .7; Rule 6, Invariant 6; ADR-0014 D13 to D22). The
 * read side stays in {@link InquiryQueryService}. Two locks, as ADR-0005 G4 says: the role annotation here and the
 * CallerScope inside the SQL of {@link InquiryWriteRepository}. The reply publishes {@link InquiryReplySubmittedEvent}
 * once, inside its transaction; the notification module sends the SMS after commit on its own executor, so a gateway
 * problem never touches the stored reply. Nothing here logs an Inquiry, a reply or a mobile number.
 */
@Service
public class InquiryService {

	private final InquiryWriteRepository writes;
	private final InquiryRepository reads;
	private final FarmerCCService farmers;
	private final ApplicationEventPublisher events;
	private final Clock clock;

	public InquiryService(InquiryWriteRepository writes, InquiryRepository reads, FarmerCCService farmers,
			ApplicationEventPublisher events, Clock clock) {
		this.writes = writes;
		this.reads = reads;
		this.farmers = farmers;
		this.events = events;
		this.clock = clock;
	}

	/**
	 * Stores a new OPEN Inquiry for the calling Farmer; the Collection Center is the Farmer's own, taken by the SQL.
	 *
	 * @throws InquiryTextRequiredException when the text is missing or blank (400)
	 * @throws lk.lactoledger.common.InvalidRequestException when the text is over 1000 characters (400)
	 * @throws ResourceNotFoundException when the Farmer no longer exists (404)
	 */
	@RequiresFarmer
	@Transactional
	public InquiryRow submit(CallerScope scope, String inquiryText) {
		String text = InquiryTextRules.inquiryText(inquiryText);
		String inquiryId = writes.insertForFarmer(scope, text, now());
		return require(scope, inquiryId);
	}

	/**
	 * Records the one reply of an Inquiry of the Admin's own center and publishes the event for the SMS.
	 *
	 * @throws ReplyTextRequiredException when the reply is missing or blank (400)
	 * @throws lk.lactoledger.common.InvalidRequestException when the reply is over 1000 characters (400)
	 * @throws ResourceNotFoundException when the Inquiry is missing or in another center (404, ADR-0005 G5)
	 * @throws InquiryAlreadyRepliedException when the Inquiry already has a reply (409)
	 */
	// TBD-07: Admin-only is an ASSUMPTION (REPLY_TO_INQUIRY).
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.REPLY_TO_INQUIRY)
	@Transactional
	public InquiryRow reply(CallerScope scope, String inquiryId, String replyText) {
		String text = InquiryTextRules.replyText(replyText);
		if (writes.recordReply(scope, inquiryId, text, now()) != 1) {
			throw whyNotReplied(scope, inquiryId);
		}
		InquiryRow replied = require(scope, inquiryId);
		events.publishEvent(toEvent(scope, replied, text));
		return replied;
	}

	/** Missing or another center's: the same 404. Present: it had been replied to already. */
	private RuntimeException whyNotReplied(CallerScope scope, String inquiryId) {
		return reads.findById(scope, inquiryId).isEmpty() ? new ResourceNotFoundException()
				: new InquiryAlreadyRepliedException();
	}

	private InquiryReplySubmittedEvent toEvent(CallerScope scope, InquiryRow inquiry, String replyText) {
		String mobileNumber = farmers.getFarmer(scope, inquiry.farmerId()).mobileNumber();
		return new InquiryReplySubmittedEvent(inquiry.inquiryId(), inquiry.farmerId(), mobileNumber, replyText);
	}

	private InquiryRow require(CallerScope scope, String inquiryId) {
		return reads.findById(scope, inquiryId).orElseThrow(ResourceNotFoundException::new);
	}

	private LocalDateTime now() {
		return LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.SECONDS), ZoneOffset.UTC);
	}
}
