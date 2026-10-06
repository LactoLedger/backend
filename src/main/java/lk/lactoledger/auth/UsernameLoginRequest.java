package lk.lactoledger.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Body of the staff and Aggregator Management login routes (same shape) (ADR-0004, F2). Never echoed back. */
public record UsernameLoginRequest(
		@NotNull @Pattern(regexp = UsernameLoginRequest.USERNAME_PATTERN) String username,
		@NotBlank @WithinBcryptLimit String password) {

	/** One rule for logging in and for creating an account, so every created username can log in. */
	public static final String USERNAME_PATTERN = "^\\S{1,50}$";

	/** Never prints the credentials. */
	@Override
	public String toString() {
		return "UsernameLoginRequest[redacted]";
	}
}
