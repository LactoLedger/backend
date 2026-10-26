package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;

/**
 * REQ-FUNC-PDPA.6 (no Data Protection Officer at solo-developer pilot scale, Constraint 5) with REQ-FUNC-AUTH.7 (exactly
 * the four roles, no super administrator). The code has no DPO role and no DPO or super-administrator action. The trigger
 * threshold at which a DPO becomes required stays open (TBD-10), so this proves the pilot posture only.
 */
class NoDpoOrSuperAdminTest {

	private static final List<String> FORBIDDEN_WORDS = List.of("DPO", "DATA_PROTECTION", "SUPER", "ROOT", "SYSTEM_ADMIN",
			"GLOBAL_ADMIN");

	// Given the Role enum
	// When its values are listed
	// Then they are exactly the four roles of the SRS
	@Test
	void reqFuncPdpa6_givenRoleEnum_whenListed_thenExactlyTheFourSrsRoles() {
		assertThat(Arrays.stream(Role.values()).map(Enum::name)).containsExactlyInAnyOrder("FARMER",
				"COLLECTION_CENTER_STAFF", "COLLECTION_CENTER_ADMIN", "AGGREGATOR_MANAGEMENT");
	}

	// Given the roles and the Admin-only actions
	// When their names are searched for a DPO or a super administrator
	// Then none is found (REQ-FUNC-PDPA.6, REQ-FUNC-AUTH.7)
	@Test
	void reqFuncPdpa6_givenRolesAndAdminOnlyActions_whenSearchedForDpoOrSuperAdmin_thenNone() {
		List<String> names = Arrays.stream(Role.values()).map(Enum::name).toList();

		for (String name : names) {
			assertThat(isForbidden(name)).as("role %s", name).isFalse();
		}
		assertThat(AdminOnlyActions.ACTIONS).isNotEmpty();
		for (String action : AdminOnlyActions.ACTIONS) {
			assertThat(isForbidden(action)).as("action %s", action).isFalse();
		}
	}

	// Given the search rule itself
	// When it sees a DPO or a super administrator name
	// Then it flags it, so the test above cannot pass vacuously
	@Test
	void reqFuncPdpa6_givenForbiddenNames_whenChecked_thenFlagged() {
		assertThat(isForbidden("APPOINT_DPO")).isTrue();
		assertThat(isForbidden("SUPER_ADMIN")).isTrue();
		assertThat(isForbidden("DATA_PROTECTION_OFFICER")).isTrue();
		assertThat(isForbidden("FULFIL_DATA_SUBJECT_REQUEST")).isFalse();
	}

	private static boolean isForbidden(String name) {
		String upper = name.toUpperCase(Locale.ROOT);
		return FORBIDDEN_WORDS.stream().anyMatch(upper::contains);
	}
}
