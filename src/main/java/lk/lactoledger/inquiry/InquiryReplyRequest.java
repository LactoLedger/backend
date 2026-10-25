package lk.lactoledger.inquiry;

/** Body of {@code PUT /api/v1/inquiries/{id}/reply}. Holds free text, so it prints only its class name. */
public record InquiryReplyRequest(String replyText) {

	@Override
	public String toString() {
		return "InquiryReplyRequest";
	}
}
