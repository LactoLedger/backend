package lk.lactoledger.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** Plain JUnit. REQ-NF-PERF-1.4 (TC-PERF-04): one pagination rule and one envelope shape for every list. */
class PageParamsTest {

	// Given page 0, 1 and limit 0, 1, 100, 101
	// When the parameters are created
	// Then only page >= 1 with 1 <= limit <= 100 is accepted
	@Test
	void reqNfPerf14_givenBoundaryValues_whenCreating_thenOnlyInRangeAccepted() {
		assertThat(PageParams.of(1, 1).offset()).isZero();
		assertThat(PageParams.of(3, 100).offset()).isEqualTo(200);
		assertThatThrownBy(() -> PageParams.of(0, 20)).isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> PageParams.of(-1, 20)).isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> PageParams.of(1, 0)).isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> PageParams.of(1, 101)).isInstanceOf(InvalidRequestException.class);
	}

	// Given a page of rows
	// When it becomes an envelope
	// Then success is true, data holds the rows, error is null and meta holds total, page, limit and totalPages
	@Test
	void reqNfPerf14_givenPage_whenBuildingEnvelope_thenMetaBlockPresent() {
		ApiResponse<List<String>> response = ApiResponse.page(new Page<>(List.of("a", "b"), 25, 2, 10));
		assertThat(response.success()).isTrue();
		assertThat(response.data()).containsExactly("a", "b");
		assertThat(response.error()).isNull();
		assertThat(response.meta()).containsExactlyInAnyOrderEntriesOf(
				Map.<String, Object>of("total", 25L, "page", 2, "limit", 10, "totalPages", 3L));
	}
}
