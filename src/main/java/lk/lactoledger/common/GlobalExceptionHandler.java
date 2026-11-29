package lk.lactoledger.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;

import lk.lactoledger.auth.InvalidCredentialsException;
import lk.lactoledger.auth.InvalidTokenException;
import lk.lactoledger.collectioncenter.DuplicateUsernameException;
import lk.lactoledger.disbursement.DisbursementAlreadyReversedException;
import lk.lactoledger.disbursement.DisbursementNotAwaitingProofException;
import lk.lactoledger.disbursement.DisbursementNotFlaggableException;
import lk.lactoledger.disbursement.DisbursementNotFlaggedException;
import lk.lactoledger.disbursement.FarmerNotBankEligibleException;
import lk.lactoledger.disbursement.InvalidJustificationException;
import lk.lactoledger.disbursement.InvalidProofOfPaymentException;
import lk.lactoledger.farmer.DuplicateMobileNumberException;
import lk.lactoledger.farmer.FarmerNotRegisteredException;
import lk.lactoledger.farmer.MobileNumberRequiredException;
import lk.lactoledger.inquiry.InquiryAlreadyRepliedException;
import lk.lactoledger.intake.IdempotencyKeyConflictException;
import lk.lactoledger.intake.IdempotencyKeyRequiredException;
import lk.lactoledger.inquiry.InquiryTextRequiredException;
import lk.lactoledger.inquiry.ReplyTextRequiredException;
import lk.lactoledger.ledger.InsufficientLedgerBalanceException;
import lk.lactoledger.ledger.UnsupportedLedgerMutationException;
import lk.lactoledger.pdpa.FarmerAlreadyErasedException;
import lk.lactoledger.pdpa.RequestAlreadyFulfilledException;
import lk.lactoledger.pdpa.RequestAlreadyOpenException;
import lk.lactoledger.portal.NotAuthorizedResourceException;
import lk.lactoledger.pricing.IntakeValidationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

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

	/** Missing, or outside the caller's scope: the same 404 either way (ADR-0005, G5). */
	@ExceptionHandler(ResourceNotFoundException.class)
	ResponseEntity<ApiResponse<Void>> resourceNotFound() {
		return respond(HttpStatus.NOT_FOUND, ResourceNotFoundException.MESSAGE);
	}

	@ExceptionHandler(InvalidRequestException.class)
	ResponseEntity<ApiResponse<Void>> outOfRange() {
		return respond(HttpStatus.BAD_REQUEST, "Invalid request");
	}

	/** REQ-FUNC-FARMCC.7: the fixed text from the requirement, in the standard envelope (ADR-0006 D7). */
	@ExceptionHandler(MobileNumberRequiredException.class)
	ResponseEntity<ApiResponse<Void>> mobileNumberRequired() {
		return respond(HttpStatus.BAD_REQUEST, MobileNumberRequiredException.MESSAGE);
	}

	@ExceptionHandler(DuplicateMobileNumberException.class)
	ResponseEntity<ApiResponse<Void>> duplicateMobileNumber() {
		return respond(HttpStatus.CONFLICT, DuplicateMobileNumberException.MESSAGE);
	}

	/**
	 * Discloses that a username exists. Accepted: creating accounts is Admin-only and the unique index is global.
	 */
	@ExceptionHandler(DuplicateUsernameException.class)
	ResponseEntity<ApiResponse<Void>> duplicateUsername() {
		return respond(HttpStatus.CONFLICT, DuplicateUsernameException.MESSAGE);
	}

	/** Missing, other center or no consent: one body for all three (ADR-0006 D6, SRS 4.3.4). */
	@ExceptionHandler(FarmerNotRegisteredException.class)
	ResponseEntity<ApiResponse<Void>> farmerNotRegistered() {
		return respond(HttpStatus.NOT_FOUND, FarmerNotRegisteredException.MESSAGE);
	}

	/** REQ-FUNC-PRICE.7: the fixed text from the requirement; it never holds a measurement value. */
	@ExceptionHandler(IntakeValidationException.class)
	ResponseEntity<ApiResponse<Void>> invalidIntake() {
		return respond(HttpStatus.BAD_REQUEST, IntakeValidationException.MESSAGE);
	}

	/** SRS Disbursement error table: the fixed text for a Disbursement larger than the Ledger balance. */
	@ExceptionHandler(InsufficientLedgerBalanceException.class)
	ResponseEntity<ApiResponse<Void>> insufficientLedgerBalance() {
		return respond(HttpStatus.CONFLICT, InsufficientLedgerBalanceException.MESSAGE);
	}

	/** REQ-FUNC-DISB.2: the fixed text from the requirement; it names no Farmer. */
	@ExceptionHandler(FarmerNotBankEligibleException.class)
	ResponseEntity<ApiResponse<Void>> farmerNotBankEligible() {
		return respond(HttpStatus.BAD_REQUEST, FarmerNotBankEligibleException.MESSAGE);
	}

	/**
	 * REQ-FUNC-DISB.3: one fixed text for a missing, empty, oversize or wrong-type Proof of Payment. The container's own
	 * size rejection (it is set above our limit) maps to the same body (ADR-0010 D2).
	 */
	@ExceptionHandler({ InvalidProofOfPaymentException.class, MaxUploadSizeExceededException.class })
	ResponseEntity<ApiResponse<Void>> invalidProofOfPayment() {
		return respond(HttpStatus.BAD_REQUEST, InvalidProofOfPaymentException.MESSAGE);
	}

	/** REQ-FUNC-DISB.4: the Disbursement does not accept a Proof of Payment in its current status. */
	@ExceptionHandler(DisbursementNotAwaitingProofException.class)
	ResponseEntity<ApiResponse<Void>> disbursementNotAwaitingProof() {
		return respond(HttpStatus.CONFLICT, DisbursementNotAwaitingProofException.MESSAGE);
	}

	/** REQ-FUNC-DISB.6: only a CONFIRMED non-Reversal Disbursement may be flagged. */
	@ExceptionHandler(DisbursementNotFlaggableException.class)
	ResponseEntity<ApiResponse<Void>> disbursementNotFlaggable() {
		return respond(HttpStatus.CONFLICT, DisbursementNotFlaggableException.MESSAGE);
	}

	/** REQ-FUNC-DISB.7: the SRS table says 400 for an original that is not flagged. */
	@ExceptionHandler(DisbursementNotFlaggedException.class)
	ResponseEntity<ApiResponse<Void>> disbursementNotFlagged() {
		return respond(HttpStatus.BAD_REQUEST, DisbursementNotFlaggedException.MESSAGE);
	}

	/** REQ-FUNC-DISB.7: a missing or invalid Reversal justification file. */
	@ExceptionHandler(InvalidJustificationException.class)
	ResponseEntity<ApiResponse<Void>> invalidJustification() {
		return respond(HttpStatus.BAD_REQUEST, InvalidJustificationException.MESSAGE);
	}

	/** INV-07: a second Reversal of the same original (ADR-0011 D5). */
	@ExceptionHandler(DisbursementAlreadyReversedException.class)
	ResponseEntity<ApiResponse<Void>> disbursementAlreadyReversed() {
		return respond(HttpStatus.CONFLICT, DisbursementAlreadyReversedException.MESSAGE);
	}

	/** REQ-FUNC-LEDGER.6: SRS gives the body but not the status; 403 is an ASSUMPTION (confirm with the SRS owner). */
	@ExceptionHandler(UnsupportedLedgerMutationException.class)
	ResponseEntity<ApiResponse<Void>> unauthorizedLedgerMutation() {
		return respond(HttpStatus.FORBIDDEN, UnsupportedLedgerMutationException.MESSAGE);
	}

	/** REQ-NF-RELY-5.2: the fixed text for a missing Idempotency-Key on POST /api/v1/intakes (ADR-0019 D1). */
	@ExceptionHandler(IdempotencyKeyRequiredException.class)
	ResponseEntity<ApiResponse<Void>> idempotencyKeyRequired() {
		return respond(HttpStatus.BAD_REQUEST, IdempotencyKeyRequiredException.MESSAGE);
	}

	/** REQ-NF-RELY-5.2: the key was used with a different body (ADR-0019 D1). Holds no part of either body. */
	@ExceptionHandler(IdempotencyKeyConflictException.class)
	ResponseEntity<ApiResponse<Void>> idempotencyKeyConflict() {
		return respond(HttpStatus.CONFLICT, IdempotencyKeyConflictException.MESSAGE);
	}

	/** REQ-FUNC-PORTAL.10: the fixed text from the requirement, in the standard envelope (ADR-0014 D2, TBD-22). */
	@ExceptionHandler(NotAuthorizedResourceException.class)
	ResponseEntity<ApiResponse<Void>> notAuthorizedResource() {
		return respond(HttpStatus.FORBIDDEN, NotAuthorizedResourceException.MESSAGE);
	}

	/** REQ-FUNC-PORTAL.6: the fixed text from the SRS; it holds none of the input. */
	@ExceptionHandler(InquiryTextRequiredException.class)
	ResponseEntity<ApiResponse<Void>> inquiryTextRequired() {
		return respond(HttpStatus.BAD_REQUEST, InquiryTextRequiredException.MESSAGE);
	}

	/** REQ-FUNC-PORTAL.8: the reply counterpart of the text above (ASSUMPTION, TBD-36). */
	@ExceptionHandler(ReplyTextRequiredException.class)
	ResponseEntity<ApiResponse<Void>> replyTextRequired() {
		return respond(HttpStatus.BAD_REQUEST, ReplyTextRequiredException.MESSAGE);
	}

	/** An Inquiry takes one reply (ADR-0014 D16, TBD-36). */
	@ExceptionHandler(InquiryAlreadyRepliedException.class)
	ResponseEntity<ApiResponse<Void>> inquiryAlreadyReplied() {
		return respond(HttpStatus.CONFLICT, InquiryAlreadyRepliedException.MESSAGE);
	}

	/** A failed login: 401 with the endpoint family's fixed message, never the token message (ADR-0004, F4, F5). */
	@ExceptionHandler(InvalidCredentialsException.class)
	ResponseEntity<ApiResponse<Void>> invalidCredentials(InvalidCredentialsException error) {
		return respond(HttpStatus.UNAUTHORIZED, error.getMessage());
	}

	/** An OPEN Data Subject request of the same type exists already (ADR-0015 D5, D17); the Farmer id is not echoed. */
	@ExceptionHandler(RequestAlreadyOpenException.class)
	ResponseEntity<ApiResponse<Void>> requestAlreadyOpen() {
		return respond(HttpStatus.CONFLICT, RequestAlreadyOpenException.MESSAGE);
	}

	/** A repeat fulfil of an ERASURE request (ADR-0015 D15, D17). */
	@ExceptionHandler(RequestAlreadyFulfilledException.class)
	ResponseEntity<ApiResponse<Void>> requestAlreadyFulfilled() {
		return respond(HttpStatus.CONFLICT, RequestAlreadyFulfilledException.MESSAGE);
	}

	/** An ERASURE request for a Farmer who is erased already (ADR-0015 D14, D17). */
	@ExceptionHandler(FarmerAlreadyErasedException.class)
	ResponseEntity<ApiResponse<Void>> farmerAlreadyErased() {
		return respond(HttpStatus.CONFLICT, FarmerAlreadyErasedException.MESSAGE);
	}

	/** Method security throws this inside controllers; without this mapping the catch-all would make it a 500. */
	@ExceptionHandler(AccessDeniedException.class)
	ResponseEntity<ApiResponse<Void>> accessDenied() {
		return respond(HttpStatus.FORBIDDEN, "Insufficient privileges for this action");
	}

	@ExceptionHandler({ MethodArgumentNotValidException.class, HandlerMethodValidationException.class,
			ConstraintViolationException.class, HttpMessageNotReadableException.class,
			MethodArgumentTypeMismatchException.class })
	ResponseEntity<ApiResponse<Void>> invalidRequest() {
		return respond(HttpStatus.BAD_REQUEST, "Invalid request");
	}

	/**
	 * Everything else. Spring's own request errors (404, 405, 406, 415, missing parameters, ResponseStatusException)
	 * implement ErrorResponse: they keep their status but get a fixed message chosen by status. Anything that is not a
	 * client-side ErrorResponse is an unexpected failure.
	 */
	@ExceptionHandler(Throwable.class)
	ResponseEntity<ApiResponse<Void>> fallback(Throwable error, HttpServletRequest request) {
		if (error instanceof ErrorResponse response && response.getStatusCode().is4xxClientError()) {
			return respond(response.getStatusCode(), clientMessage(response.getStatusCode().value()));
		}
		return unexpected(error, request);
	}

	private static String clientMessage(int status) {
		return switch (status) {
			case 404 -> "Resource not found";
			case 405 -> "Method not allowed";
			case 406 -> "Not acceptable";
			case 415 -> "Unsupported media type";
			default -> "Invalid request";
		};
	}

	private ResponseEntity<ApiResponse<Void>> unexpected(Throwable error, HttpServletRequest request) {
		// Class names, method and path only: no exception messages, headers, body or parameters (REQ-NF-SEC-3.3).
		log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(),
				ErrorLogging.withoutMessages(error));
		return respond(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred");
	}

	private static ResponseEntity<ApiResponse<Void>> respond(HttpStatusCode status, String message) {
		// Explicit JSON, so the body is written even when the client's Accept header excludes JSON (406 case).
		return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(ApiResponse.failure(message));
	}
}
