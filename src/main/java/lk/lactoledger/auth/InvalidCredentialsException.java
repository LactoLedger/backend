package lk.lactoledger.auth;

/**
 * A login failed. Deliberately NOT an AuthenticationException: that is a token failure and gets the token message.
 * Every failure cause (unknown identity, wrong password, not smartphone-enabled, no portal credentials) carries the
 * same fixed message for its endpoint family, so a caller cannot tell the causes apart (ADR-0004, F4).
 */
public class InvalidCredentialsException extends RuntimeException {

	public static final String USERNAME_MESSAGE = "Invalid username or password";
	public static final String MOBILE_NUMBER_MESSAGE = "Invalid mobile number or password";

	private InvalidCredentialsException(String message) {
		super(message);
	}

	public static InvalidCredentialsException forUsername() {
		return new InvalidCredentialsException(USERNAME_MESSAGE);
	}

	public static InvalidCredentialsException forMobileNumber() {
		return new InvalidCredentialsException(MOBILE_NUMBER_MESSAGE);
	}
}
