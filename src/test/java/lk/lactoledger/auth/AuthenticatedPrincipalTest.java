package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class AuthenticatedPrincipalTest {

	// Given a Collection Center Staff or Admin role
	// When a principal has a collectionCenterId and no farmerId
	// Then it is built
	@Test
	void reqFuncAuth1_givenCollectionCenterRoles_whenCenterIdOnly_thenBuilt() {
		assertThat(new AuthenticatedPrincipal("s1", Role.COLLECTION_CENTER_STAFF, "c1", null).collectionCenterId())
				.isEqualTo("c1");
		assertThat(new AuthenticatedPrincipal("s1", Role.COLLECTION_CENTER_ADMIN, "c1", null).role())
				.isEqualTo(Role.COLLECTION_CENTER_ADMIN);
	}

	// Given a Collection Center Staff or Admin role
	// When the collectionCenterId is missing, blank, or a farmerId is also present
	// Then construction throws
	@Test
	void reqFuncAuth1_givenCollectionCenterRoles_whenCenterMissingOrFarmerPresent_thenRejected() {
		for (Role role : new Role[] { Role.COLLECTION_CENTER_STAFF, Role.COLLECTION_CENTER_ADMIN }) {
			assertThatThrownBy(() -> new AuthenticatedPrincipal("s1", role, null, null))
					.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> new AuthenticatedPrincipal("s1", role, " ", null))
					.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> new AuthenticatedPrincipal("s1", role, "c1", "f1"))
					.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> new AuthenticatedPrincipal("s1", role, null, "f1"))
					.isInstanceOf(IllegalArgumentException.class);
		}
	}

	// Given the FARMER role
	// When a principal has a farmerId only
	// Then it is built; with a collectionCenterId or without a farmerId it throws
	@Test
	void reqFuncAuth2_givenFarmerRole_whenCombinationsTried_thenOnlyFarmerIdAccepted() {
		assertThat(new AuthenticatedPrincipal("f1", Role.FARMER, null, "f1").farmerId()).isEqualTo("f1");
		assertThatThrownBy(() -> new AuthenticatedPrincipal("f1", Role.FARMER, "c1", "f1"))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AuthenticatedPrincipal("f1", Role.FARMER, "c1", null))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AuthenticatedPrincipal("f1", Role.FARMER, null, null))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AuthenticatedPrincipal("f1", Role.FARMER, null, ""))
				.isInstanceOf(IllegalArgumentException.class);
	}

	// Given the AGGREGATOR_MANAGEMENT role
	// When a principal has neither claim
	// Then it is built; with either claim it throws
	@Test
	void reqFuncAuth4_givenAggregatorManagementRole_whenCombinationsTried_thenNeitherClaimAccepted() {
		assertThat(new AuthenticatedPrincipal("o1", Role.AGGREGATOR_MANAGEMENT, null, null).role())
				.isEqualTo(Role.AGGREGATOR_MANAGEMENT);
		assertThatThrownBy(() -> new AuthenticatedPrincipal("o1", Role.AGGREGATOR_MANAGEMENT, "c1", null))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AuthenticatedPrincipal("o1", Role.AGGREGATOR_MANAGEMENT, null, "f1"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	// Given any role
	// When the identityId or role is missing
	// Then construction throws
	@Test
	void reqFuncAuth7_givenMissingIdentityOrRole_whenBuilt_thenRejected() {
		assertThatThrownBy(() -> new AuthenticatedPrincipal(null, Role.FARMER, null, "f1"))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AuthenticatedPrincipal(" ", Role.FARMER, null, "f1"))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AuthenticatedPrincipal("x", null, null, null))
				.isInstanceOf(IllegalArgumentException.class);
	}

	// Given the database ENUM values STAFF and ADMIN
	// When mapped through StaffRole
	// Then they become the two Collection Center roles, and anything else is rejected (ADR-0002 D4)
	@Test
	void reqFuncAuth1_givenDatabaseStaffRoleValues_whenMapped_thenCollectionCenterRoles() {
		assertThat(StaffRole.fromDatabaseValue("STAFF")).isEqualTo(Role.COLLECTION_CENTER_STAFF);
		assertThat(StaffRole.fromDatabaseValue("ADMIN")).isEqualTo(Role.COLLECTION_CENTER_ADMIN);
		assertThatThrownBy(() -> StaffRole.fromDatabaseValue("SUPERADMIN"))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
