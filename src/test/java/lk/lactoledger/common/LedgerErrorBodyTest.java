package lk.lactoledger.common;

import static org.assertj.core.api.Assertions.assertThat;

import lk.lactoledger.ledger.InsufficientLedgerBalanceException;
import lk.lactoledger.ledger.UnsupportedLedgerMutationException;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;

/**
 * REQ-FUNC-LEDGER.4 and .6: the handler mappings for the Ledger exceptions. Plain JUnit, no Spring context.
 * Traceability (SRS Appendix F): TC-BB-LEDGER-04, TC-BB-LEDGER-05.
 */
class LedgerErrorBodyTest {

	// Given the exception the Ledger throws for a Disbursement larger than the balance
	// When the global handler maps it
	// Then 409 with the standard envelope and exactly the SRS error text
	@Test
	void reqFuncLedger4_givenInsufficientBalance_whenHandled_then409ExactEnvelope() {
		ResponseEntity<ApiResponse<Void>> response = new GlobalExceptionHandler().insufficientLedgerBalance();

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
		assertThat(response.getBody()).isEqualTo(new ApiResponse<Void>(false, null,
				"Disbursement amount exceeds available Ledger balance", null));
		assertThat(new InsufficientLedgerBalanceException().getMessage())
				.isEqualTo("Disbursement amount exceeds available Ledger balance");
	}

	// Given the exception for a Ledger mutation that is not an Intake or a CONFIRMED Disbursement
	// When the global handler maps it
	// Then 403 (an assumption: the SRS gives no status) with the standard envelope and exactly the SRS error text
	@Test
	void reqFuncLedger6_givenUnsupportedMutation_whenHandled_then403ExactEnvelope() {
		ResponseEntity<ApiResponse<Void>> response = new GlobalExceptionHandler().unauthorizedLedgerMutation();

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
		assertThat(response.getBody())
				.isEqualTo(new ApiResponse<Void>(false, null, "Unauthorized ledger mutation event", null));
		assertThat(new UnsupportedLedgerMutationException().getMessage())
				.isEqualTo("Unauthorized ledger mutation event");
	}

	// Given the two handler methods
	// When their @ExceptionHandler declarations are read
	// Then both exceptions are mapped, so neither falls to the 500 catch-all
	@Test
	void reqFuncLedger6_givenAdviceClass_whenInspected_thenBothLedgerExceptionsAreMapped() throws Exception {
		var insufficient = GlobalExceptionHandler.class.getDeclaredMethod("insufficientLedgerBalance");
		var unauthorized = GlobalExceptionHandler.class.getDeclaredMethod("unauthorizedLedgerMutation");
		assertThat(insufficient.getAnnotation(ExceptionHandler.class).value())
				.containsExactly(InsufficientLedgerBalanceException.class);
		assertThat(unauthorized.getAnnotation(ExceptionHandler.class).value())
				.containsExactly(UnsupportedLedgerMutationException.class);
	}
}
