package lk.lactoledger.collectioncenter;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Wiring for the first-Admin bootstrap settings (ADR-0006 addendum 3). */
@Configuration
@EnableConfigurationProperties(BootstrapProperties.class)
public class BootstrapConfig {
}
