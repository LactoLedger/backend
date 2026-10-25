package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.collectioncenter.CollectionCenterService;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.ledger.LedgerService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

/**
 * DisbursementService.createCorrectingDisbursement (REQ-FUNC-DISB.9, Rule 7 item 3, SRS Appendix C.3 CreateCorrecting
 * Disbursement; ADR-0012 D1). It is a thin wrapper over createDisbursement: the same repository insert for the same
 * request, no touch of any original or Reversal, no Ledger lock or mutation. It has no route, so the role and transaction
 * annotations are checked by reflection. Fake ids and amounts only.
 * Traceability (SRS Appendix F): TC-BB-DISB-09, TC-WB-DISB-09.
 */
class DisbursementServiceCorrectionTest {

	private static final CenterScope SCOPE = new CenterScope("center-1");
	private static final LocalDate DATE = LocalDate.of(2026, 10, 25);

	// ---- fixtures for the reflection rule -----------------------------------------------------------------

	abstract static class AnnotatedFixture {
		@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_DISBURSEMENT)
		@Transactional
		abstract void create();
	}

	abstract static class NoTransactionFixture {
		@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_DISBURSEMENT)
		abstract void create();
	}

	abstract static class NoRoleFixture {
		@Transactional
		abstract void create();
	}

	abstract static class WrongActionFixture {
		@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CONFIRM_DISBURSEMENT)
		@Transactional
		abstract void create();
	}

	abstract static class ReadOnlyFixture {
		@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_DISBURSEMENT)
		@Transactional(readOnly = true)
		abstract void create();
	}

	/** True when the method carries the Admin role for CREATE_DISBURSEMENT and a read-write @Transactional. */
	static boolean carriesCreateRules(Method method) {
		RequiresCollectionCenterAdmin role = method.getAnnotation(RequiresCollectionCenterAdmin.class);
		Transactional transaction = method.getAnnotation(Transactional.class);
		return role != null && AdminOnlyActions.CREATE_DISBURSEMENT.equals(role.action()) && transaction != null
				&& !transaction.readOnly();
	}

	private static Method create(Class<?> type) throws NoSuchMethodException {
		return type.getDeclaredMethod("create");
	}

	// ---- tests --------------------------------------------------------------------------------------------

	private CollectionCenterService centers;
	private LedgerService ledger;
	private ProofStorage storage;
	private DisbursementRepository repository;
	private DisbursementService service;

	@BeforeEach
	void setUp() {
		centers = mock(CollectionCenterService.class);
		ledger = mock(LedgerService.class);
		storage = mock(ProofStorage.class);
		repository = mock(DisbursementRepository.class);
		service = new DisbursementService(centers, mock(FarmerCCService.class), ledger, repository, storage,
				mock(ProofFileValidator.class), mock(TransactionOperations.class), Clock.systemUTC());
		when(centers.findDisbursementFrequency(SCOPE)).thenReturn(DisbursementFrequency.MONTHLY);
		when(repository.insert(any(), any())).thenReturn("new-1");
		when(repository.findById(SCOPE, "new-1")).thenAnswer(call -> Optional.of(new Disbursement("new-1", "farmer-1",
				"staff-1", DisbursementMethod.CASH, new BigDecimal("25.00"), DATE, DisbursementFrequency.MONTHLY,
				DisbursementStatus.INITIATED, null)));
		when(ledger.wouldGoNegative(any(), any(), any())).thenReturn(false);
	}

	private static DisbursementRequest request() {
		return new DisbursementRequest("farmer-1", DisbursementMethod.CASH, new BigDecimal("25"), DATE,
				DisbursementFrequency.MONTHLY);
	}

	// Given a request for the same Farmer after a Reversal
	// When the correcting Disbursement is created, and the same request goes through createDisbursement
	// Then both make exactly the same repository insert and return the same INITIATED response with the new id
	@Test
	void reqFuncDisb9_givenSameRequest_whenCorrecting_thenSameInsertAsCreateAndNewInitiatedRecord() {
		DisbursementResponse corrected = service.createCorrectingDisbursement(SCOPE, "staff-1", request());
		DisbursementResponse created = service.createDisbursement(SCOPE, "staff-1", request());

		NewDisbursement expected = new NewDisbursement("farmer-1", "staff-1", DisbursementMethod.CASH,
				new BigDecimal("25.00"), DATE, DisbursementFrequency.MONTHLY);
		verify(repository, org.mockito.Mockito.times(2)).insert(SCOPE, expected);
		assertThat(corrected).isEqualTo(created);
		assertThat(corrected.status()).isEqualTo(DisbursementStatus.INITIATED);
		assertThat(corrected.disbursementId()).isEqualTo("new-1");
	}

	// Given any correcting Disbursement
	// When it is created
	// Then the repository is only asked to insert and to read back the NEW row, the Ledger is only asked the pre-check
	//      question, and no file storage is touched: nothing reads, flags, moves or reverses an original or a Reversal
	@Test
	void reqFuncDisb9_givenCorrection_whenCreated_thenOriginalAndReversalNeverTouched() {
		service.createCorrectingDisbursement(SCOPE, "staff-1", request());

		assertThat(mockingDetails(repository).getInvocations()).extracting(i -> i.getMethod().getName())
				.containsOnly("insert", "findById");
		assertThat(mockingDetails(repository).getInvocations().stream()
				.filter(i -> i.getMethod().getName().equals("findById")).map(i -> i.getArgument(1)))
				.containsOnly("new-1");
		assertThat(mockingDetails(ledger).getInvocations()).extracting(i -> i.getMethod().getName())
				.containsOnly("wouldGoNegative");
		verifyNoInteractions(storage);
	}

	// Given the wrapper method
	// When its annotations are read by reflection
	// Then it carries @RequiresCollectionCenterAdmin(CREATE_DISBURSEMENT) and a read-write @Transactional, because a call
	//      from inside the class bypasses the proxy and would skip both
	@Test
	void reqFuncDisb9_givenWrapperMethod_whenReadingAnnotations_thenSameRulesAsCreate() throws Exception {
		Method wrapper = DisbursementService.class.getMethod("createCorrectingDisbursement", CallerScope.class,
				String.class, DisbursementRequest.class);
		Method create = DisbursementService.class.getMethod("createDisbursement", CallerScope.class, String.class,
				DisbursementRequest.class);

		assertThat(carriesCreateRules(wrapper)).isTrue();
		assertThat(carriesCreateRules(create)).isTrue();
	}

	// Given fixtures that lack the Transactional, lack the role, name another action, or are read-only
	// When the rule is applied
	// Then only the fully annotated fixture passes (so the rule can fail)
	@Test
	void reqFuncDisb9_givenFixtures_whenReflectionRuleApplied_thenOnlyFullyAnnotatedPasses() throws Exception {
		assertThat(carriesCreateRules(create(AnnotatedFixture.class))).isTrue();
		assertThat(carriesCreateRules(create(NoTransactionFixture.class))).isFalse();
		assertThat(carriesCreateRules(create(NoRoleFixture.class))).isFalse();
		assertThat(carriesCreateRules(create(WrongActionFixture.class))).isFalse();
		assertThat(carriesCreateRules(create(ReadOnlyFixture.class))).isFalse();
	}
}
