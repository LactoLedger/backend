package lk.lactoledger.inquiry;

/** The Inquiry text is missing or blank (REQ-FUNC-PORTAL.6). Maps to 400 with this fixed text, which holds no input. */
public class InquiryTextRequiredException extends RuntimeException {

	public static final String MESSAGE = "Inquiry text is required";

	public InquiryTextRequiredException() {
		super(MESSAGE);
	}
}
