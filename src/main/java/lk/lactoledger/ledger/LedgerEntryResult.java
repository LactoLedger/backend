package lk.lactoledger.ledger;

import java.math.BigDecimal;

/** The appended ledger_entry and the balance it produced. toString prints no id and no balance. */
public record LedgerEntryResult(String ledgerEntryId, BigDecimal resultingBalance) {

	@Override
	public String toString() {
		return "LedgerEntryResult";
	}
}
