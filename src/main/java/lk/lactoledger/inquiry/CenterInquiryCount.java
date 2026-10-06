package lk.lactoledger.inquiry;

/** An aggregate figure: how many Inquiries one Collection Center holds. No individual Inquiry is exposed. */
public record CenterInquiryCount(String collectionCenterId, long count) {
}
