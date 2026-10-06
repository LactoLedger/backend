package lk.lactoledger.common;

/**
 * Builds a loggable copy of an exception without any message. Exception messages can hold SQL values, usernames,
 * mobile numbers or passwords, so the copy keeps only each class name (as its message) and the stack frames.
 */
final class ErrorLogging {

	private static final int MAX_DEPTH = 10;

	private ErrorLogging() {
	}

	static Throwable withoutMessages(Throwable error) {
		return copy(error, 0);
	}

	private static Throwable copy(Throwable error, int depth) {
		Throwable copy = new Throwable(error.getClass().getName());
		copy.setStackTrace(error.getStackTrace());
		Throwable cause = error.getCause();
		if (cause != null && cause != error && depth < MAX_DEPTH) {
			copy.initCause(copy(cause, depth + 1));
		}
		return copy;
	}
}
