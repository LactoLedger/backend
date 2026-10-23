package lk.lactoledger.notification;

/**
 * How one SMS is dispatched. TBD-09 (SRS Appendix G) is open: the retry policy is not decided, so this is the seam
 * where it will go. Callers depend on this interface, never on the gateway client.
 */
public interface SmsDispatchPolicy {

	SmsDispatchResult dispatch(String mobileNumber, String message);
}
