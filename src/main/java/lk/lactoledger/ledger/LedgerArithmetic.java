package lk.lactoledger.ledger;

import java.math.BigDecimal;

/**
 * All Ledger balance arithmetic, in one pure class (REQ-FUNC-LEDGER.5, ADR-0007 L6). Money is BigDecimal at scale 2
 * and must fit DECIMAL(15,2): at most 13 integer digits. Messages are fixed and echo no value.
 */
final class LedgerArithmetic {

	static final int SCALE = 2;
	/** DECIMAL(15,2) holds 15 digits in total, two of them after the point. */
	static final int MAX_INTEGER_DIGITS = 13;
	static final String INVALID_AMOUNT = "Amount must be a non-negative number with at most 2 decimals that fits DECIMAL(15,2)";
	static final String INVALID_BALANCE = "Stored balance is not a valid Ledger balance";
	static final String BALANCE_OVERFLOW = "Resulting balance does not fit DECIMAL(15,2)";
	static final String INVALID_DECREASE_AMOUNT = "Amount must be a positive number with at most 2 decimals that fits DECIMAL(15,2)";

	private LedgerArithmetic() {
	}

	/**
	 * The balance after an INTAKE_INCREASE of {@code amount} (REQ-FUNC-LEDGER.2). The result has scale 2.
	 *
	 * @throws IllegalArgumentException when the amount is null, negative, has more than 2 decimals or does not fit
	 * @throws IllegalStateException when the balance is not a valid stored balance, or the result does not fit
	 */
	static BigDecimal increase(BigDecimal balance, BigDecimal amount) {
		BigDecimal validAmount = normaliseAmount(amount);
		BigDecimal validBalance = normaliseBalance(balance);
		BigDecimal result = validBalance.add(validAmount);
		if (!fitsColumn(result)) {
			throw new IllegalStateException(BALANCE_OVERFLOW);
		}
		return result;
	}

	/**
	 * The balance after a DISBURSEMENT_DECREASE of {@code amount} (REQ-FUNC-LEDGER.3, .4). The result has scale 2 and
	 * is never negative: reaching exactly zero is allowed.
	 *
	 * @throws IllegalArgumentException when the amount is null, zero, negative, has more than 2 decimals or does not fit
	 * @throws IllegalStateException when the balance is not a valid stored balance
	 * @throws InsufficientLedgerBalanceException when the amount is greater than the balance
	 */
	static BigDecimal decrease(BigDecimal balance, BigDecimal amount) {
		BigDecimal validAmount = normaliseDecreaseAmount(amount);
		BigDecimal validBalance = normaliseBalance(balance);
		if (wouldGoNegative(validBalance, validAmount)) {
			throw new InsufficientLedgerBalanceException();
		}
		return validBalance.subtract(validAmount);
	}

	/**
	 * Whether taking {@code amount} from {@code balance} would leave less than zero. The only balance comparison in
	 * the code base (REQ-FUNC-LEDGER.5): the creation-time pre-check and the real decrease both use it. Both
	 * arguments must already be valid.
	 */
	static boolean wouldGoNegative(BigDecimal balance, BigDecimal amount) {
		return balance.compareTo(amount) < 0;
	}

	/**
	 * Whether the replayed history sum equals the stored balance, whatever scale each is written in. The only such
	 * comparison in the code base (REQ-FUNC-LEDGER.5, .7). The stored balance must be a valid balance; the replayed sum
	 * only needs to be a number with at most 2 decimals, because a negative or oversized sum is exactly the divergence
	 * an audit exists to report, not an error.
	 *
	 * @throws IllegalStateException when either value is null, has more than 2 decimals, or the stored one is invalid
	 */
	static boolean balancesMatch(BigDecimal replayed, BigDecimal stored) {
		return atScaleTwo(replayed).compareTo(normaliseBalance(stored)) == 0;
	}

	/** The value at scale 2 without any range check, or IllegalStateException when null or over-scale. */
	static BigDecimal atScaleTwo(BigDecimal value) {
		if (value == null) {
			throw new IllegalStateException(INVALID_BALANCE);
		}
		try {
			return value.setScale(SCALE);
		}
		catch (ArithmeticException tooManyDecimals) {
			throw new IllegalStateException(INVALID_BALANCE);
		}
	}

	/** The amount at scale 2, or IllegalArgumentException when it is not a valid decrease amount (zero is not). */
	static BigDecimal normaliseDecreaseAmount(BigDecimal amount) {
		if (amount == null || amount.signum() <= 0) {
			throw new IllegalArgumentException(INVALID_DECREASE_AMOUNT);
		}
		try {
			return normaliseAmount(amount);
		}
		catch (IllegalArgumentException invalid) {
			throw new IllegalArgumentException(INVALID_DECREASE_AMOUNT);
		}
	}

	/** The amount at scale 2, or IllegalArgumentException when it is not a valid increase amount (zero is valid). */
	static BigDecimal normaliseAmount(BigDecimal amount) {
		if (amount == null || amount.signum() < 0 || !fitsColumn(amount)) {
			throw new IllegalArgumentException(INVALID_AMOUNT);
		}
		try {
			return amount.setScale(SCALE);
		}
		catch (ArithmeticException tooManyDecimals) {
			throw new IllegalArgumentException(INVALID_AMOUNT);
		}
	}

	/** The stored balance at scale 2, or IllegalStateException when it is not a valid Ledger balance. */
	static BigDecimal normaliseBalance(BigDecimal balance) {
		if (balance == null || balance.signum() < 0 || !fitsColumn(balance)) {
			throw new IllegalStateException(INVALID_BALANCE);
		}
		try {
			return balance.setScale(SCALE);
		}
		catch (ArithmeticException tooManyDecimals) {
			throw new IllegalStateException(INVALID_BALANCE);
		}
	}

	/** Checked on precision and scale, so a huge exponent is rejected before anything is rescaled. */
	private static boolean fitsColumn(BigDecimal value) {
		return value.precision() - value.scale() <= MAX_INTEGER_DIGITS;
	}
}
