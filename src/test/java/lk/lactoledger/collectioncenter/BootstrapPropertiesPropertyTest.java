package lk.lactoledger.collectioncenter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** Property tests (jqwik) for the BOOTSTRAP_* variables. All values are fake. */
class BootstrapPropertiesPropertyTest {

	private static final String ALPHABET = "./ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

	@Provide
	Arbitrary<Boolean> flag() {
		return Arbitraries.of(true, false);
	}

	@Provide
	Arbitrary<String> bcryptShaped() {
		Arbitrary<String> prefix = Arbitraries.of("$2a$", "$2b$", "$2y$");
		Arbitrary<String> cost = Arbitraries.integers().between(4, 31).map(i -> String.format("%02d", i));
		Arbitrary<String> body = Arbitraries.strings().withChars(ALPHABET.toCharArray()).ofLength(53);
		return Combinators.combine(prefix, cost, body).as((p, c, b) -> p + c + "$" + b);
	}

	// Given any mix of set and blank variables that is neither all blank nor all set
	// When the properties are created
	// Then it always fails
	@Property(tries = 100)
	void reqFuncFarmcc6_tbd18_givenAnyPartialConfiguration_whenCreating_thenAlwaysFails(@ForAll("flag") boolean name,
			@ForAll("flag") boolean region, @ForAll("flag") boolean username, @ForAll("flag") boolean hash) {
		boolean allSet = name && region && username && hash;
		boolean noneSet = !name && !region && !username && !hash;
		if (allSet || noneSet) {
			assertThat(new BootstrapProperties(value(name, "Kandy"), value(region, "Central"), value(username, "boss"),
					value(hash, BootstrapPropertiesTest.HASH)).enabled()).isEqualTo(allSet);
		}
		else {
			assertThatThrownBy(() -> new BootstrapProperties(value(name, "Kandy"), value(region, "Central"),
					value(username, "boss"), value(hash, BootstrapPropertiesTest.HASH)))
					.isInstanceOf(IllegalStateException.class);
		}
	}

	// Given any BCrypt-shaped hash ($2a$, $2b$ or $2y$, any two-digit cost, 53 alphabet characters)
	// When the properties are created
	// Then the hash is accepted
	@Property(tries = 200)
	void reqFuncFarmcc6_tbd18_givenAnyBcryptShapedHash_whenCreating_thenAccepted(@ForAll("bcryptShaped") String hash) {
		assertThat(hash).hasSize(60);
		assertThat(new BootstrapProperties("Kandy", "Central", "boss", hash).adminPasswordHash()).isEqualTo(hash);
	}

	private static String value(boolean set, String value) {
		return set ? value : "";
	}
}
