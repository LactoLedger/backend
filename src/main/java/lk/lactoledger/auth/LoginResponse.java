package lk.lactoledger.auth;

/** Response data of a successful login (ADR-0004, F3): the token, how to send it, when it ends, and the role. */
public record LoginResponse(String token, String tokenType, String expiresAt, String role) {

	static final String BEARER = "Bearer";

	static LoginResponse of(IssuedToken issued, Role role) {
		return new LoginResponse(issued.value(), BEARER, issued.expiresAt().toString(), role.name());
	}

	/** Never prints the token. */
	@Override
	public String toString() {
		return "LoginResponse[role=" + role + ", expiresAt=" + expiresAt + "]";
	}
}
