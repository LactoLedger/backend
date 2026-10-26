package lk.lactoledger.pdpa;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Wiring for the daily overdue check (ADR-0015 D7). {@code @EnableScheduling} is used nowhere else in the project:
 * the only scheduled job is {@link OverdueRequestCheck}.
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(PdpaProperties.class)
public class PdpaConfig {
}
