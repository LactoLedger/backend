package lk.lactoledger.farmer;

/** REQ-FUNC-FARMCC.7: a Farmer cannot be registered without a mobile number. Maps to 400 with this fixed message. */
public class MobileNumberRequiredException extends RuntimeException {

	public static final String MESSAGE = "Registered mobile number is required";

	public MobileNumberRequiredException() {
		super(MESSAGE);
	}
}
