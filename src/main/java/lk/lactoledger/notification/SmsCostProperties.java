package lk.lactoledger.notification;

import java.math.BigDecimal;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The per-message rate used to estimate SMS cost (REQ-FUNC-PDPA.7, Constraint 6). Not a secret, so it has a default.
 * ASSUMPTION (ADR-0015 D28): the SRS says "approximately LKR 0.90 per SMS (Notify.lk basic plan)"; the exact current
 * rate is a placeholder to confirm (TBD-37). Estimation only: nothing here changes SMS dispatch.
 *
 * @param costPerMessageLkr the rate in LKR, from SMS_COST_PER_MESSAGE_LKR; must be above zero
 */
@ConfigurationProperties("lactoledger.sms")
public record SmsCostProperties(BigDecimal costPerMessageLkr) {

	/** Approximately LKR 0.90 per SMS (REQ-FUNC-PDPA.7). */
	public static final BigDecimal DEFAULT_COST_PER_MESSAGE_LKR = new BigDecimal("0.90");

	public SmsCostProperties {
		if (costPerMessageLkr == null) {
			costPerMessageLkr = DEFAULT_COST_PER_MESSAGE_LKR;
		}
		if (costPerMessageLkr.signum() <= 0) {
			throw new IllegalStateException(
					"lactoledger.sms.cost-per-message-lkr (SMS_COST_PER_MESSAGE_LKR) must be above zero");
		}
	}
}
