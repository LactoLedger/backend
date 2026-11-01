package lk.lactoledger.common;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Standard Response Envelope: { success, data, error, meta }. `error` is a plain string (SRS §4.3.2).
 * All four fields are always serialised.
 */
public record ApiResponse<T>(boolean success, T data, String error, Map<String, Object> meta) {

	public static <T> ApiResponse<T> ok(T data) {
		return new ApiResponse<>(true, data, null, null);
	}

	public static <T> ApiResponse<T> failure(String message) {
		return new ApiResponse<>(false, null, message, null);
	}

	/** A list response with the pagination {@code meta} block of SRS 4.3.2 (REQ-NF-PERF-1.4). */
	public static <T> ApiResponse<List<T>> page(Page<T> page) {
		return new ApiResponse<>(true, page.rows(), null, pageMeta(page));
	}

	/**
	 * An object response whose one paginated part is described by the same {@code meta} block as {@link #page}
	 * (ADR-0016 D2). {@code meta} carries pagination only.
	 */
	public static <T> ApiResponse<T> ok(T data, Page<?> pageMeta) {
		return new ApiResponse<>(true, data, null, pageMeta(pageMeta));
	}

	private static Map<String, Object> pageMeta(Page<?> page) {
		Map<String, Object> meta = new LinkedHashMap<>();
		meta.put("total", page.total());
		meta.put("page", page.page());
		meta.put("limit", page.limit());
		meta.put("totalPages", page.totalPages());
		return meta;
	}
}
