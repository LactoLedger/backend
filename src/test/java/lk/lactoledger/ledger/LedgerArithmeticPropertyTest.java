package lk.lactoledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Property tests (jqwik) for the Ledger arithmetic over the whole DECIMAL(15,2) domain, 0.00 and the maximum
 * included. They assert relations, not a copy of the implementation (REQ-FUNC-LEDGER.1, .2, .7; Invariant 4 shape).
 * Traceability (SRS Appendix F): TC-BB-LEDGER-01, TC-BB-LEDGER-02.
 */
class LedgerArithmeticPropertyTest {

	private static final long MAX_CENTS = 999_999_999_999_999L;

	private static BigDecimal cents(long value) {
		return BigDecimal.valueOf(value, 2);
	}

	@Provide
	Arbitrary<BigDecimal> money() {
		return Arbitraries.longs().between(0, MAX_CENTS)
				.map(LedgerArithmeticPropertyTest::cents);
	}

	/** Both above half the maximum, so any two of them overflow the column. */
	@Provide
	Arbitrary<BigDecimal> highMoney() {
		return Arbitraries.longs().between(MAX_CENTS / 2 + 1, MAX_CENTS).map(LedgerArithmeticPropertyTest::cents);
	}

	@Provide
	Arbitrary<BigDecimal> smallMoney() {
		return Arbitraries.longs().between(0, 1_000_000_000_000L).map(LedgerArithmeticPropertyTest::cents);
	}

	@Provide
	Arbitrary<List<BigDecimal>> amountSequences() {
		return smallMoney().list().ofMaxSize(40);
	}

	// Given any balance and amount whose sum fits the column
	// When the increase is computed
	// Then it is the exact sum, never below the balance, never negative, and at scale 2
	@Property(tries = 1000)
	void reqFuncLedger2_givenAnyFittingPair_whenIncreasing_thenExactNonDecreasingNonNegativeScaleTwo(
			@ForAll("money") BigDecimal balance, @ForAll("money") BigDecimal amount) {
		net.jqwik.api.Assume.that(balance.add(amount).compareTo(cents(MAX_CENTS)) <= 0);
		BigDecimal result = LedgerArithmetic.increase(balance, amount);
		assertThat(result.subtract(balance)).isEqualByComparingTo(amount);
		assertThat(result).isGreaterThanOrEqualTo(balance);
		assertThat(result.signum()).isGreaterThanOrEqualTo(0);
		assertThat(result.scale()).isEqualTo(2);
	}

	// Given any balance and amount whose sum exceeds the column
	// When the increase is computed
	// Then it fails and nothing is returned
	@Property(tries = 500)
	void reqFuncLedger2_givenOverflowingPair_whenIncreasing_thenRejected(@ForAll("highMoney") BigDecimal balance,
			@ForAll("highMoney") BigDecimal amount) {
		assertThatThrownBy(() -> LedgerArithmetic.increase(balance, amount))
				.isInstanceOf(IllegalStateException.class);
	}

	// Given any sequence of valid amounts from a zero balance
	// When they are folded one by one
	// Then the final balance is their sum and every intermediate balance is >= 0 and never lower than the one before
	@Property(tries = 300)
	void invariant4_givenAnySequenceOfAmounts_whenFolding_thenSumAndEveryIntermediateNonNegative(
			@ForAll("amountSequences") List<BigDecimal> amounts) {
		BigDecimal balance = cents(0);
		BigDecimal sum = BigDecimal.ZERO;
		for (BigDecimal amount : amounts) {
			BigDecimal next = LedgerArithmetic.increase(balance, amount);
			assertThat(next.signum()).isGreaterThanOrEqualTo(0);
			assertThat(next).isGreaterThanOrEqualTo(balance);
			balance = next;
			sum = sum.add(amount);
		}
		assertThat(balance).isEqualByComparingTo(sum);
	}

	// Given any negative amount
	// When the increase is computed
	// Then it is rejected
	@Property(tries = 300)
	void reqFuncLedger2_givenAnyNegativeAmount_whenIncreasing_thenRejected(@ForAll("money") BigDecimal balance,
			@ForAll("money") BigDecimal magnitude) {
		net.jqwik.api.Assume.that(magnitude.signum() > 0);
		assertThatThrownBy(() -> LedgerArithmetic.increase(balance, magnitude.negate()))
				.isInstanceOf(IllegalArgumentException.class);
	}

	// Given any amount with a non-zero third decimal
	// When the increase is computed
	// Then it is rejected
	@Property(tries = 300)
	void reqFuncLedger2_givenOverScaleAmount_whenIncreasing_thenRejected(@ForAll("smallMoney") BigDecimal base,
			@ForAll @net.jqwik.api.constraints.IntRange(min = 1, max = 9) int digit) {
		BigDecimal overScale = base.add(BigDecimal.valueOf(digit, 3));
		assertThatThrownBy(() -> LedgerArithmetic.increase(cents(0), overScale))
				.isInstanceOf(IllegalArgumentException.class);
	}

	// Given any valid stored balance, however its scale is written
	// When it is normalised for the balance read
	// Then the value is numerically unchanged and the scale is 2
	@Property(tries = 300)
	void reqFuncLedger1_givenAnyStoredBalance_whenNormalising_thenSameValueScaleTwo(
			@ForAll("money") BigDecimal balance,
			@ForAll @net.jqwik.api.constraints.IntRange(min = 0, max = 4) int extraZeros) {
		BigDecimal normalised = LedgerArithmetic.normaliseBalance(balance.setScale(2 + extraZeros));
		assertThat(normalised).isEqualByComparingTo(balance);
		assertThat(normalised.scale()).isEqualTo(2);
	}

	// Given any amount, however it is written (extra trailing zeros)
	// When it is normalised
	// Then the value is unchanged and the scale is 2
	@Property(tries = 300)
	void reqFuncLedger2_givenTrailingZeros_whenNormalising_thenSameValueScaleTwo(@ForAll("money") BigDecimal amount,
			@ForAll @net.jqwik.api.constraints.IntRange(min = 0, max = 4) int extraZeros) {
		BigDecimal written = amount.setScale(2 + extraZeros);
		BigDecimal normalised = LedgerArithmetic.normaliseAmount(written);
		assertThat(normalised).isEqualByComparingTo(amount);
		assertThat(normalised.scale()).isEqualTo(2);
	}
}
