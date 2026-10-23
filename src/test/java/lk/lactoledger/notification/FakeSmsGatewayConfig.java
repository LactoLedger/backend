package lk.lactoledger.notification;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Replaces the Notify.lk client in every integration test: real HTTP never leaves the test JVM. */
@TestConfiguration
public class FakeSmsGatewayConfig {

	@Bean
	@Primary
	public FakeSmsGatewayClient fakeSmsGatewayClient() {
		return new FakeSmsGatewayClient();
	}

	/** Records every call; the next calls succeed, fail, throw or block until released. */
	public static class FakeSmsGatewayClient implements SmsGatewayClient {

		public record Call(String mobileNumber, String message) {
		}

		private enum Mode {
			SUCCEED, FAIL, THROW, BLOCK
		}

		private final List<Call> calls = Collections.synchronizedList(new ArrayList<>());
		private volatile Mode mode = Mode.SUCCEED;
		private volatile CountDownLatch entered = new CountDownLatch(1);
		private volatile CountDownLatch gate = new CountDownLatch(0);

		@Override
		public SmsDispatchResult send(String mobileNumber, String message) {
			calls.add(new Call(mobileNumber, message));
			return switch (mode) {
				case SUCCEED -> SmsDispatchResult.success();
				case FAIL -> SmsDispatchResult.failure("fake failure");
				case THROW -> throw new IllegalStateException("fake gateway exception");
				case BLOCK -> blockUntilReleased();
			};
		}

		private SmsDispatchResult blockUntilReleased() {
			entered.countDown();
			try {
				gate.await(60, TimeUnit.SECONDS);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return SmsDispatchResult.success();
		}

		public void reset() {
			release();
			calls.clear();
			mode = Mode.SUCCEED;
			entered = new CountDownLatch(1);
		}

		public void succeed() {
			mode = Mode.SUCCEED;
		}

		public void fail() {
			mode = Mode.FAIL;
		}

		public void throwing() {
			mode = Mode.THROW;
		}

		/** The next calls block until {@link #release()}. */
		public void block() {
			gate = new CountDownLatch(1);
			entered = new CountDownLatch(1);
			mode = Mode.BLOCK;
		}

		public void release() {
			gate.countDown();
			mode = Mode.SUCCEED;
		}

		public boolean awaitEntered() throws InterruptedException {
			return entered.await(30, TimeUnit.SECONDS);
		}

		public List<Call> calls() {
			synchronized (calls) {
				return List.copyOf(calls);
			}
		}

		public int callCount() {
			return calls.size();
		}
	}
}
