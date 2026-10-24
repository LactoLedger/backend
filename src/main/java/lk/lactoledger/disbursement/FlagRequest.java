package lk.lactoledger.disbursement;

/**
 * The body of POST /api/v1/disbursements/:id/flag (SRS 4.3.4). Only the reason is bound; the status is never client
 * input. toString prints no reason.
 */
public record FlagRequest(String reason) {

	@Override
	public String toString() {
		return "FlagRequest";
	}
}
