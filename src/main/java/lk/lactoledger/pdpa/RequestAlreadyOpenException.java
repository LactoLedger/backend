package lk.lactoledger.pdpa;

/**
 * An OPEN request of the same type already exists for the Farmer (ADR-0015 D5, D17). Maps to 409 with this fixed
 * message; the Farmer id is never echoed.
 */
public class RequestAlreadyOpenException extends RuntimeException {

	public static final String MESSAGE = "Request already open";

	public RequestAlreadyOpenException() {
		super(MESSAGE);
	}
}
