package lk.lactoledger.farmer;

/** The mobile number is already registered (unique index on the mobile number hash, ADR-0015 D1). Maps to 409 with this fixed message. */
public class DuplicateMobileNumberException extends RuntimeException {

	public static final String MESSAGE = "Mobile number already registered";

	public DuplicateMobileNumberException() {
		super(MESSAGE);
	}
}
