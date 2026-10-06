package lk.lactoledger.common.security;

import java.util.List;

import lk.lactoledger.auth.AuthenticatedPrincipal;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** The authenticated state after a verified JWT: one ROLE_ authority, no credentials, never the raw token. */
public class JwtAuthentication extends AbstractAuthenticationToken {

	private final AuthenticatedPrincipal principal;

	public JwtAuthentication(AuthenticatedPrincipal principal) {
		super(List.of(new SimpleGrantedAuthority("ROLE_" + principal.role().name())));
		this.principal = principal;
		setAuthenticated(true);
	}

	@Override
	public AuthenticatedPrincipal getPrincipal() {
		return principal;
	}

	@Override
	public Object getCredentials() {
		return null;
	}
}
