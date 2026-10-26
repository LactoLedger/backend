package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import org.junit.jupiter.api.Test;

/**
 * TC-WB-FARMCC-01 (REQ-FUNC-FARMCC.8): no Farmer or Collection Center attribute exists outside knowledge_base.md §2.
 * Every record in the farmer and collectioncenter packages (requests, responses, views and internal values) may only
 * have components from the hand-typed allowlist below. The database side is checked by SchemaMatchesAppendixBTest and
 * is not repeated here.
 */
class Component2AttributesWhiteBoxTest {

	/**
	 * Typed by hand from knowledge_base.md §2, plus the request and view shapes of the Component 2 endpoints.
	 * Farmer: id, registered Collection Center, mobile number, phone type, contact details, consent flag and timestamp,
	 * bank details (request form or masked form), Portal eligibility, registration state. Collection Center: id, name,
	 * region. Staff/Admin account: id, username, role, center; password and credentialsHash only as input values.
	 */
	static final Set<String> ALLOWED = Set.of(
			// Farmer
			"farmerId", "collectionCenterId", "mobileNumber", "phoneType", "contactDetails",
			"consentSignatureCaptured", "consentTimestamp", "registrationComplete", "bankName", "accountNumber",
			"accountHolderName", "maskedAccountNumber", "bankDisbursementEligible", "farmerPortalEligible", "createdAt",
			// ADR-0015 D3, D6 (owner accepted erased_at on 2026-10-26): the erasure marker; the stored account number and
			// its last four characters, which only exist in the ACCESS export reader of the farmer package.
			"erasedAt", "protectedAccountNumber", "bankAccountLastFour",
			// Collection Center
			"name", "region", "disbursementFrequency",
			// Staff/Admin account
			"staffId", "username", "role", "password", "credentialsHash");

	/** Configuration of the bootstrap runner, not an entity attribute (ADR-0006 addendum 3). */
	private static final Set<String> NOT_ENTITY_TYPES = Set.of("BootstrapProperties");

	/** Record fixture with a component that no knowledge-base entity has. */
	record ExtraComponentFixture(String farmerId, String loyaltyPoints) {
	}

	record CleanFixture(String farmerId, String mobileNumber) {
	}

	/** An output type that leaks a name no Farmer view may carry. */
	record LeakyFarmerView(String farmerId, String ledgerBalance) {
	}

	/** Components that no Farmer output type (response, view, detail, list item) may ever carry (ADR-0006 addendum 4). */
	static final Set<String> FORBIDDEN_IN_VIEWS = Set.of("accountNumber", "ledgerBalance", "credentialsHash",
			"portalCredentialsHash");

	static boolean isOutputType(Class<?> type) {
		return type.getSimpleName().matches(".*(Response|View|Detail|ListItem)");
	}

	/** "Type.component" for every forbidden component in an output type. */
	static List<String> forbiddenInViews(List<Class<?>> types, Set<String> forbidden) {
		return types.stream().filter(Class::isRecord).filter(Component2AttributesWhiteBoxTest::isOutputType)
				.flatMap(t -> Arrays.stream(t.getRecordComponents()).map(RecordComponent::getName)
						.filter(forbidden::contains).map(n -> t.getSimpleName() + "." + n))
				.toList();
	}

	/** "Type.component" for every record component that is not in the allowlist. */
	static List<String> unknownComponents(List<Class<?>> types, Set<String> allowed) {
		return types.stream().filter(Class::isRecord)
				.flatMap(t -> Arrays.stream(t.getRecordComponents()).map(RecordComponent::getName)
						.filter(n -> !allowed.contains(n)).map(n -> t.getSimpleName() + "." + n))
				.toList();
	}

	private static List<Class<?>> component2Records() {
		JavaClasses classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("lk.lactoledger.farmer", "lk.lactoledger.collectioncenter");
		return classes.stream().filter(JavaClass::isRecord).filter(c -> !NOT_ENTITY_TYPES.contains(c.getSimpleName()))
				.<Class<?>>map(JavaClass::reflect).toList();
	}

	// Given a fixture record with an extra component and one without
	// When the rule is applied
	// Then only the extra component is reported (so the rule can fail)
	@Test
	void reqFuncFarmcc8_tcWbFarmcc01_givenFixtureRecords_whenRuleApplied_thenOnlyExtraComponentReported() {
		assertThat(unknownComponents(List.of(ExtraComponentFixture.class, CleanFixture.class), ALLOWED))
				.containsExactly("ExtraComponentFixture.loyaltyPoints");
	}

	// Given every record in the farmer and collectioncenter packages
	// When listing their components
	// Then each one is in the allowlist derived from knowledge_base.md §2
	@Test
	void reqFuncFarmcc8_tcWbFarmcc01_givenComponent2Records_whenListingComponents_thenAllInKnowledgeBase() {
		List<Class<?>> types = component2Records();
		assertThat(types).extracting(Class::getSimpleName).contains("FarmerResponse", "RegisterFarmerRequest",
				"BankDetailsRequest", "BankDetailsView", "PhoneTypeView", "CollectionCenter",
				"CreateCollectionCenterRequest", "CreateStaffRequest", "StaffAccountView");
		assertThat(unknownComponents(types, ALLOWED)).isEmpty();
	}

	// Given a fixture view with a ledgerBalance component and a clean fixture
	// When the negative rule is applied
	// Then only the leaky view is reported (so the rule can fail)
	@Test
	void reqFuncFarmcc8_tcWbFarmcc01_givenFixtureViews_whenNegativeRuleApplied_thenOnlyLeakyViewReported() {
		assertThat(forbiddenInViews(List.of(LeakyFarmerView.class, CleanFixture.class), FORBIDDEN_IN_VIEWS))
				.containsExactly("LeakyFarmerView.ledgerBalance");
	}

	// Given every output type in the farmer and collectioncenter packages
	// When looking for account number, ledger balance and credential components
	// Then none exists (the request record BankDetailsRequest may carry accountNumber: it is input, not output)
	@Test
	void reqFuncFarmcc8_tcWbFarmcc01_givenComponent2OutputTypes_whenLookingForSecrets_thenNone() {
		List<Class<?>> types = component2Records();
		assertThat(types).extracting(Class::getSimpleName).contains("FarmerDetail", "FarmerListItem", "FarmerResponse",
				"BankDetailsView", "StaffAccountView");
		assertThat(forbiddenInViews(types, FORBIDDEN_IN_VIEWS)).isEmpty();
	}
}
