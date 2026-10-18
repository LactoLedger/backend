package lk.lactoledger.common;

import static org.assertj.core.api.Assertions.assertThat;

import lk.lactoledger.pricing.IntakeValidationException;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** REQ-FUNC-PRICE.7: the handler mapping for a rejected Intake measurement. Plain JUnit, no Spring context. */
class IntakeValidationErrorTest {

	// Given the exception the PricingEngine throws for a bad measurement
	// When the global handler maps it
	// Then the result is 400 with the standard four-field envelope and exactly "Invalid or missing intake measurement"
	@Test
	void reqFuncPrice7_givenIntakeValidationException_whenHandled_then400ExactEnvelope() {
		ResponseEntity<ApiResponse<Void>> response = new GlobalExceptionHandler().invalidIntake();

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
		assertThat(response.getBody()).isEqualTo(new ApiResponse<Void>(false, null,
				"Invalid or missing intake measurement", null));
		assertThat(new IntakeValidationException().getMessage()).isEqualTo("Invalid or missing intake measurement");
	}

	// Given the handler method for IntakeValidationException
	// When Spring looks for an advice method for the exception
	// Then the exception is declared on a handler, so it is not left to the 500 catch-all
	@Test
	void reqFuncPrice7_givenAdviceClass_whenInspected_thenIntakeValidationExceptionIsMapped() throws Exception {
		var method = GlobalExceptionHandler.class.getDeclaredMethod("invalidIntake");
		var mapped = method.getAnnotation(org.springframework.web.bind.annotation.ExceptionHandler.class).value();
		assertThat(mapped).containsExactly(IntakeValidationException.class);
	}
}
