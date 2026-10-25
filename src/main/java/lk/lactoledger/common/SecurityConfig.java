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
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import tools.jackson.databind.ObjectMapper;

// Deny by default: every route needs a verified JWT unless listed in PublicEndpoints (ADR-0003, E5).
// TBD-06 (JWT expiry) and TBD-07 (Staff vs Admin) stay open.
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, AuthenticationEntryPoint entryPoint,
			AccessDeniedHandler accessDeniedHandler, JwtTokenProvider tokenProvider,
			@Value("${lactoledger.inquiry.max-body-bytes:" + InquiryBodyLimitFilter.DEFAULT_MAX_BYTES + "}") int inquiryMaxBodyBytes)
			throws Exception {
		return http
				// Stateless API with no cookie auth, so there is no ambient credential for CSRF to abuse.
				.csrf(AbstractHttpConfigurer::disable)
				.cors(Customizer.withDefaults())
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
		cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key"));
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
