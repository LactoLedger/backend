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
import net.jqwik.api.constraints.IntRange;

/**
 * Property tests (jqwik) for the Ledger decrease over the whole DECIMAL(15,2) domain, with boundary values (amount equal
 * to the balance, one cent over it). They assert relations, not a copy of the implementation (REQ-FUNC-LEDGER.3, .4,
 * Invariant 4). Money is held in cents until the call under test.
 * Traceability (SRS Appendix F): TC-BB-LEDGER-04, TC-BB-LEDGER-06, TC-WB-LEDGER-03.
 */
class LedgerDecreasePropertyTest {

	private static final long MAX_CENTS = 999_999_999_999_999L;
	private static final long SMALL_CENTS = 1_000_000_000_000L;

	/** One step: INCREASE, DECREASE of a free amount, DECREASE of exactly the balance, DECREASE of balance + 1 cent. */
	enum Kind {
		INCREASE, DECREASE_FREE, DECREASE_EXACT, DECREASE_ONE_CENT_OVER
	}

	record Step(Kind kind, long cents) {
	}

	private static BigDecimal cents(long value) {
		return BigDecimal.valueOf(value, 2);
	}

	@Provide
	Arbitrary<BigDecimal> money() {
		return Arbitraries.longs().between(0, MAX_CENTS).map(LedgerDecreasePropertyTest::cents);
	}

	@Provide
	Arbitrary<BigDecimal> positiveMoney() {
		return Arbitraries.longs().between(1, MAX_CENTS).map(LedgerDecreasePropertyTest::cents);
	}

	@Provide
	Arbitrary<List<Step>> steps() {
		Arbitrary<Step> step = Arbitraries.of(Kind.values()).flatMap(
				kind -> Arbitraries.longs().between(1, SMALL_CENTS).map(cents -> new Step(kind, cents)));
		return step.list().ofMaxSize(40);
	}

	// Given any sequence of intake increases and disbursement decrease attempts, boundary attempts included
	// When each step is applied through LedgerArithmetic
	// Then the balance is >= 0 after every step, a rejected decrease leaves it unchanged, and the final balance is the
	//      sum of the accepted signed amounts
	@Property(tries = 500)
	void invariant4_givenAnySequence_whenApplied_thenNeverNegativeRejectedUnchangedAndSumMatches(
			@ForAll("steps") List<Step> steps) {
		BigDecimal balance = cents(0);
		BigDecimal acceptedSum = BigDecimal.ZERO;
		for (Step step : steps) {
			BigDecimal before = balance;
			// A rejected decrease below leaves `balance` as it was: nothing assigns to it on that path.
			BigDecimal amount = amountFor(step, balance);
			if (step.kind() == Kind.INCREASE) {
				balance = LedgerArithmetic.increase(balance, amount);
				acceptedSum = acceptedSum.add(amount);
			}
			else if (amount.signum() > 0 && !LedgerArithmetic.wouldGoNegative(balance, amount)) {
				balance = LedgerArithmetic.decrease(balance, amount);
				acceptedSum = acceptedSum.subtract(amount);
			}
			else if (amount.signum() > 0) {
				assertThatThrownBy(() -> LedgerArithmetic.decrease(before, amount))
						.isInstanceOf(InsufficientLedgerBalanceException.class);
			}
			assertThat(balance.signum()).isGreaterThanOrEqualTo(0);
		}
		assertThat(balance).isEqualByComparingTo(acceptedSum);
	}

	// Given any sequence of accepted increases and decreases
	// When the signed amounts are summed (the replay) and compared with the final balance
	// Then they match, and a stored balance changed by any non-zero delta (up or down) does not match
	@Property(tries = 500)
	void reqFuncLedger7_givenAnyAcceptedSequence_whenReplayed_thenSumEqualsBalanceAndAnyDeltaMismatches(
			@ForAll("steps") List<Step> steps, @ForAll @IntRange(min = 1, max = 100_000) int deltaCents) {
		BigDecimal balance = cents(0);
		BigDecimal replayed = BigDecimal.ZERO;
		for (Step step : steps) {
			BigDecimal amount = amountFor(step, balance);
			if (step.kind() == Kind.INCREASE) {
				balance = LedgerArithmetic.increase(balance, amount);
				replayed = replayed.add(amount);
			}
			else if (amount.signum() > 0 && !LedgerArithmetic.wouldGoNegative(balance, amount)) {
				balance = LedgerArithmetic.decrease(balance, amount);
				replayed = replayed.subtract(amount);
			}
		}
		assertThat(LedgerArithmetic.balancesMatch(replayed, balance)).isTrue();
		BigDecimal delta = cents(deltaCents);
		assertThat(LedgerArithmetic.balancesMatch(replayed, balance.add(delta))).isFalse();
		assertThat(LedgerArithmetic.balancesMatch(replayed.add(delta), balance)).isFalse();
	}

	private static BigDecimal amountFor(Step step, BigDecimal balance) {
		return switch (step.kind()) {
			case INCREASE, DECREASE_FREE -> cents(step.cents());
			case DECREASE_EXACT -> balance;
			case DECREASE_ONE_CENT_OVER -> balance.add(cents(1));
		};
	}

	// Given any valid balance and any valid positive amount
	// When the pre-check and the real decrease are compared
	// Then wouldGoNegative is true exactly when decrease throws InsufficientLedgerBalanceException
	@Property(tries = 1000)
	void reqFuncLedger4_givenAnyBalanceAndAmount_whenComparing_thenPreCheckAgreesWithDecrease(
			@ForAll("money") BigDecimal balance, @ForAll("positiveMoney") BigDecimal amount) {
		boolean rejected = false;
		try {
			LedgerArithmetic.decrease(balance, amount);
		}
		catch (InsufficientLedgerBalanceException insufficient) {
			rejected = true;
		}
		assertThat(LedgerArithmetic.wouldGoNegative(balance, amount)).isEqualTo(rejected);
	}

	// Given any balance, and an amount equal to it or one cent over it
	// When the pre-check and decrease run
	// Then equality is accepted down to exactly 0.00 and one cent over is rejected
	@Property(tries = 300)
	void reqFuncLedger4_givenBoundaryAmounts_whenDecreasing_thenEqualityAcceptedOneCentOverRejected(
			@ForAll("positiveMoney") BigDecimal balance) {
		// At the column maximum, balance + 1 cent is not a valid amount at all (it is rejected as invalid instead).
		net.jqwik.api.Assume.that(balance.compareTo(cents(MAX_CENTS)) < 0);
		assertThat(LedgerArithmetic.wouldGoNegative(balance, balance)).isFalse();
		assertThat(LedgerArithmetic.decrease(balance, balance)).isEqualTo(cents(0));
		BigDecimal oneCentOver = balance.add(cents(1));
		assertThat(LedgerArithmetic.wouldGoNegative(balance, oneCentOver)).isTrue();
		assertThatThrownBy(() -> LedgerArithmetic.decrease(balance, oneCentOver))
				.isInstanceOf(InsufficientLedgerBalanceException.class);
	}

	// Given any balance and amount whose sum fits the column
	// When the amount is added and then taken again
	// Then the original balance comes back, at scale 2
	@Property(tries = 1000)
	void reqFuncLedger3_givenIncreaseThenDecreaseOfSameAmount_whenApplied_thenOriginalBalance(
			@ForAll("money") BigDecimal balance, @ForAll("positiveMoney") BigDecimal amount) {
		net.jqwik.api.Assume.that(balance.add(amount).compareTo(cents(MAX_CENTS)) <= 0);
		BigDecimal back = LedgerArithmetic.decrease(LedgerArithmetic.increase(balance, amount), amount);
		assertThat(back).isEqualTo(balance);
	}

	// Given any amount with a non-zero third decimal, written with extra trailing zeros or not
	// When it is decreased
	// Then over-scale is rejected and trailing zeros are accepted at scale 2
	@Property(tries = 300)
	void reqFuncLedger3_givenScaleVariants_whenDecreasing_thenOnlyRealExtraDecimalsRejected(
			@ForAll("positiveMoney") BigDecimal amount, @ForAll @IntRange(min = 1, max = 9) int digit,
			@ForAll @IntRange(min = 0, max = 4) int extraZeros) {
		BigDecimal balance = cents(MAX_CENTS);
		BigDecimal overScale = amount.setScale(3).add(BigDecimal.valueOf(digit, 3));
		assertThatThrownBy(() -> LedgerArithmetic.decrease(balance, overScale))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(LedgerArithmetic.decrease(balance, amount.setScale(2 + extraZeros)))
				.isEqualTo(balance.subtract(amount));
	}
}
