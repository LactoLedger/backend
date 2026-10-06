package lk.lactoledger.farmer;

/**
 * The Farmer does not exist, belongs to another Collection Center, or has not completed consent. The three causes are
 * deliberately indistinguishable (ADR-0006 D6, SRS section 4.3.4). Maps to 404 with this fixed message.
 */
public class FarmerNotRegisteredException extends RuntimeException {

	public static final String MESSAGE = "Farmer not found or registration incomplete";

	public FarmerNotRegisteredException() {
		super(MESSAGE);
	}
}
