package lk.lactoledger.common.security;

import java.io.IOException;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;

/**
 * Passes bytes through and fails with {@link BodyTooLargeException} as soon as more than the limit is read, or on the
 * first read when the declared Content-Length is already over it. It never keeps or logs the bytes it passes.
 */
final class LimitedServletInputStream extends ServletInputStream {

	private final ServletInputStream delegate;
	private final BodySizeLimit limit;
	private final boolean declaredTooLarge;
	private long count;

	LimitedServletInputStream(ServletInputStream delegate, BodySizeLimit limit, long declaredLength) {
		this.delegate = delegate;
		this.limit = limit;
		this.declaredTooLarge = !limit.accepts(declaredLength);
	}

	@Override
	public int read() throws IOException {
		refuseIfDeclaredTooLarge();
		int value = delegate.read();
		if (value >= 0) {
			record(1);
		}
		return value;
	}

	@Override
	public int read(byte[] buffer, int offset, int length) throws IOException {
		refuseIfDeclaredTooLarge();
		// Ask for one byte beyond the limit at most, so an oversize body is noticed without reading the rest.
		long room = (long) limit.maxBytes() - count + 1;
		int read = delegate.read(buffer, offset, (int) Math.min(length, room));
		if (read > 0) {
			record(read);
		}
		return read;
	}

	private void refuseIfDeclaredTooLarge() throws IOException {
		if (declaredTooLarge) {
			throw new BodyTooLargeException();
		}
	}

	private void record(int bytes) throws IOException {
		count += bytes;
		if (!limit.accepts(count)) {
			throw new BodyTooLargeException();
		}
	}

	@Override
	public boolean isFinished() {
		return delegate.isFinished();
	}

	@Override
	public boolean isReady() {
		return delegate.isReady();
	}

	@Override
	public void setReadListener(ReadListener readListener) {
		delegate.setReadListener(readListener);
	}
}
