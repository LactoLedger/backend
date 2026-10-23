package lk.lactoledger.notification;

/**
 * The single seam to an SMS gateway (SRS 4.4, Component 5). Callers depend on this interface only, never on a
 * gateway class.
 * <p>
 * TBD-09 and TBD-14 (SRS Appendix G) are isolated behind this seam: the retry policy and the gateway's failure
 * schema may change without touching callers.
 */
public interface SmsGatewayClient {

	/**
	 * Makes exactly one attempt to send the message. Never throws for gateway, network or parse failures
	 * (REQ-FUNC-SMS.7): those come back as a failure result.
	 *
	 * @param mobileNumber a stored Farmer mobile number, in any of the formats the Farmer table accepts
	 * @param message plain ASCII text, at most 621 characters (SRS 4.4)
	 */
	SmsDispatchResult send(String mobileNumber, String message);
}
