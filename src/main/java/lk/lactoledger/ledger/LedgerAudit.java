package lk.lactoledger.ledger;

import java.math.BigDecimal;

/**
 * The result of replaying a Farmer's Ledger history from zero (REQ-FUNC-LEDGER.7) next to the stored balance.
 * Decimals are JSON numbers at scale 2, like the other money values. toString prints no balance.
 */
public record LedgerAudit(BigDecimal replayedBalance, BigDecimal storedBalance, boolean consistent) {

	@Override
	public String toString() {
		return "LedgerAudit";
	}
}
