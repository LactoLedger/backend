package lk.lactoledger.common.security;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Wiring for Farmer PII protection (ADR-0015 D1, D10). */
@Configuration
@EnableConfigurationProperties(PiiProperties.class)
public class PiiConfig {
}
