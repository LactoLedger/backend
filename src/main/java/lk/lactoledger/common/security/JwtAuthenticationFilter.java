package lk.lactoledger.common.security;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.InvalidTokenException;
import lk.lactoledger.auth.JwtTokenProvider;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Verifies the bearer token before any controller runs (REQ-FUNC-AUTH.5, REQ-NF-SEC-3.3).
 * No header: do nothing; the chain's authenticated() rule yields the 401. Present but invalid: call the same
 * AuthenticationEntryPoint, so there is exactly one place that writes the 401 body (ADR-0003, E2).
 * Deliberately not a Spring bean: it is built inside SecurityConfig so Boot cannot also register it (E7).
 * The token and the Authorization header are never logged or stored.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

	/** Scheme "Bearer" (any case), one space, then one token without whitespace (E3). */
	private static final Pattern BEARER = Pattern.compile("^(?i:Bearer) (\\S+)$");

	private final JwtTokenProvider tokenProvider;
	private final AuthenticationEntryPoint entryPoint;

	public JwtAuthenticationFilter(JwtTokenProvider tokenProvider, AuthenticationEntryPoint entryPoint) {
		this.tokenProvider = tokenProvider;
		this.entryPoint = entryPoint;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return HttpMethod.OPTIONS.matches(request.getMethod()) || PublicEndpoints.MATCHER.matches(request);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		List<String> headers = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
		if (headers.isEmpty()) {
			chain.doFilter(request, response);
			return;
		}
		AuthenticatedPrincipal principal = authenticate(headers);
		if (principal == null) {
			SecurityContextHolder.clearContext();
			entryPoint.commence(request, response, new BadCredentialsException("Invalid token"));
			return;
		}
		proceedAs(principal, request, response, chain);
	}

	private AuthenticatedPrincipal authenticate(List<String> headers) {
		Matcher matcher = headers.size() == 1 ? BEARER.matcher(headers.get(0)) : null;
		if (matcher == null || !matcher.matches()) {
			return null;
		}
		try {
			return tokenProvider.validate(matcher.group(1));
		}
		catch (InvalidTokenException e) {
			return null;
		}
	}

	private static void proceedAs(AuthenticatedPrincipal principal, HttpServletRequest request,
			HttpServletResponse response, FilterChain chain) throws IOException, ServletException {
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(new JwtAuthentication(principal));
		SecurityContextHolder.setContext(context);
		try {
			chain.doFilter(request, response);
		}
		finally {
			SecurityContextHolder.clearContext();
		}
	}
}
