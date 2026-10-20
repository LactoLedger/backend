package lk.lactoledger.ledger;

import java.math.BigDecimal;

/** The replayed sum of a Farmer's ledger entries and the stored balance, read in one statement. Prints no balance. */
public record LedgerBalances(BigDecimal replayed, BigDecimal stored) {

	@Override
	public String toString() {
		return "LedgerBalances";
	}
}
