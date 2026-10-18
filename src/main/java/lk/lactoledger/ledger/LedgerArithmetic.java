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

	private static BigDecimal normaliseBalance(BigDecimal balance) {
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
