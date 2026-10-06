package lk.lactoledger.common.security;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Wiring for bank account protection (ADR-0006 D3). */
@Configuration
@EnableConfigurationProperties(BankAccountProperties.class)
public class BankAccountConfig {
}
