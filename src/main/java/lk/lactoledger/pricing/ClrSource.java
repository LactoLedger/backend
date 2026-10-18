package lk.lactoledger.pricing;

import java.math.BigDecimal;

/**
 * TBD-01 seam (REQ-FUNC-PRICE.2): turns the entered Lactometer Reading into the CLR that Rule 2b needs. The engine may
 * not silently assume LR = CLR, so the assumption lives in one swappable implementation.
 */
public interface ClrSource {

	BigDecimal toClr(BigDecimal enteredLr);
}
