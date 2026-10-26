package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;

import lk.lactoledger.common.Page;
import lk.lactoledger.common.PageParams;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

import java.util.List;

/** Property tests (jqwik) for the read side: paging arithmetic (REQ-NF-PERF-1.4; the LIKE escaping went with the prefix search, ADR-0015 D1). Fake values. */
class FarmerReadPropertyTest {

	// Given any page and limit in range and any total
	// When the page meta is built
	// Then totalPages equals ceil(total / limit) and the offset is (page - 1) * limit
	@Property(tries = 300)
	void reqNfPerf14_givenAnyPageLimitAndTotal_whenBuildingMeta_thenTotalPagesIsCeiling(
			@ForAll @net.jqwik.api.constraints.IntRange(min = 1, max = 1000) int page,
			@ForAll @net.jqwik.api.constraints.IntRange(min = 1, max = 100) int limit,
			@ForAll @net.jqwik.api.constraints.LongRange(min = 0, max = 100000) long total) {
		PageParams params = PageParams.of(page, limit);
		assertThat(new Page<>(List.of(), total, page, limit).totalPages())
				.isEqualTo((long) Math.ceil((double) total / limit));
		assertThat(params.offset()).isEqualTo((long) (page - 1) * limit);
	}
}
