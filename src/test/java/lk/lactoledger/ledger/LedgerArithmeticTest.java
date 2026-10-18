package lk.lactoledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

/**
 * REQ-FUNC-LEDGER.2 (exact increase), REQ-FUNC-LEDGER.5 (all arithmetic in one pure class), Invariant 4 shape
 * (balance never negative). Plain JUnit: no Spring, no database. Fake values only.
 * Traceability (SRS Appendix F): TC-BB-LEDGER-02, TC-WB-LEDGER-01, TC-WB-LEDGER-04.
 */
class LedgerArithmeticTest {

	private static final BigDecimal MAX = new BigDecimal("9999999999999.99");

	private static BigDecimal d(String value) {
		return new BigDecimal(value);
	}

	// Given a balance of 500.00 and an amount of 125.50
	// When the increase is computed
	// Then the result is exactly 625.50
	@Test
	void reqFuncLedger2_givenBalanceAndAmount_whenIncreasing_thenExactSum() {
		assertThat(LedgerArithmetic.increase(d("500.00"), d("125.50"))).isEqualByComparingTo("625.50")
				.hasScaleOf(2);
	}

	// Given a zero amount (a zero payout is still an Intake)
	// When the increase is computed
	// Then the balance is unchanged
	@Test
	void reqFuncLedger2_givenZeroAmount_whenIncreasing_thenBalanceUnchanged() {
		assertThat(LedgerArithmetic.increase(d("42.10"), d("0.00"))).isEqualByComparingTo("42.10");
		assertThat(LedgerArithmetic.increase(d("0.00"), BigDecimal.ZERO)).isEqualByComparingTo("0.00")
				.hasScaleOf(2);
	}

	// Given inputs written with other scales (5, 5.5, 1E+2)
	// When the increase is computed
	// Then the result still has scale 2
	@Test
	void reqFuncLedger2_givenOtherScales_whenIncreasing_thenScaleIsTwo() {
		assertThat(LedgerArithmetic.increase(d("5"), d("5.5"))).isEqualTo(d("10.50"));
		assertThat(LedgerArithmetic.increase(d("0"), d("1E+2"))).isEqualTo(d("100.00"));
		assertThat(LedgerArithmetic.increase(d("1.50"), d("2.500"))).isEqualTo(d("4.00"));
	}

	// Given the balance 0.00 and the DECIMAL(15,2) maximum as amount, and the reverse
	// When the increase is computed
	// Then the maximum is reachable but not exceeded
	@Test
	void reqFuncLedger2_givenColumnMaximum_whenIncreasing_thenMaximumAllowedAndOneCentMoreRejected() {
		assertThat(LedgerArithmetic.increase(d("0.00"), MAX)).isEqualTo(MAX);
		assertThat(LedgerArithmetic.increase(MAX, d("0.00"))).isEqualTo(MAX);
		assertThatThrownBy(() -> LedgerArithmetic.increase(MAX, d("0.01")))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerArithmetic.BALANCE_OVERFLOW);
		assertThatThrownBy(() -> LedgerArithmetic.increase(d("9999999999999.00"), d("1.00")))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerArithmetic.BALANCE_OVERFLOW);
	}

	// Given an invalid amount (null, negative, more than 2 decimals, too large, huge exponent)
	// When the increase is computed
	// Then it is rejected with the fixed message, which echoes no value
	@Test
	void reqFuncLedger2_givenInvalidAmount_whenIncreasing_thenFixedMessage() {
		BigDecimal[] invalid = { null, d("-0.01"), d("-1"), d("1.005"), d("0.001"), d("10000000000000.00"),
				d("1E+13"), d("1E+1000000"), d("-1E+1000000") };
		for (BigDecimal amount : invalid) {
			assertThatThrownBy(() -> LedgerArithmetic.increase(d("1.00"), amount))
					.isInstanceOf(IllegalArgumentException.class).hasMessage(LedgerArithmetic.INVALID_AMOUNT);
		}
		assertThat(LedgerArithmetic.INVALID_AMOUNT).doesNotContainPattern("\\d{3}");
	}

	// Given the largest valid amounts just inside the limits
	// When they are normalised
	// Then they are accepted at scale 2
	@Test
	void reqFuncLedger2_givenBoundaryAmounts_whenNormalising_thenAccepted() {
		assertThat(LedgerArithmetic.normaliseAmount(MAX)).isEqualTo(MAX);
		assertThat(LedgerArithmetic.normaliseAmount(d("9.9E+12"))).isEqualTo(d("9900000000000.00"));
		assertThat(LedgerArithmetic.normaliseAmount(d("0.10"))).isEqualTo(d("0.10"));
		assertThat(LedgerArithmetic.normaliseAmount(d("2.50"))).isEqualTo(d("2.50"));
		assertThat(LedgerArithmetic.normaliseAmount(d("0.000"))).isEqualTo(d("0.00"));
	}

	// Given an invalid stored balance (null, negative, over scale, too large)
	// When the increase is computed
	// Then it fails as an illegal state with the fixed message
	@Test
	void reqFuncLedger2_givenInvalidBalance_whenIncreasing_thenIllegalState() {
		BigDecimal[] invalid = { null, d("-0.01"), d("0.001"), d("10000000000000.00"), d("1E+1000000") };
		for (BigDecimal balance : invalid) {
			assertThatThrownBy(() -> LedgerArithmetic.increase(balance, d("1.00")))
					.isInstanceOf(IllegalStateException.class).hasMessage(LedgerArithmetic.INVALID_BALANCE);
		}
	}
}
