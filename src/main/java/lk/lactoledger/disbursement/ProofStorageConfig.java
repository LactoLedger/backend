package lk.lactoledger.disbursement;

import jakarta.servlet.MultipartConfigElement;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wiring for Proof of Payment storage (ADR-0010). The servlet container's multipart ceiling is the configured maximum
 * plus a small margin, so ProofFileValidator, not the container, is the authoritative limit (D2).
 */
@Configuration
@EnableConfigurationProperties(ProofStorageProperties.class)
public class ProofStorageConfig {

	/** Room for the multipart boundaries and part headers around the file. */
	static final long MULTIPART_MARGIN_BYTES = 64 * 1024;
	private static final int IN_MEMORY_THRESHOLD_BYTES = 1024 * 1024;

	@Bean
	MultipartConfigElement multipartConfigElement(ProofStorageProperties properties) {
		long ceiling = properties.maxBytes() + MULTIPART_MARGIN_BYTES;
		return new MultipartConfigElement(null, ceiling, ceiling, IN_MEMORY_THRESHOLD_BYTES);
	}
}
