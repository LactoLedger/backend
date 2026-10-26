package lk.lactoledger.pdpa;

/**
 * An ERASURE request that was fulfilled already is fulfilled again (ADR-0015 D15, D17). A repeat fulfil of an ACCESS
 * request is not an error: it re-reads the export. Maps to 409 with this fixed message.
 */
public class RequestAlreadyFulfilledException extends RuntimeException {

	public static final String MESSAGE = "Request already fulfilled";

	public RequestAlreadyFulfilledException() {
		super(MESSAGE);
	}
}
