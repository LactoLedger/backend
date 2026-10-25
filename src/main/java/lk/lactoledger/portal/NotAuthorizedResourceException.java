package lk.lactoledger.portal;

/**
 * A Farmer Portal request named another Farmer or any Collection Center (REQ-FUNC-PORTAL.10, ADR-0014 D2). Maps to 403
 * with this fixed text. The text names no id.
 */
public class NotAuthorizedResourceException extends RuntimeException {

	public static final String MESSAGE = "Not authorized to access this resource";

	public NotAuthorizedResourceException() {
		super(MESSAGE);
	}
}
