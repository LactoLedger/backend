package lk.lactoledger.portal;

import java.util.List;

/**
 * The Farmer's own dashboard (REQ-FUNC-PORTAL.4): three trends, one point per month, oldest first. It holds this
 * Farmer's figures only: no Collection Center average, ranking, count of other Farmers or Ledger balance
 * (REQ-FUNC-PORTAL.5, REQ-FUNC-PDPA.10, Constraint 8a).
 */
public record DashboardView(List<VolumePoint> volumeTrend, List<QualityPoint> qualityTrend,
		List<EarningsPoint> earningsTrend) {

	@Override
	public String toString() {
		return "DashboardView";
	}
}
