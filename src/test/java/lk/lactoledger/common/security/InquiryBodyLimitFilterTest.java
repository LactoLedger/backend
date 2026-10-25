package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The body-size filter without Spring (ADR-0014 D23; Component 7 review finding "no size limit on Inquiry bodies").
 * The limit is 16 bytes here. All values are fake.
 */
class InquiryBodyLimitFilterTest {

	private static final int LIMIT = 16;
	private static final String SUBMIT = "/api/v1/inquiries";
	private static final String REPLY = "/api/v1/inquiries/abc-123/reply";

	private final InquiryBodyLimitFilter filter = new InquiryBodyLimitFilter(LIMIT);

	@AfterEach
	void clear() {
		SecurityContextHolder.clearContext();
	}

	private static void authenticated() {
		SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("caller", "n/a"));
	}

	private static MockHttpServletRequest request(String method, String path, byte[] body, long declared) {
		MockHttpServletRequest request = new MockHttpServletRequest(method, path);
		request.setContent(body);
		request.addHeader("Content-Length", declared);
		return request;
	}

	/** Runs the filter and returns the request the controller would see. */
	private HttpServletRequest seen(MockHttpServletRequest request) throws Exception {
		AtomicReference<HttpServletRequest> reached = new AtomicReference<>();
		FilterChain chain = (req, res) -> reached.set((HttpServletRequest) req);
		filter.doFilter(request, new MockHttpServletResponse(), chain);
		assertThat(reached.get()).isNotNull();
		return reached.get();
	}

	private static byte[] bytes(int n) {
		return "a".repeat(n).getBytes(StandardCharsets.UTF_8);
	}

	// TC-WB-PORTAL-BODY-01
	@Test
	void declaredLengthOverTheLimitIsRefusedOnTheFirstRead() throws Exception {
		authenticated();
		HttpServletRequest seen = seen(request("POST", SUBMIT, bytes(LIMIT + 1), LIMIT + 1));
		assertThatThrownBy(() -> seen.getInputStream().read()).isInstanceOf(BodyTooLargeException.class);
	}

	// TC-WB-PORTAL-BODY-02
	@Test
	void exactlyTheLimitPassesOnBothRoutes() throws Exception {
		authenticated();
		assertThat(seen(request("POST", SUBMIT, bytes(LIMIT), LIMIT)).getInputStream().readAllBytes())
				.hasSize(LIMIT);
		assertThat(seen(request("PUT", REPLY, bytes(LIMIT), LIMIT)).getInputStream().readAllBytes()).hasSize(LIMIT);
	}

	// TC-WB-PORTAL-BODY-03
	@Test
	void oneByteOverTheLimitIsRefusedOnBothRoutes() throws Exception {
		authenticated();
		HttpServletRequest submit = seen(request("POST", SUBMIT, bytes(LIMIT + 1), LIMIT + 1));
		HttpServletRequest reply = seen(request("PUT", REPLY, bytes(LIMIT + 1), LIMIT + 1));
		assertThatThrownBy(() -> submit.getInputStream().readAllBytes()).isInstanceOf(BodyTooLargeException.class);
		assertThatThrownBy(() -> reply.getInputStream().readAllBytes()).isInstanceOf(BodyTooLargeException.class);
	}

	// TC-WB-PORTAL-BODY-04
	@Test
	void missingContentLengthIsCountedAndStopsWithoutReadingEverything() throws Exception {
		authenticated();
		AtomicLong pulled = new AtomicLong();
		MockHttpServletRequest chunked = new MockHttpServletRequest("POST", SUBMIT) {
			@Override
			public ServletInputStream getInputStream() {
				return new EndlessStream(pulled);
			}
		};
		HttpServletRequest seen = seen(chunked);
		assertThatThrownBy(() -> seen.getInputStream().readAllBytes()).isInstanceOf(BodyTooLargeException.class);
		assertThat(pulled.get()).isLessThanOrEqualTo(LIMIT + 1);
	}

	// TC-WB-PORTAL-BODY-05
	@Test
	void understatedContentLengthIsRefused() throws Exception {
		authenticated();
		HttpServletRequest seen = seen(request("PUT", REPLY, bytes(LIMIT * 4), 3));
		assertThatThrownBy(() -> seen.getInputStream().readAllBytes()).isInstanceOf(BodyTooLargeException.class);
	}

	// TC-WB-PORTAL-BODY-06
	@Test
	void aSmallBodyReachesTheControllerUnchangedAsStreamAndAsReader() throws Exception {
		authenticated();
		byte[] body = "{\"a\":\"b\"}".getBytes(StandardCharsets.UTF_8);
		assertThat(seen(request("POST", SUBMIT, body, body.length)).getInputStream().readAllBytes())
				.isEqualTo(body);
		MockHttpServletRequest again = request("POST", SUBMIT, body, body.length);
		again.setCharacterEncoding("UTF-8");
		assertThat(seen(again).getReader().readLine()).isEqualTo("{\"a\":\"b\"}");
	}

	// TC-WB-PORTAL-BODY-07
	@Test
	void otherPathsAndMethodsAreNotWrapped() throws Exception {
		authenticated();
		MockHttpServletRequest list = request("GET", SUBMIT, bytes(LIMIT * 4), LIMIT * 4);
		MockHttpServletRequest intake = request("POST", "/api/v1/intakes", bytes(LIMIT * 4), LIMIT * 4);
		MockHttpServletRequest getReply = request("GET", REPLY, bytes(LIMIT * 4), LIMIT * 4);
		MockHttpServletRequest one = request("PUT", SUBMIT + "/abc-123", bytes(LIMIT * 4), LIMIT * 4);
		for (MockHttpServletRequest other : new MockHttpServletRequest[] { list, intake, getReply, one }) {
			assertThat(seen(other)).isSameAs(other);
		}
	}

	// TC-WB-PORTAL-BODY-08: no token, so the chain's own 401 must come, untouched by this filter.
	@Test
	void anUnauthenticatedCallerIsPassedOnUntouched() throws Exception {
		MockHttpServletRequest anonymous = request("POST", SUBMIT, bytes(LIMIT * 4), LIMIT * 4);
		assertThat(seen(anonymous)).isSameAs(anonymous);
	}

	@Test
	void theLimitMustBePositive() {
		assertThatThrownBy(() -> new InquiryBodyLimitFilter(0)).isInstanceOf(IllegalArgumentException.class);
	}

	/** Endless 'a' bytes that counts how many were pulled. */
	private static final class EndlessStream extends ServletInputStream {

		private final AtomicLong pulled;

		EndlessStream(AtomicLong pulled) {
			this.pulled = pulled;
		}

		@Override
		public int read() {
			pulled.incrementAndGet();
			return 'a';
		}

		@Override
		public int read(byte[] buffer, int offset, int length) {
			pulled.addAndGet(length);
			Arrays.fill(buffer, offset, offset + length, (byte) 'a');
			return length;
		}

		@Override
		public boolean isFinished() {
			return false;
		}

		@Override
		public boolean isReady() {
			return true;
		}

		@Override
		public void setReadListener(ReadListener readListener) {
		}
	}
}
