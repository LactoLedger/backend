package lk.lactoledger.farmer;

/** The mobile number is already registered (unique index idx_farmer_mobile_number). Maps to 409 with this fixed message. */
public class DuplicateMobileNumberException extends RuntimeException {

	public static final String MESSAGE = "Mobile number already registered";

	public DuplicateMobileNumberException() {
		super(MESSAGE);
	}
}
