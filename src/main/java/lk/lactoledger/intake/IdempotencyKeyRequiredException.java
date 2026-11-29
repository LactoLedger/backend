package lk.lactoledger.intake;

/** The Idempotency-Key header is missing (REQ-NF-RELY-5.2). Maps to 400 with the fixed text below. */
public class IdempotencyKeyRequiredException extends RuntimeException {

	public static final String MESSAGE = "Idempotency-Key header is required";

	public IdempotencyKeyRequiredException() {
		super(MESSAGE);
	}
}
