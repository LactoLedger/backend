package lk.lactoledger.common;

/**
 * The record does not exist or is outside the caller's scope. Deliberately the same for both, so a caller cannot use
 * the response to learn that a record exists elsewhere (ADR-0005, G5). Maps to 404 "Resource not found".
 */
public class ResourceNotFoundException extends RuntimeException {

	public static final String MESSAGE = "Resource not found";

	public ResourceNotFoundException() {
		super(MESSAGE);
	}
}
