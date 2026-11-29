package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpResponse;

/**
 * The deadline of the textit.biz client closes the response when the call outlives its bound (REQ-FUNC-SMS.7). The wire
 * tests end at the JDK read timeout before the deadline fires, so the nested class is driven directly here.
 */
class TextitDeadlineTest {

	private static final class CountingResponse extends MockClientHttpResponse {

		final AtomicInteger closed = new AtomicInteger();

		CountingResponse() {
			super(new byte[0], HttpStatus.OK);
		}

		@Override
		public void close() {
			closed.incrementAndGet();
		}
	}

	private static Object newDeadline() throws Exception {
		Class<?> type = Class.forName("lk.lactoledger.notification.TextitSmsGatewayClient$Deadline");
		Constructor<?> constructor = type.getDeclaredConstructor();
		constructor.setAccessible(true);
		return constructor.newInstance();
	}

	private static Object call(Object deadline, String name, Class<?>[] types, Object... args) throws Exception {
		Method method = deadline.getClass().getDeclaredMethod(name, types);
		method.setAccessible(true);
		return method.invoke(deadline, args);
	}

	// Given a deadline with an attached response
	// When it expires
	// Then the response is closed and the deadline reports expired
	@Test
	void givenAttachedResponse_whenExpired_thenResponseClosed() throws Exception {
		Object deadline = newDeadline();
		CountingResponse response = new CountingResponse();
		call(deadline, "attach", new Class<?>[] { org.springframework.http.client.ClientHttpResponse.class }, response);

		call(deadline, "expire", new Class<?>[0]);

		assertThat(response.closed).hasValue(1);
		assertThat(call(deadline, "isExpired", new Class<?>[0])).isEqualTo(true);
	}

	// Given a deadline that expires before any response is attached
	// When it expires, and a response is attached afterwards
	// Then expiry alone closes nothing, and the late response is closed on attach
	@Test
	void givenExpiryBeforeAttach_whenAttached_thenLateResponseClosed() throws Exception {
		Object deadline = newDeadline();
		CountingResponse response = new CountingResponse();

		call(deadline, "expire", new Class<?>[0]);
		assertThat(response.closed).hasValue(0);
		call(deadline, "attach", new Class<?>[] { org.springframework.http.client.ClientHttpResponse.class }, response);

		assertThat(response.closed).hasValue(1);
	}

	// Given a deadline that has not expired
	// When a response is attached
	// Then it stays open and the deadline reports not expired
	@Test
	void givenLiveDeadline_whenAttached_thenResponseStaysOpen() throws Exception {
		Object deadline = newDeadline();
		CountingResponse response = new CountingResponse();

		call(deadline, "attach", new Class<?>[] { org.springframework.http.client.ClientHttpResponse.class }, response);

		assertThat(response.closed).hasValue(0);
		assertThat(call(deadline, "isExpired", new Class<?>[0])).isEqualTo(false);
	}
}
