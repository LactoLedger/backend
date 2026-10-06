package lk.lactoledger.common;

/** A request value is out of range (for example a page or limit). Maps to 400 "Invalid request"; the value is never echoed. */
public class InvalidRequestException extends RuntimeException {

	public InvalidRequestException() {
		super("Invalid request");
	}
}
