package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

/** The SMS rate setting (REQ-FUNC-PDPA.7, ADR-0015 D28). Not a secret, so it has a default. */
class SmsCostPropertiesTest {

	// Given nothing configured
	// When the properties are created
	// Then the rate is LKR 0.90 (REQ-FUNC-PDPA.7)
	@Test
	void reqFuncPdpa7_givenNothingConfigured_whenCreating_thenDefaultRateIsPointNine() {
		assertThat(new SmsCostProperties(null).costPerMessageLkr()).isEqualByComparingTo("0.90");
		assertThat(SmsCostProperties.DEFAULT_COST_PER_MESSAGE_LKR).isEqualByComparingTo("0.90");
	}

	// Given a configured rate
	// When the properties are created
	// Then it is kept
	@Test
	void reqFuncPdpa7_givenConfiguredRate_whenCreating_thenKept() {
		assertThat(new SmsCostProperties(new BigDecimal("1.25")).costPerMessageLkr()).isEqualByComparingTo("1.25");
	}

	// Given a zero or negative rate
	// When the properties are created
	// Then startup fails and the message names the setting
	@Test
	void reqFuncPdpa7_givenZeroOrNegativeRate_whenCreating_thenStartupFails() {
		assertThatThrownBy(() -> new SmsCostProperties(BigDecimal.ZERO)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("SMS_COST_PER_MESSAGE_LKR");
		assertThatThrownBy(() -> new SmsCostProperties(new BigDecimal("-0.01")))
				.isInstanceOf(IllegalStateException.class);
	}
}
