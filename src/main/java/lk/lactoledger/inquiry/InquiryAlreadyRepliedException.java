package lk.lactoledger.inquiry;

/** The Inquiry already has a reply (ADR-0014 D16, TBD-36). Maps to 409 with this fixed text, which names no id. */
public class InquiryAlreadyRepliedException extends RuntimeException {

	public static final String MESSAGE = "Inquiry already replied";

	public InquiryAlreadyRepliedException() {
		super(MESSAGE);
	}
}
