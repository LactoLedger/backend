package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.FilterChain;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.JwtProperties;
import lk.lactoledger.auth.JwtTokenProvider;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.SecurityConfig;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import tools.jackson.databind.json.JsonMapper;

/** No Spring context. Uses the real 401 entry point from SecurityConfig, so the body is the production one. */
class JwtAuthenticationFilterPropertyTest {

	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";

	private final JwtTokenProvider provider = new JwtTokenProvider(
			new JwtProperties("fake-filter-property-test-secret-32-bytes!", 60), Clock.systemUTC());
	private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider,
			new SecurityConfig().authenticationEntryPoint(JsonMapper.builder().build()));

	record Case(AuthenticatedPrincipal expected, String header) {
	}

	@Provide
	Arbitrary<Case> cases() {
		Arbitrary<String> ids = Arbitraries.strings().alpha().numeric().ofMinLength(1).ofMaxLength(20);
		Arbitrary<AuthenticatedPrincipal> principals = Arbitraries.oneOf(
				ids.map(id -> new AuthenticatedPrincipal(id, Role.FARMER, null, id)),
				Combinators.combine(ids, ids, Arbitraries.of(Role.COLLECTION_CENTER_STAFF, Role.COLLECTION_CENTER_ADMIN))
						.as((id, center, role) -> new AuthenticatedPrincipal(id, role, center, null)),
				ids.map(id -> new AuthenticatedPrincipal(id, Role.AGGREGATOR_MANAGEMENT, null, null)));
		Arbitrary<String> junk = Arbitraries.strings().ofMaxLength(60);
		return principals.flatMap(p -> {
			String token = provider.issue(p);
			Arbitrary<String> headers = Arbitraries.oneOf(
					Arbitraries.just("Bearer " + token),
					junk,
					junk.map(s -> "Bearer " + s),
					Arbitraries.integers().between(0, token.length() - 1)
							.flatMap(i -> Arbitraries.chars().ascii().map(c -> "Bearer " + replaceAt(token, i, c))),
					Arbitraries.integers().between(0, token.length() - 1).map(i -> "Bearer " + token.substring(0, i)),
					junk.map(s -> "Bearer " + token + s),
					junk.map(s -> s + "Bearer " + token));
			return headers.map(h -> new Case(p, h));
		});
	}

	private static String replaceAt(String text, int index, char replacement) {
		return text.substring(0, index) + replacement + text.substring(index + 1);
	}

	// Given any string as the Authorization header, including near-valid tokens (one character changed, truncated,
	//       with a prefix or suffix)
	// When the filter runs
	// Then it never throws, and either lets the request on as exactly the issued principal or answers the exact 401
	//      envelope without continuing the chain (REQ-FUNC-AUTH.5)
	@Property
	void reqFuncAuth5_givenAnyAuthorizationHeader_whenFilterRuns_thenSamePrincipalOrExact401(
			@ForAll("cases") Case c) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/test-probe/staff");
		request.setRequestURI("/api/v1/test-probe/staff");
		request.addHeader("Authorization", c.header());
		MockHttpServletResponse response = new MockHttpServletResponse();
		AtomicReference<Authentication> seen = new AtomicReference<>();
		boolean[] continued = { false };
		FilterChain chain = (rq, rs) -> {
			continued[0] = true;
			seen.set(SecurityContextHolder.getContext().getAuthentication());
		};

		filter.doFilter(request, response, chain);

		if (continued[0]) {
			assertThat(seen.get()).isInstanceOf(JwtAuthentication.class);
			assertThat(((JwtAuthentication) seen.get()).getPrincipal()).isEqualTo(c.expected());
		}
		else {
			assertThat(response.getStatus()).isEqualTo(401);
			assertThat(response.getContentAsString()).isEqualTo(UNAUTHORIZED);
		}
		assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
	}
}
