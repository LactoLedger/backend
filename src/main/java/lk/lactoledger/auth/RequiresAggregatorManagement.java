package lk.lactoledger.auth;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.security.access.prepost.PreAuthorize;

/** Endpoint is for Aggregator Management only (REQ-FUNC-AUTH.6 mechanism). Matches the ROLE_ authority of {@link Role}. */
@Target({ ElementType.METHOD, ElementType.TYPE })
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("hasRole('AGGREGATOR_MANAGEMENT')")
public @interface RequiresAggregatorManagement {
}
