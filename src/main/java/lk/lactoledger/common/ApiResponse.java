package lk.lactoledger.common;

import java.util.Map;

/** Standard Response Envelope: { success, data, error, meta }. All four fields are always serialised. */
public record ApiResponse<T>(boolean success, T data, ApiError error, Map<String, Object> meta) {

	public static <T> ApiResponse<T> ok(T data) {
		return new ApiResponse<>(true, data, null, null);
	}

	public static <T> ApiResponse<T> failure(String code, String message) {
		return new ApiResponse<>(false, null, new ApiError(code, message), null);
	}
}
