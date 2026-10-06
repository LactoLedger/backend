package lk.lactoledger.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Body of the staff and Aggregator Management login routes (same shape) (ADR-0004, F2). Never echoed back. */
public record UsernameLoginRequest(
		@NotNull @Pattern(regexp = "^\\S{1,50}$") String username,
		@NotBlank @WithinBcryptLimit String password) {

	/** Never prints the credentials. */
	@Override
	public String toString() {
		return "UsernameLoginRequest[redacted]";
	}
}
