package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

/** TBD-09: the policy is one attempt today. */
class SingleAttemptDispatchPolicyTest {

	// Given a gateway client that fails
	// When the policy dispatches
	// Then the client is called exactly once and its result is returned unchanged
	@Test
	void reqFuncSms7_givenFailingClient_whenDispatched_thenOneCallAndSameResult() {
		SmsGatewayClient client = mock(SmsGatewayClient.class);
		SmsDispatchResult failure = SmsDispatchResult.failure("nope");
		when(client.send("0771234567", "hi")).thenReturn(failure);

		SmsDispatchResult result = new SingleAttemptDispatchPolicy(client).dispatch("0771234567", "hi");

		assertThat(result).isSameAs(failure);
		verify(client).send("0771234567", "hi");
		verifyNoMoreInteractions(client);
	}
}
