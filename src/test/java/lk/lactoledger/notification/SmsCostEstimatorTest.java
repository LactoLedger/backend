package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.junit.jupiter.api.Test;

/** SMS cost estimate (REQ-FUNC-PDPA.7, Constraint 6). Plain JUnit and jqwik; BigDecimal only. */
class SmsCostEstimatorTest {

	private static SmsCostEstimator atDefaultRate() {
		return new SmsCostEstimator(new SmsCostProperties(null));
	}

	@Provide
	Arbitrary<BigDecimal> twoDecimalRates() {
		return Arbitraries.longs().between(1, 100_000).map(cents -> BigDecimal.valueOf(cents, 2));
	}

	@Provide
	Arbitrary<BigDecimal> threeDecimalRates() {
		return Arbitraries.longs().between(1, 100_000).map(thousandths -> BigDecimal.valueOf(thousandths, 3));
	}

	@Provide
	Arbitrary<Long> counts() {
		return Arbitraries.longs().between(0, 10_000_000L);
	}

	// Given the default rate
	// When 0 messages are estimated
	// Then the cost is 0.00
	@Test
	void reqFuncPdpa7_givenZeroMessages_whenEstimating_thenZeroAtScaleTwo() {
		BigDecimal cost = atDefaultRate().estimate(0);
		assertThat(cost).isEqualTo(new BigDecimal("0.00"));
		assertThat(cost.scale()).isEqualTo(2);
	}

	// Given the default rate of LKR 0.90
	// When 1, 10 and 1000 messages are estimated
	// Then the costs are 0.90, 9.00 and 900.00
	@Test
	void reqFuncPdpa7_givenDefaultRate_whenEstimating_thenApproximatelyPointNinePerMessage() {
		assertThat(atDefaultRate().estimate(1)).isEqualTo(new BigDecimal("0.90"));
		assertThat(atDefaultRate().estimate(10)).isEqualTo(new BigDecimal("9.00"));
		assertThat(atDefaultRate().estimate(1000)).isEqualTo(new BigDecimal("900.00"));
	}

	// Given a rate with three decimals
	// When the product has a half cent
	// Then it is rounded half up to two decimals
	@Test
	void reqFuncPdpa7_givenHalfCent_whenEstimating_thenRoundedHalfUp() {
		assertThat(new SmsCostEstimator(new SmsCostProperties(new BigDecimal("0.905"))).estimate(1))
				.isEqualTo(new BigDecimal("0.91"));
		assertThat(new SmsCostEstimator(new SmsCostProperties(new BigDecimal("0.904"))).estimate(1))
				.isEqualTo(new BigDecimal("0.90"));
	}

	// Given a negative count
	// When estimating
	// Then it is rejected; the largest count does not overflow
	@Test
	void reqFuncPdpa7_givenNegativeCount_whenEstimating_thenRejected() {
		assertThatThrownBy(() -> atDefaultRate().estimate(-1)).isInstanceOf(IllegalArgumentException.class);
		assertThat(atDefaultRate().estimate(Long.MAX_VALUE).signum()).isEqualTo(1);
	}

	// Given no configuration
	// When the default rate is read
	// Then it is the 0.90 of REQ-FUNC-PDPA.7
	@Test
	void reqFuncPdpa7_givenNoConfiguration_whenReadingDefaultRate_thenItIsTheRequirementRate() {
		assertThat(new SmsCostProperties(null).costPerMessageLkr()).isEqualByComparingTo(new BigDecimal("0.90"));
	}

	// Given any rate and count
	// When estimating
	// Then the scale is always 2
	@Property(tries = 200)
	void reqFuncPdpa7_givenAnyRateAndCount_whenEstimating_thenScaleIsTwo(@ForAll("threeDecimalRates") BigDecimal rate,
			@ForAll("counts") long count) {
		assertThat(new SmsCostEstimator(new SmsCostProperties(rate)).estimate(count).scale()).isEqualTo(2);
	}

	// Given any rate
	// When zero messages are estimated
	// Then the cost is 0.00
	@Property(tries = 100)
	void reqFuncPdpa7_givenAnyRate_whenZeroMessages_thenZero(@ForAll("threeDecimalRates") BigDecimal rate) {
		assertThat(new SmsCostEstimator(new SmsCostProperties(rate)).estimate(0)).isEqualTo(new BigDecimal("0.00"));
	}

	// Given any rate and two counts
	// When both are estimated
	// Then the larger count never costs less
	@Property(tries = 300)
	void reqFuncPdpa7_givenLargerCount_whenEstimating_thenEstimateIsNotSmaller(
			@ForAll("threeDecimalRates") BigDecimal rate, @ForAll("counts") long a, @ForAll("counts") long b) {
		SmsCostEstimator estimator = new SmsCostEstimator(new SmsCostProperties(rate));
		assertThat(estimator.estimate(Math.max(a, b))).isGreaterThanOrEqualTo(estimator.estimate(Math.min(a, b)));
	}

	// Given a rate with at most two decimals
	// When a + b messages are estimated
	// Then the result equals the estimate of a plus the estimate of b, at scale 2
	@Property(tries = 300)
	void reqFuncPdpa7_givenTwoDecimalRate_whenEstimatingSum_thenEqualsSumOfEstimates(
			@ForAll("twoDecimalRates") BigDecimal rate, @ForAll("counts") long a, @ForAll("counts") long b) {
		SmsCostEstimator estimator = new SmsCostEstimator(new SmsCostProperties(rate));
		BigDecimal sum = estimator.estimate(a).add(estimator.estimate(b));
		assertThat(estimator.estimate(a + b)).isEqualTo(sum);
		assertThat(sum.scale()).isEqualTo(2);
	}
}
