package lk.lactoledger.common;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import jakarta.servlet.http.HttpServletResponse;

import lk.lactoledger.auth.JwtTokenProvider;
import lk.lactoledger.common.security.InquiryBodyLimitFilter;
import lk.lactoledger.common.security.JwtAuthenticationFilter;
import lk.lactoledger.common.security.PublicEndpoints;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import tools.jackson.databind.ObjectMapper;

// Deny by default: every route needs a verified JWT unless listed in PublicEndpoints (ADR-0003, E5).
// TBD-06 (JWT expiry) and TBD-07 (Staff vs Admin) stay open.
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

	/**
	 * Strict-Transport-Security max-age in seconds when HSTS_MAX_AGE_SECONDS is not set: 30 days (ADR-0015 D23,
	 * ASSUMPTION). Long enough to protect a returning browser, short enough that a broken HTTPS set-up can be undone
	 * within a month; raise it once the host has been stable.
	 */
	public static final long DEFAULT_HSTS_MAX_AGE_SECONDS = 2_592_000L;

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, AuthenticationEntryPoint entryPoint,
			AccessDeniedHandler accessDeniedHandler, JwtTokenProvider tokenProvider,
			@Value("${lactoledger.inquiry.max-body-bytes:" + InquiryBodyLimitFilter.DEFAULT_MAX_BYTES + "}") int inquiryMaxBodyBytes,
			@Value("${lactoledger.security.hsts-max-age-seconds:" + DEFAULT_HSTS_MAX_AGE_SECONDS + "}") long hstsMaxAgeSeconds)
			throws Exception {
		long hstsMaxAge = checkedHstsMaxAge(hstsMaxAgeSeconds);
		return http
				// Stateless API with no cookie auth, so there is no ambient credential for CSRF to abuse.
				.csrf(AbstractHttpConfigurer::disable)
				.cors(Customizer.withDefaults())
				// Behind Nginx the application sees plain HTTP, and it never trusts X-Forwarded headers (no
				// server.forward-headers-strategy), so HSTS is matched on every request instead of only secure ones. A
				// browser ignores it over plain HTTP, so it is harmless locally (ADR-0015 D23). The other defaults
				// (nosniff, X-Frame-Options: DENY, Cache-Control: no-store) stay on.
				.headers(h -> h
						.httpStrictTransportSecurity(hsts -> hsts.requestMatcher(AnyRequestMatcher.INSTANCE)
								.maxAgeInSeconds(hstsMaxAge).includeSubDomains(false).preload(false))
						.referrerPolicy(r -> r.policy(ReferrerPolicy.NO_REFERRER))
						.contentSecurityPolicy(c -> c.policyDirectives("default-src 'none'; frame-ancestors 'none'")))
				.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.formLogin(AbstractHttpConfigurer::disable)
				.httpBasic(AbstractHttpConfigurer::disable)
				.logout(AbstractHttpConfigurer::disable)
				.authorizeHttpRequests(a -> a
						.requestMatchers(PublicEndpoints.MATCHER).permitAll()
						.anyRequest().authenticated())
				// Built here, not a bean, so Boot cannot also register it as a servlet filter (ADR-0003, E7).
				.addFilterBefore(new JwtAuthenticationFilter(tokenProvider, entryPoint),
						UsernamePasswordAuthenticationFilter.class)
				// After authentication, so an unauthenticated caller costs nothing and still gets the 401 (ADR-0014 D23).
				.addFilterAfter(new InquiryBodyLimitFilter(inquiryMaxBodyBytes), JwtAuthenticationFilter.class)
				.exceptionHandling(e -> e
						.authenticationEntryPoint(entryPoint)
						.accessDeniedHandler(accessDeniedHandler))
				.build();
	}

	/** A negative max-age is a typo, not a policy: startup fails. Zero is allowed; it tells browsers to forget HSTS. */
	static long checkedHstsMaxAge(long seconds) {
		if (seconds < 0) {
			throw new IllegalStateException("HSTS_MAX_AGE_SECONDS must not be negative");
		}
		return seconds;
	}

	@Bean
	CorsConfigurationSource corsConfigurationSource(@Value("${lactoledger.cors.allowed-origins}") String origins) {
		List<String> allowed = Arrays.stream(origins.split(",")).map(String::trim).filter(s -> !s.isEmpty())
				.toList();
		if (allowed.isEmpty() || allowed.contains("*")) {
			throw new IllegalStateException("CORS_ORIGIN must list explicit origins; wildcard is not allowed");
		}
		CorsConfiguration cors = new CorsConfiguration();
		cors.setAllowedOrigins(allowed);
		cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
		cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Recorded-At"));
		// Credentials stay off: auth uses a bearer token header, not cookies.
		cors.setAllowCredentials(false);
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", cors);
		return source;
	}

	@Bean
	public AuthenticationEntryPoint authenticationEntryPoint(ObjectMapper objectMapper) {
		return (request, response, ex) -> write(response, objectMapper, HttpStatus.UNAUTHORIZED,
				"Invalid or expired authentication token");
	}

	@Bean
	public AccessDeniedHandler accessDeniedHandler(ObjectMapper objectMapper) {
		return (request, response, ex) -> write(response, objectMapper, HttpStatus.FORBIDDEN,
				"Insufficient privileges for this action");
	}

	private static void write(HttpServletResponse response, ObjectMapper mapper, HttpStatus status,
			String message) throws IOException {
		response.setStatus(status.value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding("UTF-8");
		response.getWriter().write(mapper.writeValueAsString(ApiResponse.failure(message)));
	}
}
