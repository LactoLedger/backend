package lk.lactoledger.notification;

import org.springframework.stereotype.Component;

/**
 * One gateway attempt, no retry (REQ-FUNC-SMS.7).
 * TBD-09: retry, backoff and dead-letter will replace this class; nothing else changes.
 */
@Component
public class SingleAttemptDispatchPolicy implements SmsDispatchPolicy {

	private final SmsGatewayClient client;

	public SingleAttemptDispatchPolicy(SmsGatewayClient client) {
		this.client = client;
	}

	@Override
	public SmsDispatchResult dispatch(String mobileNumber, String message) {
		return client.send(mobileNumber, message);
	}
}
