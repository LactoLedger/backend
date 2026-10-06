package lk.lactoledger.common.security;

import java.util.List;

import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * The only paths reachable without a token. SecurityConfig permits them and JwtAuthenticationFilter skips them, both
 * from this one holder, so a stale or bad token can never block a public endpoint (ADR-0003, E4).
 * The three login routes are exact POST matchers (ADR-0004, F1).
 */
public final class PublicEndpoints {

	public static final RequestMatcher MATCHER = new OrRequestMatcher(List.of(
			PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/v1/health"),
			PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/v1/auth/staff/login"),
			PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/v1/auth/portal/login"),
			PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/v1/auth/aggregator/login")));

	private PublicEndpoints() {
	}
}
