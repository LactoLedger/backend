package lk.lactoledger.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Body of the Farmer Portal login route (ADR-0004, F2). Never echoed back. */
public record PortalLoginRequest(
		@NotNull @Pattern(regexp = "^\\S{1,20}$") String mobileNumber,
		@NotBlank @WithinBcryptLimit String password) {

	/** Never prints the credentials. */
	@Override
	public String toString() {
		return "PortalLoginRequest[redacted]";
	}
}
