package lk.lactoledger.pricing;

import java.math.BigDecimal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Default {@link ClrSource} pending TBD-01: the entered value is used as the CLR unchanged, and each use is logged at
 * DEBUG so the assumption stays visible (REQ-FUNC-PRICE.2). The log line carries no measurement value.
 */
public class LrTreatedAsClr implements ClrSource {

	private static final Logger log = LoggerFactory.getLogger(LrTreatedAsClr.class);

	@Override
	public BigDecimal toClr(BigDecimal enteredLr) {
		log.debug("Entered lactometer reading treated as CLR, pending TBD-01");
		return enteredLr;
	}
}
