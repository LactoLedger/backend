package lk.lactoledger.pricing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wiring for the pricing engine (REQ-FUNC-PRICE.4). The engine itself stays free of Spring annotations. */
@Configuration
@EnableConfigurationProperties(PricingProperties.class)
public class PricingConfig {

	private static final Logger log = LoggerFactory.getLogger(PricingConfig.class);

	/** The one place TBD-01 (is the entered LR already a CLR?) will later be swapped (REQ-FUNC-PRICE.2). */
	@Bean
	ClrSource clrSource() {
		log.info("Entered LR is treated as CLR pending TBD-01 (REQ-FUNC-PRICE.2)");
		return new LrTreatedAsClr();
	}

	@Bean
	PricingEngine pricingEngine(PricingProperties properties, ClrSource clrSource) {
		TierTable fat = properties.fatTable();
		TierTable snf = properties.snfTable();
		log.info("Pricing base rate and tiers are illustrative placeholders pending TBD-02/TBD-04 and must be replaced "
				+ "with DAPH data before production; {} Fat% tiers, {} SNF% tiers", fat.tiers().size(),
				snf.tiers().size());
		return new PricingEngine(properties.baseRatePerLiter(), fat, snf, clrSource);
	}
}
