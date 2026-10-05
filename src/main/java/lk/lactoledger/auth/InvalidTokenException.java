package lk.lactoledger.auth;

/**
 * Thrown for every kind of JWT rejection (REQ-FUNC-AUTH.5). The message is deliberately generic; the cause chain is
 * for server-side diagnosis only and must never be serialised to a client.
 */
public class InvalidTokenException extends RuntimeException {

	public static final String MESSAGE = "Invalid or expired authentication token";

	public InvalidTokenException() {
		super(MESSAGE);
	}

	public InvalidTokenException(Throwable cause) {
		super(MESSAGE, cause);
	}
}
