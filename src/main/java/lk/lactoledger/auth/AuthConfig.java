package lk.lactoledger.auth;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Wiring for the auth foundation: JWT settings, token provider and the BCrypt password encoder (ADR-0002, D6). */
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class AuthConfig {

	@Bean
	@ConditionalOnMissingBean
	Clock clock() {
		return Clock.systemUTC();
	}

	@Bean
	JwtTokenProvider jwtTokenProvider(JwtProperties properties, Clock clock) {
		return new JwtTokenProvider(properties, clock);
	}

	@Bean
	PasswordEncoder passwordEncoder(@Value("${lactoledger.security.bcrypt-strength:12}") int strength) {
		return new BCryptPasswordEncoder(strength);
	}
}
