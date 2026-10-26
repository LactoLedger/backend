package lk.lactoledger.ledger;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One Ledger entry as the ACCESS export of a Data Subject request shows it (ADR-0015 D6, D13): the event type, the signed
 * amount, the resulting balance and the source. Read-only. Prints only its class name.
 */
public record LedgerEntryRow(String ledgerEntryId, String eventType, BigDecimal amount, BigDecimal resultingBalance,
		String sourceIntakeId, String sourceDisbursementId, LocalDateTime createdAt) {

	@Override
	public String toString() {
		return "LedgerEntryRow";
	}
}
