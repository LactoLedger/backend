package lk.lactoledger.ledger;

import java.math.BigDecimal;

/**
 * A Farmer's current Ledger balance and nothing else (REQ-FUNC-LEDGER.1; data minimization). The balance is a JSON
 * number at scale 2, like the other money values. toString prints no id and no balance.
 */
public record LedgerBalanceView(String farmerId, BigDecimal balance) {

	@Override
	public String toString() {
		return "LedgerBalanceView";
	}
}
