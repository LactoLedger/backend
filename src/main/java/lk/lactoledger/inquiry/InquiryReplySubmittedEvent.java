package lk.lactoledger.inquiry;

/**
 * Published exactly once per Inquiry reply, inside the reply transaction, by the Epic 9 reply service
 * (REQ-FUNC-SMS.4, REQ-FUNC-PORTAL.8). {@code mobileNumber} is the registered Farmer's, whatever the phone type. The
 * notification module consumes it with an AFTER_COMMIT, async listener (REQ-FUNC-SMS.6); nothing in this package calls
 * the notification module. Carries a number and free text, so toString prints only the class name.
 */
public record InquiryReplySubmittedEvent(String inquiryId, String farmerId, String mobileNumber, String replyText) {

	@Override
	public String toString() {
		return "InquiryReplySubmittedEvent";
	}
}
