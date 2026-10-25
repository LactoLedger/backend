package lk.lactoledger.inquiry;

/**
 * The Inquiry status values (SRS Appendix B.9, TBD-17, ADR-0014 D15): OPEN on submit, REPLIED on reply. An ASSUMPTION;
 * this enum is the only place the strings exist. The column stays a VARCHAR.
 */
public enum InquiryStatus {

	OPEN, REPLIED
}
