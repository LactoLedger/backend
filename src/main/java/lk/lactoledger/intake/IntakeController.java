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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/v1/intakes (SRS 4.3.4). Thin: the rules live in IntakeService, which also owns the consent gate (ADR-0007
 * I2). The Idempotency-Key and X-Recorded-At headers are not read at all (I7: proposed, not implemented).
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

	// REQ-FUNC-PRICE.6, .7, .8.
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@RequiresCollectionCenterRole
	public ApiResponse<IntakeResponse> record(@RequestBody IntakeRequest request) {
		return ApiResponse.ok(service.record(CallerScope.from(currentCaller.require()), request));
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
