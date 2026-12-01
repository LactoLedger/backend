package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;

import lk.lactoledger.collectioncenter.DisbursementFrequency;

import org.junit.jupiter.api.Test;

/** The request hash of a Disbursement idempotency key (ADR-0022). Fake values only. */
class DisbursementFingerprintTest {

	private static DisbursementRequest request(String farmer, DisbursementMethod method, String amount, LocalDate date,
			DisbursementFrequency frequency) {
		return new DisbursementRequest(farmer, method, new BigDecimal(amount), date, frequency);
	}

	private static String hash(DisbursementRequest request) {
		return DisbursementFingerprint.of(request, request.amount());
	}

	private static DisbursementRequest base() {
		return request("farmer-1", DisbursementMethod.CASH, "10", LocalDate.of(2026, 10, 24),
				DisbursementFrequency.MONTHLY);
	}

	// Given the amounts 10 and 10.00
	// When hashing
	// Then the hashes are equal and are 64 hex characters
	@Test
	void reqFuncDisb1_givenSameAmountDifferentScale_whenHashing_thenEqual() {
		DisbursementRequest ten = base();
		DisbursementRequest tenScaled = request("farmer-1", DisbursementMethod.CASH, "10.00",
				LocalDate.of(2026, 10, 24), DisbursementFrequency.MONTHLY);

		assertThat(hash(ten)).isEqualTo(hash(tenScaled)).hasSize(64).matches("[0-9a-f]{64}");
	}

	// Given a request
	// When any single field changes
	// Then the hash changes
	@Test
	void reqFuncDisb1_givenOneFieldChanged_whenHashing_thenDifferent() {
		String original = hash(base());

		assertThat(hash(request("farmer-2", DisbursementMethod.CASH, "10", LocalDate.of(2026, 10, 24),
				DisbursementFrequency.MONTHLY))).isNotEqualTo(original);
		assertThat(hash(request("farmer-1", DisbursementMethod.BANK, "10", LocalDate.of(2026, 10, 24),
				DisbursementFrequency.MONTHLY))).isNotEqualTo(original);
		assertThat(hash(request("farmer-1", DisbursementMethod.CASH, "11", LocalDate.of(2026, 10, 24),
				DisbursementFrequency.MONTHLY))).isNotEqualTo(original);
		assertThat(hash(request("farmer-1", DisbursementMethod.CASH, "10", LocalDate.of(2026, 10, 25),
				DisbursementFrequency.MONTHLY))).isNotEqualTo(original);
		assertThat(hash(request("farmer-1", DisbursementMethod.CASH, "10", LocalDate.of(2026, 10, 24),
				DisbursementFrequency.WEEKLY))).isNotEqualTo(original);
	}
}
