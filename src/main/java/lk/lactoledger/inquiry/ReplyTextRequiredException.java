package lk.lactoledger.inquiry;

/** The reply text is missing or blank (REQ-FUNC-PORTAL.8; text is an ASSUMPTION, TBD-36). Maps to 400 with this text. */
public class ReplyTextRequiredException extends RuntimeException {

	public static final String MESSAGE = "Reply text is required";

	public ReplyTextRequiredException() {
		super(MESSAGE);
	}
}
