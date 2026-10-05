package lk.lactoledger.common;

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
}
