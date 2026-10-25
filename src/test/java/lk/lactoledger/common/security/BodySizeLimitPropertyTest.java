package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

import org.junit.jupiter.api.Test;

/** The size decision (ADR-0014 D23): a body is accepted exactly when its length is at most the limit. */
class BodySizeLimitPropertyTest {

	// TC-WB-PORTAL-BODY-09
	@Property
	void acceptedExactlyWhenNotOverTheLimit(@ForAll @IntRange(min = 1, max = 100_000) int limit,
			@ForAll @LongRange(min = 0, max = 200_000) long length) {
		assertThat(new BodySizeLimit(limit).accepts(length)).isEqualTo(length <= limit);
	}

	@Test
	void theBoundaryIsInclusiveAndAnUnknownLengthIsNotOver() {
		BodySizeLimit limit = new BodySizeLimit(8192);
		assertThat(limit.accepts(8192)).isTrue();
		assertThat(limit.accepts(8193)).isFalse();
		assertThat(limit.accepts(-1)).isTrue();
	}

	@Test
	void aNonPositiveLimitIsRejected() {
		assertThatThrownBy(() -> new BodySizeLimit(0)).isInstanceOf(IllegalArgumentException.class);
	}
}
