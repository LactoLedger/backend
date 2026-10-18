package lk.lactoledger.pricing;

/**
 * A Milk Intake measurement is missing, negative, out of range, or has more decimals than its column (REQ-FUNC-PRICE.7).
 * Maps to 400 with this fixed message. The message never carries a measurement value.
 */
public class IntakeValidationException extends RuntimeException {

	public static final String MESSAGE = "Invalid or missing intake measurement";

	public IntakeValidationException() {
		super(MESSAGE);
	}
}
