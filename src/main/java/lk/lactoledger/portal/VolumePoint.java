package lk.lactoledger.portal;

import java.math.BigDecimal;

/** One month of the volume trend (REQ-FUNC-PORTAL.4): the Farmer's own total in liters, scale 2. */
public record VolumePoint(String month, BigDecimal totalVolumeLiters) {

	@Override
	public String toString() {
		return "VolumePoint";
	}
}
