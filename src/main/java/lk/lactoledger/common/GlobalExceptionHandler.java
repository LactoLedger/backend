package lk.lactoledger.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;

import lk.lactoledger.auth.InvalidTokenException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Global error layer (REQ-NF-RELY-5.3, REQ-NF-SEC-3.3). Every response is the standard envelope with a fixed generic
 * message: no exception message, class name or stack trace ever reaches a client.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	@ExceptionHandler({ AuthenticationException.class, InvalidTokenException.class })
	ResponseEntity<ApiResponse<Void>> unauthenticated() {
		return respond(HttpStatus.UNAUTHORIZED, "Invalid or expired authentication token");
	}

	/** Method security throws this inside controllers; without this mapping the catch-all would make it a 500. */
	@ExceptionHandler(AccessDeniedException.class)
	ResponseEntity<ApiResponse<Void>> accessDenied() {
		return respond(HttpStatus.FORBIDDEN, "Insufficient privileges for this action");
	}

	@ExceptionHandler({ MethodArgumentNotValidException.class, HandlerMethodValidationException.class,
			ConstraintViolationException.class, HttpMessageNotReadableException.class })
	ResponseEntity<ApiResponse<Void>> invalidRequest() {
		return respond(HttpStatus.BAD_REQUEST, "Invalid request");
	}

	@ExceptionHandler({ NoResourceFoundException.class, NoHandlerFoundException.class })
	ResponseEntity<ApiResponse<Void>> notFound() {
		return respond(HttpStatus.NOT_FOUND, "Resource not found");
	}

	@ExceptionHandler(HttpRequestMethodNotSupportedException.class)
	ResponseEntity<ApiResponse<Void>> methodNotAllowed() {
		return respond(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed");
	}

	@ExceptionHandler(Throwable.class)
	ResponseEntity<ApiResponse<Void>> unexpected(Throwable error, HttpServletRequest request) {
		// Method and path only: no headers, body or parameters.
		log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), error);
		return respond(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred");
	}

	private static ResponseEntity<ApiResponse<Void>> respond(HttpStatus status, String message) {
		return ResponseEntity.status(status).body(ApiResponse.failure(message));
	}
}
