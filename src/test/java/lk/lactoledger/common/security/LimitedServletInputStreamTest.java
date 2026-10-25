package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/** The counting stream behind the Inquiry body cap (ADR-0014 D23). The limit is 8 bytes. All values are fake. */
class LimitedServletInputStreamTest {

	private static final BodySizeLimit LIMIT = new BodySizeLimit(8);

	private static class Recording extends ServletInputStream {

		final ByteArrayInputStream source;
		final List<Integer> requested = new ArrayList<>();
		boolean listenerSet;
		boolean ready = true;

		Recording(int size) {
			this.source = new ByteArrayInputStream("a".repeat(size).getBytes(StandardCharsets.UTF_8));
		}

		@Override
		public int read() {
			return source.read();
		}

		@Override
		public int read(byte[] buffer, int offset, int length) {
			requested.add(length);
			return source.read(buffer, offset, length);
		}

		@Override
		public boolean isFinished() {
			return source.available() == 0;
		}

		@Override
		public boolean isReady() {
			return ready;
		}

		@Override
		public void setReadListener(ReadListener readListener) {
			listenerSet = true;
		}
	}

	private static LimitedServletInputStream limited(Recording delegate, long declared) {
		return new LimitedServletInputStream(delegate, LIMIT, declared);
	}

	// TC-WB-PORTAL-BODY-10
	@Test
	void singleByteReadsPassTheLimitAndRefuseTheNextByte() throws Exception {
		LimitedServletInputStream stream = limited(new Recording(9), -1);
		for (int i = 0; i < 8; i++) {
			assertThat(stream.read()).isEqualTo('a');
		}
		assertThatThrownBy(stream::read).isInstanceOf(BodyTooLargeException.class);
	}

	@Test
	void aBodyOfExactlyTheLimitEndsWithTheNormalEndOfStream() throws Exception {
		LimitedServletInputStream stream = limited(new Recording(8), 8);
		assertThat(stream.readAllBytes()).hasSize(8);
		assertThat(stream.read()).isEqualTo(-1);
	}

	// TC-WB-PORTAL-BODY-11: never asks the container for more than one byte past the limit
	@Test
	void aBulkReadAsksForNoMoreThanOneByteBeyondTheLimit() throws Exception {
		Recording delegate = new Recording(1000);
		LimitedServletInputStream stream = limited(delegate, -1);
		assertThatThrownBy(() -> stream.read(new byte[100], 0, 100)).isInstanceOf(BodyTooLargeException.class);
		assertThat(delegate.requested).containsExactly(9);
	}

	@Test
	void bulkReadsAddUpAcrossCalls() throws Exception {
		Recording delegate = new Recording(1000);
		LimitedServletInputStream stream = limited(delegate, -1);
		byte[] buffer = new byte[5];
		assertThat(stream.read(buffer, 0, 5)).isEqualTo(5);
		assertThatThrownBy(() -> stream.read(buffer, 0, 5)).isInstanceOf(BodyTooLargeException.class);
		assertThat(delegate.requested).containsExactly(5, 4);
	}

	@Test
	void aDeclaredLengthOverTheLimitRefusesBothReadsBeforeTouchingTheDelegate() {
		Recording delegate = new Recording(3);
		LimitedServletInputStream stream = limited(delegate, 9);
		assertThatThrownBy(stream::read).isInstanceOf(BodyTooLargeException.class);
		assertThatThrownBy(() -> stream.read(new byte[2], 0, 2)).isInstanceOf(BodyTooLargeException.class);
		assertThat(delegate.requested).isEmpty();
		assertThat(delegate.source.available()).isEqualTo(3);
	}

	@Test
	void theStateOfTheDelegateIsPassedThrough() throws Exception {
		Recording delegate = new Recording(1);
		LimitedServletInputStream stream = limited(delegate, 1);
		assertThat(stream.isReady()).isTrue();
		assertThat(stream.isFinished()).isFalse();
		delegate.source.skipNBytes(1);
		assertThat(stream.isFinished()).isTrue();
		stream.setReadListener(null);
		assertThat(delegate.listenerSet).isTrue();
	}

	@Test
	void theExceptionMessageIsFixedText() {
		assertThat(new BodyTooLargeException()).hasMessage("Request body too large");
	}

	// TC-WB-PORTAL-BODY-12: the reader of the wrapped request honours the request's character encoding
	@Test
	void theWrappedReaderUsesTheRequestEncodingAndDefaultsToUtf8() throws Exception {
		InquiryBodyLimitFilter filter = new InquiryBodyLimitFilter(64);
		org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
				new org.springframework.security.authentication.TestingAuthenticationToken("caller", "n/a"));
		try {
			MockHttpServletRequest utf8 = new MockHttpServletRequest("POST", "/api/v1/inquiries");
			utf8.setContent("café".getBytes(StandardCharsets.UTF_8));
			MockHttpServletRequest latin = new MockHttpServletRequest("POST", "/api/v1/inquiries");
			latin.setCharacterEncoding("ISO-8859-1");
			latin.setContent("café".getBytes(StandardCharsets.ISO_8859_1));
			List<String> lines = new ArrayList<>();
			for (MockHttpServletRequest request : List.of(utf8, latin)) {
				filter.doFilter(request, new org.springframework.mock.web.MockHttpServletResponse(), (req, res) -> {
					lines.add(((HttpServletRequest) req).getReader().readLine());
				});
			}
			assertThat(lines).containsExactly("café", "café");
		}
		finally {
			org.springframework.security.core.context.SecurityContextHolder.clearContext();
		}
	}

	// A zero byte is data, not the end of the stream: it counts toward the limit.
	@Test
	void aZeroByteCountsTowardsTheLimit() throws Exception {
		Recording delegate = new Recording(0) {
			int served;

			@Override
			public int read() {
				return served++ < 9 ? 0 : -1;
			}
		};
		LimitedServletInputStream stream = limited(delegate, -1);
		for (int i = 0; i < 8; i++) {
			assertThat(stream.read()).isZero();
		}
		assertThatThrownBy(stream::read).isInstanceOf(BodyTooLargeException.class);
	}

	@Test
	void readinessIsPassedThroughBothWays() {
		Recording delegate = new Recording(1);
		LimitedServletInputStream stream = limited(delegate, 1);
		delegate.ready = false;
		assertThat(stream.isReady()).isFalse();
	}
}
