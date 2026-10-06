package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.junit.jupiter.api.Test;

class CallerScopeTest {

	// Given a Staff, an Admin, a Farmer and an Aggregator Management principal
	// When the scope is derived
	// Then Staff and Admin get the same CenterScope, the Farmer a FarmerScope, Aggregator Management an AggregateScope
	@Test
	void reqFuncAuth3_givenEachRole_whenScopeDerived_thenMatchingScopeType() {
		assertThat(CallerScope.from(new AuthenticatedPrincipal("s", Role.COLLECTION_CENTER_STAFF, "cx", null)))
				.isEqualTo(new CenterScope("cx"));
		assertThat(CallerScope.from(new AuthenticatedPrincipal("a", Role.COLLECTION_CENTER_ADMIN, "cx", null)))
				.isEqualTo(new CenterScope("cx"));
		assertThat(CallerScope.from(new AuthenticatedPrincipal("f", Role.FARMER, null, "fa")))
				.isEqualTo(new FarmerScope("fa"));
		assertThat(CallerScope.from(new AuthenticatedPrincipal("o", Role.AGGREGATOR_MANAGEMENT, null, null)))
				.isEqualTo(new AggregateScope());
	}

	// Given a scope that carries an id
	// When it is printed
	// Then the id does not appear
	@Test
	void reqFuncAuth3_givenScopeWithId_whenPrinted_thenIdNotShown() {
		assertThat(new CenterScope("secret-center-id").toString()).doesNotContain("secret-center-id");
		assertThat(new FarmerScope("secret-farmer-id").toString()).doesNotContain("secret-farmer-id");
	}

	@Provide
	Arbitrary<AuthenticatedPrincipal> principals() {
		Arbitrary<String> ids = Arbitraries.strings().alpha().numeric().ofMinLength(1).ofMaxLength(36);
		return Arbitraries.oneOf(
				ids.map(id -> new AuthenticatedPrincipal(id, Role.FARMER, null, id)),
				Combinators.combine(ids, ids,
						Arbitraries.of(Role.COLLECTION_CENTER_STAFF, Role.COLLECTION_CENTER_ADMIN))
						.as((id, center, role) -> new AuthenticatedPrincipal(id, role, center, null)),
				ids.map(id -> new AuthenticatedPrincipal(id, Role.AGGREGATOR_MANAGEMENT, null, null)));
	}

	// Given any valid principal
	// When the scope is derived
	// Then it is the scope type of its role, carries exactly the id of its own claim, and no role maps to a wrong type
	@Property
	void reqFuncAuth3_givenAnyPrincipal_whenScopeDerived_thenRightTypeAndOwnIdOnly(
			@ForAll("principals") AuthenticatedPrincipal p) {
		CallerScope scope = CallerScope.from(p);
		switch (p.role()) {
			case FARMER -> assertThat(scope).isEqualTo(new FarmerScope(p.farmerId()));
			case COLLECTION_CENTER_STAFF, COLLECTION_CENTER_ADMIN ->
				assertThat(scope).isEqualTo(new CenterScope(p.collectionCenterId()));
			case AGGREGATOR_MANAGEMENT -> assertThat(scope).isEqualTo(new AggregateScope());
		}
		assertThat(scope instanceof CenterScope).isEqualTo(p.role().isCollectionCenterRole());
		assertThat(scope instanceof FarmerScope).isEqualTo(p.role() == Role.FARMER);
		assertThat(scope instanceof AggregateScope).isEqualTo(p.role() == Role.AGGREGATOR_MANAGEMENT);
	}
}
