package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;

import lk.lactoledger.common.Page;
import lk.lactoledger.common.PageParams;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import java.util.List;

/** Property tests (jqwik) for the read side: paging arithmetic and LIKE escaping (REQ-NF-PERF-1.4). Fake values. */
class FarmerReadPropertyTest {

	@Provide
	Arbitrary<String> searchText() {
		return Arbitraries.strings().withChars('%', '_', '\\', '0', '7', 'a', ' ', '-').ofMinLength(0).ofMaxLength(20);
	}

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

	// Given any search text, wildcards and backslashes included
	// When it is escaped for LIKE
	// Then no wildcard is left unescaped, and removing the escapes gives back the original text
	@Property(tries = 400)
	void reqNfPerf14_givenAnySearchText_whenEscaping_thenNoUnescapedWildcard(@ForAll("searchText") String search) {
		String escaped = FarmerRepository.escapeLike(search);
		StringBuilder unescaped = new StringBuilder();
		for (int i = 0; i < escaped.length(); i++) {
			char c = escaped.charAt(i);
			if (c == '\\') {
				assertThat(i + 1).as("escape character is followed by a character").isLessThan(escaped.length());
				unescaped.append(escaped.charAt(++i));
			}
			else {
				assertThat(c).as("unescaped wildcard in %s", escaped).isNotIn('%', '_');
				unescaped.append(c);
			}
		}
		assertThat(unescaped.toString()).isEqualTo(search);
	}
}
