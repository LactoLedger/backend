package lk.lactoledger.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** TC-WB-PORTAL-03: the foreign-scope guard over arbitrary parameter maps (REQ-FUNC-PORTAL.10, ADR-0014 D2). Fake ids. */
class PortalScopeGuardPropertyTest {

	private static final String OWN = "farmer-own";
	private final PortalScopeGuard guard = new PortalScopeGuard();

	@Provide
	Arbitrary<Map<String, String[]>> harmlessParameters() {
		return Arbitraries.maps(Arbitraries.of("page", "limit", "sort", "x"),
				Arbitraries.strings().alpha().ofMaxLength(8).array(String[].class).ofMinSize(1).ofMaxSize(3))
				.ofMaxSize(4);
	}

	@Provide
	Arbitrary<String> otherFarmerId() {
		return Arbitraries.strings().alpha().numeric().ofMinLength(0).ofMaxLength(12).filter(id -> !OWN.equals(id));
	}

	private static Map<String, String[]> with(Map<String, String[]> base, String key, String... values) {
		Map<String, String[]> copy = new HashMap<>(base);
		copy.put(key, values);
		return copy;
	}

	// Given any parameter map that includes a collectionCenterId with any value
	// When the guard checks it
	// Then it is always rejected, whatever else the map holds
	@Property(tries = 300)
	void reqFuncPortal10_givenAnyMapWithCollectionCenterId_whenChecked_thenAlwaysRejected(
			@ForAll("harmlessParameters") Map<String, String[]> base, @ForAll String value) {
		assertThatThrownBy(() -> guard.check(OWN, with(base, "collectionCenterId", value)))
				.isInstanceOf(NotAuthorizedResourceException.class)
				.hasMessage("Not authorized to access this resource");
	}

	// Given any parameter map with a farmerId other than the caller's own (alone or beside the caller's own)
	// When the guard checks it
	// Then it is always rejected
	@Property(tries = 300)
	void reqFuncPortal10_givenAnyMapWithOtherFarmerId_whenChecked_thenAlwaysRejected(
			@ForAll("harmlessParameters") Map<String, String[]> base, @ForAll("otherFarmerId") String other) {
		assertThatThrownBy(() -> guard.check(OWN, with(base, "farmerId", other)))
				.isInstanceOf(NotAuthorizedResourceException.class);
		assertThatThrownBy(() -> guard.check(OWN, with(base, "farmerId", OWN, other)))
				.isInstanceOf(NotAuthorizedResourceException.class);
	}

	// Given any parameter map with no collectionCenterId, and a farmerId that is absent or only the caller's own
	// When the guard checks it
	// Then it is always accepted
	@Property(tries = 300)
	void reqFuncPortal10_givenMapWithOnlyOwnOrNoFarmerId_whenChecked_thenAlwaysAccepted(
			@ForAll("harmlessParameters") Map<String, String[]> base) {
		guard.check(OWN, base);
		guard.check(OWN, with(base, "farmerId", OWN));
		guard.check(OWN, with(base, "farmerId", OWN, OWN));
		assertThat(base).doesNotContainKeys("farmerId", "collectionCenterId");
	}
}
