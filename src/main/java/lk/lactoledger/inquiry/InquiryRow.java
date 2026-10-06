package lk.lactoledger.inquiry;

import java.time.LocalDateTime;

/** One row of the inquiry table (SRS Appendix B.9). */
public record InquiryRow(String inquiryId, String farmerId, String collectionCenterId, String inquiryText,
		LocalDateTime submissionTimestamp, String status, String replyText, LocalDateTime replyTimestamp) {

	/** Never prints the inquiry or reply text. */
	@Override
	public String toString() {
		return "InquiryRow[inquiryId=" + inquiryId + ", status=" + status + "]";
	}
}
