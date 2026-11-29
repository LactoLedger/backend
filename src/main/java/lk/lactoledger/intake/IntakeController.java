package lk.lactoledger.intake;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.security.CurrentCaller;
import lk.lactoledger.pricing.IntakeValidationException;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/v1/intakes (SRS 4.3.4). Thin: the rules live in IntakeService, which also owns the consent gate (ADR-0007
 * I2). The Idempotency-Key header is required and validated here (REQ-NF-RELY-5.2, ADR-0019 D1). X-Recorded-At is not
 * read at all (TBD-25 is open).
 */
@RestController
@RequestMapping("/api/v1/intakes")
public class IntakeController {

	private final CurrentCaller currentCaller;
	private final IntakeService service;

	public IntakeController(CurrentCaller currentCaller, IntakeService service) {
		this.currentCaller = currentCaller;
		this.service = service;
	}

	/** 201 for a new Intake, 200 with the original record for a replay (REQ-NF-RELY-5.2). */
	// REQ-FUNC-PRICE.6, .7, .8.
	@PostMapping
	@RequiresCollectionCenterRole
	public ResponseEntity<ApiResponse<IntakeResponse>> record(
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
			@RequestBody IntakeRequest request) {
		IdempotencyKey key = IdempotencyKey.parse(idempotencyKey);
		IntakeResult result = service.record(CallerScope.from(currentCaller.require()), key, request);
		HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
		return ResponseEntity.status(status).body(ApiResponse.ok(result.response()));
	}

	/**
	 * A non-numeric value or malformed JSON on THIS endpoint gets the measurement text (REQ-FUNC-PRICE.7, ADR-0007 I5),
	 * not the global "Invalid request".
	 */
	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<ApiResponse<Void>> unreadableBody() {
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
				.body(ApiResponse.failure(IntakeValidationException.MESSAGE));
	}
}
