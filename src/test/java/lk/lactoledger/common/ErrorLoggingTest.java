package lk.lactoledger.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The message-free copy of an exception keeps class names and stack frames, never a message. */
class ErrorLoggingTest {

	private static int depthOf(Throwable error) {
		int depth = 0;
		for (Throwable t = error.getCause(); t != null; t = t.getCause()) {
			depth++;
		}
		return depth;
	}

	// Given an exception with a secret message and a cause
	// When the copy is built
	// Then each copy holds only its class name and the original stack trace
	@Test
	void givenMessageAndCause_whenCopied_thenOnlyClassNamesAndFramesKept() {
		IllegalStateException cause = new IllegalStateException("secret-cause");
		RuntimeException error = new RuntimeException("secret-top", cause);

		Throwable copy = ErrorLogging.withoutMessages(error);

		assertThat(copy.getMessage()).isEqualTo("java.lang.RuntimeException");
		assertThat(copy.getStackTrace()).isEqualTo(error.getStackTrace());
		assertThat(copy.getCause().getMessage()).isEqualTo("java.lang.IllegalStateException");
		assertThat(copy.getCause().getCause()).isNull();
	}

	// Given an exception without a cause
	// When the copy is built
	// Then the copy has no cause
	@Test
	void givenNoCause_whenCopied_thenNoCause() {
		assertThat(ErrorLogging.withoutMessages(new RuntimeException("x")).getCause()).isNull();
	}

	// Given an exception that reports itself as its own cause
	// When the copy is built
	// Then the loop is cut: no cause on the copy
	@Test
	void givenSelfCause_whenCopied_thenLoopCut() {
		RuntimeException self = new RuntimeException("x") {
			@Override
			public synchronized Throwable getCause() {
				return this;
			}
		};

		assertThat(ErrorLogging.withoutMessages(self).getCause()).isNull();
	}

	// Given a cause chain of 30 exceptions
	// When the copy is built
	// Then the copy keeps the top exception and 10 causes (the depth limit), not the whole chain
	@Test
	void givenVeryDeepChain_whenCopied_thenDepthLimited() {
		Throwable chain = new RuntimeException("0");
		for (int i = 1; i < 30; i++) {
			chain = new RuntimeException("" + i, chain);
		}

		assertThat(depthOf(ErrorLogging.withoutMessages(chain))).isEqualTo(10);
	}
}
