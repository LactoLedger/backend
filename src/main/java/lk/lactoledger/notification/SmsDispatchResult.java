package lk.lactoledger.notification;

/**
 * Outcome of one gateway attempt (REQ-FUNC-SMS.7). A failure keeps the raw gateway body, truncated, for the caller
 * to store; {@link #toString()} never prints it, because the detail may echo a number or message.
 */
public final class SmsDispatchResult {

	/** Longest failure detail kept. */
	public static final int MAX_DETAIL_LENGTH = 500;

	private static final SmsDispatchResult SUCCESS = new SmsDispatchResult(true, "");

	private final boolean success;
	private final String detail;

	private SmsDispatchResult(boolean success, String detail) {
		this.success = success;
		this.detail = detail;
	}

	public static SmsDispatchResult success() {
		return SUCCESS;
	}

	/** A null body becomes empty; anything longer than 500 characters is cut. */
	public static SmsDispatchResult failure(String rawBody) {
		String body = rawBody == null ? "" : rawBody;
		return new SmsDispatchResult(false,
				body.length() > MAX_DETAIL_LENGTH ? body.substring(0, MAX_DETAIL_LENGTH) : body);
	}

	public boolean isSuccess() {
		return success;
	}

	/** Empty for a success. */
	public String detail() {
		return detail;
	}

	/** Prints the outcome only, never the detail. */
	@Override
	public String toString() {
		return success ? "SmsDispatchResult[success]" : "SmsDispatchResult[failure]";
	}
}
