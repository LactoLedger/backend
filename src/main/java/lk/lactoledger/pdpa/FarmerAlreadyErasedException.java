package lk.lactoledger.pdpa;

/**
 * An ERASURE request for a Farmer whose {@code erased_at} is set (ADR-0015 D14, D17). Maps to 409 with this fixed
 * message; the Farmer id is never echoed.
 */
public class FarmerAlreadyErasedException extends RuntimeException {

	public static final String MESSAGE = "Farmer already erased";

	public FarmerAlreadyErasedException() {
		super(MESSAGE);
	}
}
