package lk.lactoledger.pdpa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** Defaults and fail-fast rule of the daily check settings (ADR-0015 D7). They are not secrets. */
class PdpaPropertiesTest {

	// Given nothing configured
	// When the properties are created
	// Then the cron is 06:00 daily and the window is 3 days
	@Test
	void reqNfSec36_givenNothingConfigured_whenCreating_thenDefaults() {
		PdpaProperties properties = new PdpaProperties(null, null);
		assertThat(properties.overdueCheckCron()).isEqualTo("0 0 6 * * *");
		assertThat(properties.dueSoonDays()).isEqualTo(3);
		assertThat(new PdpaProperties("  ", 0).overdueCheckCron()).isEqualTo("0 0 6 * * *");
	}

	// Given configured values
	// When the properties are created
	// Then they are kept; a negative window fails fast
	@Test
	void reqNfSec36_givenConfiguredValues_whenCreating_thenKeptAndNegativeWindowRejected() {
		PdpaProperties properties = new PdpaProperties("0 30 5 * * *", 7);
		assertThat(properties.overdueCheckCron()).isEqualTo("0 30 5 * * *");
		assertThat(properties.dueSoonDays()).isEqualTo(7);
		assertThatThrownBy(() -> new PdpaProperties(null, -1)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("PDPA_DUE_SOON_DAYS");
	}
}
