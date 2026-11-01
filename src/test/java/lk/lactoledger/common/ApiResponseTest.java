package lk.lactoledger.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** The object-plus-pagination factory builds exactly the meta that {@code page()} builds (ADR-0016 D2). */
class ApiResponseTest {

	// Given a Page and an object
	// When ok(data, page) is called
	// Then it is a success with the object in data, no error, and the same meta as page() for that Page
	@Test
	void reqFuncAuth4_givenPageAndObject_whenOkWithMeta_thenSameMetaAsPage() {
		Page<String> page = new Page<>(List.of("a", "b"), 45, 2, 20);
		Object data = new Object();

		ApiResponse<Object> response = ApiResponse.ok(data, page);

		assertThat(response.success()).isTrue();
		assertThat(response.error()).isNull();
		assertThat(response.data()).isSameAs(data);
		assertThat(response.meta()).isEqualTo(ApiResponse.page(page).meta());
		assertThat(response.meta()).containsEntry("total", 45L).containsEntry("page", 2).containsEntry("limit", 20)
				.containsEntry("totalPages", 3L);
		assertThat(response.meta().keySet()).containsExactly("total", "page", "limit", "totalPages");
	}

	// Given an empty Page
	// When ok(data, page) is called
	// Then the meta has the same four keys as today, with total 0 and totalPages 0
	@Test
	void reqFuncAuth4_givenEmptyPage_whenOkWithMeta_thenSameMetaShapeAsPage() {
		Page<String> empty = new Page<>(List.of(), 0, 1, 20);

		ApiResponse<String> response = ApiResponse.ok("x", empty);

		assertThat(response.meta()).isEqualTo(ApiResponse.page(empty).meta());
		assertThat(response.meta()).containsEntry("total", 0L).containsEntry("totalPages", 0L);
		assertThat(response.meta().keySet()).containsExactly("total", "page", "limit", "totalPages");
	}

	// Given the existing factories
	// When ok(data) and page() are used
	// Then their behaviour is unchanged
	@Test
	void reqFuncAuth4_givenExistingFactories_whenUsed_thenUnchanged() {
		assertThat(ApiResponse.ok("d").meta()).isNull();
		assertThat(ApiResponse.page(new Page<>(List.of(1), 1, 1, 20)).data()).isEqualTo(List.of(1));
	}
}
