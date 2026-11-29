package lk.lactoledger.intake;

/** The key was already used by this center with a different request body (REQ-NF-RELY-5.2). Maps to 409. */
public class IdempotencyKeyConflictException extends RuntimeException {

	public static final String MESSAGE = "Idempotency-Key was already used with a different request";

	public IdempotencyKeyConflictException() {
		super(MESSAGE);
	}
}
