package lk.lactoledger.collectioncenter;

/** The username is already in use (unique index idx_staff_username). Maps to 409 with this fixed message. */
public class DuplicateUsernameException extends RuntimeException {

	public static final String MESSAGE = "Username already in use";

	public DuplicateUsernameException() {
		super(MESSAGE);
	}
}
