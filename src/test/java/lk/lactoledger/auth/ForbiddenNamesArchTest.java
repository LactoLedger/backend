package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import org.junit.jupiter.api.Test;

/**
 * REQ-FUNC-AUTH.7 / TC-WB-AUTH-02: no generic or foreign-vocabulary type may exist in lk.lactoledger, in main or test
 * sources. Guards every later prompt. The name rule is a pure function so the test can be shown to fail.
 * "Customer" is included because REQ-FUNC-AUTH.7 itself names it.
 */
class ForbiddenNamesArchTest {

	private static final Set<String> FORBIDDEN = Set.of("user", "superadmin", "account", "wallet", "depot", "branch",
			"site", "order", "transaction", "delivery", "client", "customer");

	/** Pure rule: true when a simple type name equals a forbidden name, ignoring case. */
	static boolean isForbiddenName(String simpleName) {
		return simpleName != null && FORBIDDEN.contains(simpleName.toLowerCase(Locale.ROOT));
	}

	// Given sample names
	// When the rule is applied
	// Then forbidden names match in any case, and near-misses and legal names do not (so the rule can fail)
	@Test
	void reqFuncAuth7_tcWbAuth02_givenSampleNames_whenRuleApplied_thenOnlyExactForbiddenNamesMatch() {
		for (String name : List.of("User", "user", "USER", "SuperAdmin", "Account", "Wallet", "Depot", "Branch", "Site",
				"Order", "Transaction", "Delivery", "Client", "Customer", "cLiEnT")) {
			assertThat(isForbiddenName(name)).as(name).isTrue();
		}
		for (String name : List.of("Role", "UserRepository", "Farmer", "FarmerPortalSession", "Disbursement",
				"LedgerEntry", "OrderBy", "Users", "AccountStatement", "", "Collection_Center", "Staff")) {
			assertThat(isForbiddenName(name)).as(name).isFalse();
		}
		assertThat(isForbiddenName(null)).isFalse();
	}

	// Given every class, interface, enum, record and nested type under lk.lactoledger (main and test)
	// When their simple names are checked
	// Then none is a forbidden name
	@Test
	void reqFuncAuth7_tcWbAuth02_givenAllTypesInProject_whenCheckingSimpleNames_thenNoForbiddenName() {
		JavaClasses classes = new ClassFileImporter().importPackages("lk.lactoledger");
		assertThat(classes.contain(Role.class.getName())).as("main sources imported").isTrue();
		assertThat(classes.contain(ForbiddenNamesArchTest.class.getName())).as("test sources imported").isTrue();
		List<String> offenders = classes.stream().map(JavaClass::getSimpleName)
				.filter(ForbiddenNamesArchTest::isForbiddenName).toList();
		assertThat(offenders).as("forbidden type names").isEmpty();
	}

	// Given the Role enum
	// When its constants are listed
	// Then they are exactly the four values of SRS 4.3.1 (ADR-0002, D4)
	@Test
	void reqFuncAuth7_tcWbAuth02_givenRoleEnum_whenListingConstants_thenExactlyTheFourSrsValues() {
		assertThat(Arrays.stream(Role.values()).map(Enum::name)).containsExactlyInAnyOrder("FARMER",
				"COLLECTION_CENTER_STAFF", "COLLECTION_CENTER_ADMIN", "AGGREGATOR_MANAGEMENT");
	}
}
