package lk.lactoledger.pricing;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import lk.lactoledger.pricing.PricingProperties.TierEntry;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * REQ-FUNC-PRICE.5 over configured tables: any valid configuration partitions [0, 100] with no gap or overlap.
 *
 * Traceability (SRS Appendix F): TC-BB-PRICE-05, TC-WB-PRICE-05.
 */
class PricingPropertiesPropertyTest {

	@Provide
	Arbitrary<Set<Long>> thresholds() {
		return Arbitraries.longs().between(1, 10_000).set().ofMaxSize(8);
	}

	@Provide
	Arbitrary<Long> baseline() {
		return Arbitraries.longs().between(-500, 0);
	}

	@Provide
	Arbitrary<Long> values() {
		return Arbitraries.longs().between(0, 10_000);
	}

	// Given strictly increasing thresholds (in hundredths) starting at or below 0, with positive multipliers that
	// identify each tier, and any value in [0, 100] or exactly on a threshold
	// When the Fat% table of the properties is used
	// Then exactly one tier interval contains the value and that tier's multiplier is returned
	@Property
	void reqFuncPrice5_givenAnyValidConfiguration_whenValueLookedUp_thenExactlyOneTier(
			@ForAll("thresholds") Set<Long> thresholds, @ForAll("baseline") long first, @ForAll("values") long value) {
		List<Long> mins = new ArrayList<>(List.of(first));
		mins.addAll(thresholds.stream().sorted().toList());
		List<TierEntry> entries = new ArrayList<>();
		for (int i = 0; i < mins.size(); i++) {
			entries.add(new TierEntry(BigDecimal.valueOf(mins.get(i), 2), BigDecimal.valueOf(i + 1, 2)));
		}
		TierTable fat = new PricingProperties(BigDecimal.ONE, entries, entries).fatTable();
		List<Long> probes = new ArrayList<>(mins.subList(1, mins.size()));
		probes.add(value);
		probes.add(0L);
		for (long probe : probes) {
			int containing = 0;
			int index = -1;
			for (int i = 0; i < mins.size(); i++) {
				boolean belowNext = i + 1 == mins.size() || probe < mins.get(i + 1);
				if (probe >= mins.get(i) && belowNext) {
					containing++;
					index = i;
				}
			}
			assertThat(containing).isEqualTo(1);
			assertThat(fat.multiplierFor(BigDecimal.valueOf(probe, 2)))
					.isEqualByComparingTo(BigDecimal.valueOf(index + 1, 2));
		}
	}
}
