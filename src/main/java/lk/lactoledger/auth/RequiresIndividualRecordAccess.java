package lk.lactoledger.auth;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.security.access.prepost.PreAuthorize;

/**
 * Method reads individual records: every role except Aggregator Management (REQ-FUNC-AUTH.4). The caller's
 * CallerScope still limits which records (ADR-0005, G4).
 */
@Target({ ElementType.METHOD, ElementType.TYPE })
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("hasAnyRole('FARMER', 'COLLECTION_CENTER_STAFF', 'COLLECTION_CENTER_ADMIN')")
public @interface RequiresIndividualRecordAccess {
}
