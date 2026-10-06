package lk.lactoledger.collectioncenter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** Fail-fast rules for the BOOTSTRAP_* variables (TBD-18 assumption, ADR-0006 addendum 3). All values are fake. */
class BootstrapPropertiesTest {

	static final String HASH = "$2a$12$" + "a".repeat(53);
	private static final String SECRET = "SECRET-VALUE-0123";

	// Given null, empty and blank values for all four variables
	// When the properties are created
	// Then they are accepted and disabled
	@Test
	void reqFuncFarmcc6_tbd18_givenAllFourBlank_whenCreating_thenDisabled() {
		assertThat(new BootstrapProperties(null, null, null, null).enabled()).isFalse();
		assertThat(new BootstrapProperties("", "", "", "").enabled()).isFalse();
		assertThat(new BootstrapProperties("  ", " ", "\t", " ").enabled()).isFalse();
	}

	// Given four valid values
	// When the properties are created
	// Then they are enabled, stripped, and toString shows no value
	@Test
	void reqFuncFarmcc6_tbd18_givenFourValidValues_whenCreating_thenEnabledAndRedacted() {
		BootstrapProperties properties = new BootstrapProperties(" Kandy ", " Central ", "boss", HASH);
		assertThat(properties.enabled()).isTrue();
		assertThat(properties.centerName()).isEqualTo("Kandy");
		assertThat(properties.toString()).doesNotContain("Kandy", "Central", "boss", HASH);
		for (String prefix : new String[] { "$2a$", "$2b$", "$2y$" }) {
			assertThat(new BootstrapProperties("n", "r", "u", prefix + "10$" + "A".repeat(53)).enabled()).isTrue();
		}
	}

	// Given one to three values set
	// When the properties are created
	// Then it fails and names exactly the missing variables, never a value
	@Test
	void reqFuncFarmcc6_tbd18_givenPartlySet_whenCreating_thenFailsNamingMissingVariablesOnly() {
		assertThatThrownBy(() -> new BootstrapProperties(SECRET, "", "", ""))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContainingAll("BOOTSTRAP_CENTER_REGION", "BOOTSTRAP_ADMIN_USERNAME",
						"BOOTSTRAP_ADMIN_PASSWORD_HASH")
				.hasMessageNotContaining("BOOTSTRAP_CENTER_NAME").hasMessageNotContaining(SECRET);
		assertThatThrownBy(() -> new BootstrapProperties(SECRET, SECRET, SECRET, null))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("BOOTSTRAP_ADMIN_PASSWORD_HASH")
				.hasMessageNotContaining(SECRET);
	}

	// Given an over-long name or region, a username with a space, and hashes of the wrong shape
	// When the properties are created
	// Then each fails naming its variable and never echoing the value
	@Test
	void reqFuncFarmcc6_tbd18_givenInvalidValues_whenCreating_thenFailsWithoutEchoingValue() {
		String tooLongName = "n".repeat(151);
		String tooLongRegion = "r".repeat(101);
		assertThatThrownBy(() -> new BootstrapProperties(tooLongName, "r", "u", HASH))
				.hasMessageContaining("BOOTSTRAP_CENTER_NAME").hasMessageNotContaining(tooLongName);
		assertThatThrownBy(() -> new BootstrapProperties("n", tooLongRegion, "u", HASH))
				.hasMessageContaining("BOOTSTRAP_CENTER_REGION").hasMessageNotContaining(tooLongRegion);
		assertThatThrownBy(() -> new BootstrapProperties("n", "r", "has space", HASH))
				.hasMessageContaining("BOOTSTRAP_ADMIN_USERNAME").hasMessageNotContaining("has space");
		assertThatThrownBy(() -> new BootstrapProperties("n", "r", "u".repeat(51), HASH))
				.hasMessageContaining("BOOTSTRAP_ADMIN_USERNAME");
		for (String badHash : new String[] { "plain-password", "$2a$12$short", "$2x$12$" + "a".repeat(53),
				"$2a$1$" + "a".repeat(53), "$2a$12$" + "a".repeat(54), "$2a$12$" + "!".repeat(53) }) {
			assertThatThrownBy(() -> new BootstrapProperties("n", "r", "u", badHash))
					.hasMessageContaining("BOOTSTRAP_ADMIN_PASSWORD_HASH").hasMessageNotContaining(badHash);
		}
	}
}
