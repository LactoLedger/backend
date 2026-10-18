package lk.lactoledger.pricing;

import static lk.lactoledger.pricing.PricingFixtures.bd;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Traceability (SRS Appendix F): TC-BB-PRICE-02, TC-WB-PRICE-02, TC-BB-PRICE-04, TC-WB-PRICE-04, TC-BB-PRICE-05, TC-WB-PRICE-05.
 */
class PricingConfigTest {

	private static final String P = "lactoledger.pricing.";

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withUserConfiguration(PricingConfig.class);

	/** Four tiers per axis, as application.yml wires them; the top tier's multiplier is passed in. */
	private static String[] props(String rate, String fatTop, String snfTop) {
		List<String> p = new ArrayList<>();
		p.add(P + "base-rate-per-liter=" + rate);
		String[] fatMin = { "0.0", "3.0", "3.5", "4.0" };
		String[] snfMin = { "0.0", "8.0", "8.5", "9.0" };
		String[] mult = { "0.90", "0.95", "1.00" };
		for (int i = 0; i < 4; i++) {
			p.add(P + "fat-tiers[" + i + "].min-threshold=" + fatMin[i]);
			p.add(P + "fat-tiers[" + i + "].multiplier=" + (i == 3 ? fatTop : mult[i]));
			p.add(P + "snf-tiers[" + i + "].min-threshold=" + snfMin[i]);
			p.add(P + "snf-tiers[" + i + "].multiplier=" + (i == 3 ? snfTop : mult[i]));
		}
		return p.toArray(String[]::new);
	}

	private static String[] valid() {
		return props("90.00", "1.08", "1.05");
	}

	private static String[] without(String[] all, String prefix) {
		return Arrays.stream(all).filter(s -> !s.startsWith(prefix)).toArray(String[]::new);
	}

	private static String[] replace(String[] all, String key, String value) {
		List<String> kept = new ArrayList<>(Arrays.asList(without(all, key + "=")));
		kept.add(key + "=" + value);
		return kept.toArray(String[]::new);
	}

	// Given valid pricing properties
	// When the context starts
	// Then a PricingEngine bean and a ClrSource bean exist, the latter treating LR as CLR
	@Test
	void reqFuncPrice4_givenValidProperties_whenStarted_thenEngineAndClrSourceBeans() {
		runner.withPropertyValues(valid()).run(context -> {
			assertThat(context).hasNotFailed().hasSingleBean(PricingEngine.class).hasSingleBean(ClrSource.class);
			assertThat(context.getBean(ClrSource.class)).isInstanceOf(LrTreatedAsClr.class);
		});
	}

	// Given the pricing configuration
	// When the same Intake is priced under two different configurations
	// Then the payouts differ, so the values come from configuration and not from constants (REQ-FUNC-PRICE.4)
	@Test
	void reqFuncPrice4_givenDifferentConfiguration_whenPriced_thenPayoutsDiffer() {
		// 10 L, LR 30, Fat 4.0: SNF 9.10, so the top tier of each axis applies.
		// First: 10 x 90.00 x 1.08 x 1.05 = 1020.60. Second: 10 x 45.00 x 2.00 x 1.50 = 1350.00
		runner.withPropertyValues(props("90.00", "1.08", "1.05")).run(context -> assertThat(
				context.getBean(PricingEngine.class).price(bd("10"), bd("30"), bd("4.0")).payout().toPlainString())
				.isEqualTo("1020.60"));
		runner.withPropertyValues(props("45.00", "2.00", "1.50")).run(context -> assertThat(
				context.getBean(PricingEngine.class).price(bd("10"), bd("30"), bd("4.0")).payout().toPlainString())
				.isEqualTo("1350.00"));
	}

	// Given the configured tiers 0.0 / 3.0 / 3.5 / 4.0
	// When Fat% is 3.5 exactly, 3.49 and 2.9
	// Then 3.5 takes the tier with minimum 3.5, 3.49 the tier below, and 2.9 the baseline
	@Test
	void reqFuncPrice5_givenConfiguredTiers_whenFatOnBoundary_thenThatTierApplies() {
		runner.withPropertyValues(valid()).run(context -> {
			PricingEngine engine = context.getBean(PricingEngine.class);
			assertThat(engine.fatMultiplier(bd("3.5"))).isEqualByComparingTo("1.00");
			assertThat(engine.fatMultiplier(bd("3.49"))).isEqualByComparingTo("0.95");
			assertThat(engine.fatMultiplier(bd("2.9"))).isEqualByComparingTo("0.90");
			assertThat(engine.snfMultiplier(bd("8.5"))).isEqualByComparingTo("1.00");
		});
	}

	// Given a missing base rate, a missing tier list, a blank or non-numeric value, or a table without a baseline tier
	// When the context starts
	// Then startup fails and the failure names the property, never the value
	@Test
	void reqFuncPrice4_givenBadConfiguration_whenStarted_thenContextFailsToStart() {
		runner.withPropertyValues(without(valid(), P + "base-rate-per-liter"))
				.run(context -> assertFailure(context.getStartupFailure(), "base-rate-per-liter"));
		runner.withPropertyValues(without(valid(), P + "fat-tiers"))
				.run(context -> assertFailure(context.getStartupFailure(), "PRICING_FAT_TIER_*"));
		runner.withPropertyValues(without(valid(), P + "snf-tiers"))
				.run(context -> assertFailure(context.getStartupFailure(), "PRICING_SNF_TIER_*"));
		runner.withPropertyValues(replace(valid(), P + "base-rate-per-liter", ""))
				.run(context -> assertFailure(context.getStartupFailure(), "base-rate-per-liter"));
		runner.withPropertyValues(replace(valid(), P + "base-rate-per-liter", "ninety"))
				.run(context -> assertThat(context.getStartupFailure()).isNotNull()
						.hasStackTraceContaining("base-rate-per-liter"));
		runner.withPropertyValues(replace(valid(), P + "fat-tiers[0].min-threshold", "3.0"))
				.run(context -> assertFailure(context.getStartupFailure(), "PRICING_FAT_TIER_*"));
	}

	private static void assertFailure(Throwable failure, String fragment) {
		assertThat(failure).isNotNull().hasStackTraceContaining(fragment);
		Throwable cause = failure;
		while (cause != null && !(cause instanceof IllegalStateException && cause.getMessage().contains(fragment))) {
			cause = cause.getCause();
		}
		assertThat(cause).as("IllegalStateException naming " + fragment).isNotNull();
	}

	// Given valid configuration
	// When the context starts
	// Then INFO lines say the values are placeholders (TBD-02, TBD-04) and LR is treated as CLR (TBD-01), with no
	// tier numbers or rate in them
	@Test
	void reqFuncPrice2_givenValidConfiguration_whenStarted_thenPlaceholderAndClrNoticesLogged() {
		Logger logger = (Logger) LoggerFactory.getLogger(PricingConfig.class);
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		try {
			runner.withPropertyValues(valid()).run(context -> assertThat(context).hasNotFailed());
		}
		finally {
			logger.detachAppender(appender);
		}
		List<String> lines = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
		assertThat(appender.list).hasSize(2).allMatch(e -> e.getLevel() == Level.INFO);
		assertThat(lines).anyMatch(l -> l.contains("TBD-02") && l.contains("TBD-04")
				&& l.contains("4 Fat% tiers, 4 SNF% tiers"));
		assertThat(lines).anyMatch(l -> l.contains("TBD-01") && l.contains("CLR"));
		assertThat(String.join(" ", lines)).doesNotContain("90.00").doesNotContain("1.08");
	}
}
