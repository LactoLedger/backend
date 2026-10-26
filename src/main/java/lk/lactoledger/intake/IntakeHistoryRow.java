package lk.lactoledger.intake;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One Milk Intake Record of a Farmer as the ACCESS export of a Data Subject request shows it (ADR-0015 D6). The LR keeps
 * its label (TBD-01). Prints only its class name.
 */
public record IntakeHistoryRow(String intakeId, BigDecimal volumeLiters, BigDecimal lr, BigDecimal fatPercent,
		BigDecimal snfPercent, BigDecimal nfValue, BigDecimal payoutAmount, LocalDateTime intakeTimestamp) {

	@Override
	public String toString() {
		return "IntakeHistoryRow";
	}
}
