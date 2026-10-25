package lk.lactoledger.common.security;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpMethod;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Caps the JSON body of the two Inquiry write routes, {@code POST /api/v1/inquiries} and
 * {@code PUT /api/v1/inquiries/{id}/reply}, at {@code maxBytes} (ADR-0014 D23). An over-limit body makes the first read
 * fail (declared Content-Length over the limit) or fails the read that passes the limit (no or understated
 * Content-Length); Spring then reports an unreadable body, which is the usual 400 "Invalid request".
 * Registered inside the security chain right after {@link JwtAuthenticationFilter}: an unauthenticated caller is passed
 * on untouched and gets the normal 401. Spring binds {@code @RequestBody} before the method-level role check runs, so
 * without this filter any authenticated caller could make the server read a huge body on a route they cannot use.
 * Deliberately not a Spring bean (see JwtAuthenticationFilter). It never reads, logs or keeps the body.
 */
public class InquiryBodyLimitFilter extends OncePerRequestFilter {

	/** 1000 characters are at most 4000 bytes in UTF-8; the rest is JSON overhead. Override: INQUIRY_MAX_BODY_BYTES. */
	public static final int DEFAULT_MAX_BYTES = 8192;

	static final String SUBMIT_PATH = "/api/v1/inquiries";
	static final String REPLY_PATTERN = "/api/v1/inquiries/*/reply";

	private static final AntPathMatcher PATHS = new AntPathMatcher();

	private final BodySizeLimit limit;

	public InquiryBodyLimitFilter(int maxBytes) {
		this.limit = new BodySizeLimit(maxBytes);
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !isInquiryWrite(request.getMethod(), request.getRequestURI())
				|| SecurityContextHolder.getContext().getAuthentication() == null;
	}

	private static boolean isInquiryWrite(String method, String path) {
		return (HttpMethod.POST.matches(method) && SUBMIT_PATH.equals(path))
				|| (HttpMethod.PUT.matches(method) && PATHS.match(REPLY_PATTERN, path));
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		chain.doFilter(new LimitedRequest(request, limit), response);
	}

	private static final class LimitedRequest extends HttpServletRequestWrapper {

		private final BodySizeLimit limit;
		private ServletInputStream stream;

		LimitedRequest(HttpServletRequest request, BodySizeLimit limit) {
			super(request);
			this.limit = limit;
		}

		@Override
		public ServletInputStream getInputStream() throws IOException {
			if (stream == null) {
				stream = new LimitedServletInputStream(super.getInputStream(), limit, getContentLengthLong());
			}
			return stream;
		}

		@Override
		public BufferedReader getReader() throws IOException {
			String encoding = getCharacterEncoding();
			return new BufferedReader(new InputStreamReader(getInputStream(),
					encoding != null ? encoding : "UTF-8"));
		}
	}
}
