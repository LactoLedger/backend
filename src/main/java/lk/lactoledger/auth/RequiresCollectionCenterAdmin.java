package lk.lactoledger.auth;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.security.access.prepost.PreAuthorize;

/**
 * Action is for a Collection Center Admin only (ADR-0006 D5, partly deciding TBD-07). {@link #action()} names the
 * action and must be listed in {@link AdminOnlyActions#ACTIONS}; an architecture test keeps the two in step. Matches
 * the ROLE_ authority of {@link Role}, like {@link RequiresCollectionCenterRole}.
 */
@Target({ ElementType.METHOD, ElementType.TYPE })
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("hasRole('COLLECTION_CENTER_ADMIN')")
public @interface RequiresCollectionCenterAdmin {

	String action();
}
