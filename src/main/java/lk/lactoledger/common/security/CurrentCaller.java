package lk.lactoledger.common.security;

import lk.lactoledger.auth.AuthenticatedPrincipal;

import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * The only class besides the filter that reads the security context (ADR-0005, G2). Controllers call
 * {@code CallerScope.from(currentCaller.require())} and pass the scope down.
 */
@Component
public class CurrentCaller {

	/** @throws org.springframework.security.core.AuthenticationException (401) when there is no verified caller */
	public AuthenticatedPrincipal require() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication instanceof JwtAuthentication jwt) {
			return jwt.getPrincipal();
		}
		throw new InsufficientAuthenticationException("No verified caller");
	}
}
