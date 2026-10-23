package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The gateway outcome (REQ-FUNC-SMS.7). */
class SmsDispatchResultTest {

	// Given a failure with a long body that holds a number
	// When printed and its detail read
	// Then toString shows the outcome only and the detail is cut to 500 characters
	@Test
	void reqFuncSms7_givenLongFailureBody_whenPrintedAndRead_thenOutcomeOnlyAndTruncated() {
		String body = "94771234567".repeat(100);

		SmsDispatchResult failure = SmsDispatchResult.failure(body);

		assertThat(failure.toString()).doesNotContain("9477").contains("failure");
		assertThat(failure.detail()).hasSize(500).isEqualTo(body.substring(0, 500));
		assertThat(failure.isSuccess()).isFalse();
		assertThat(SmsDispatchResult.success().isSuccess()).isTrue();
		assertThat(SmsDispatchResult.success().toString()).contains("success");
		assertThat(SmsDispatchResult.failure(null).detail()).isEmpty();
	}
}
