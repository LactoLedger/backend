package lk.lactoledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.common.ResourceNotFoundException;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;

/**
 * LedgerService with a mocked repository: no database, no Spring (REQ-FUNC-LEDGER.2 to .6; ADR-0007 L2 to L5).
 * Fake ids and amounts only.
 * Traceability (SRS Appendix F): TC-BB-LEDGER-02, TC-BB-LEDGER-03, TC-BB-LEDGER-04, TC-BB-LEDGER-05,
 * TC-BB-LEDGER-01, TC-BB-LEDGER-06, TC-WB-LEDGER-01, TC-WB-LEDGER-02, TC-WB-LEDGER-03.
 */
class LedgerServiceTest {

	private static final Instant NOW = Instant.parse("2026-10-18T04:30:15.987Z");
	private static final LocalDateTime NOW_TRUNCATED = LocalDateTime.of(2026, 10, 18, 4, 30, 15);
	private static final CenterScope SCOPE = new CenterScope("center-1");
	private static final String FARMER = "farmer-1";
	private static final String INTAKE = "intake-1";
	private static final String DISBURSEMENT = "disbursement-1";

	private LedgerRepository repository;
	private LedgerService service;

	@BeforeEach
	void setUp() {
		repository = mock(LedgerRepository.class);
		service = new LedgerService(repository, Clock.fixed(NOW, ZoneOffset.UTC));
	}

	private LockedLedger locked(String balance) {
		when(repository.lockBalance(SCOPE, FARMER)).thenReturn(Optional.of(new BigDecimal(balance)));
		return service.lockLedger(SCOPE, FARMER);
	}

	private void whenWritesSucceed() {
		when(repository.updateBalance(any(), any(), any())).thenReturn(1);
		when(repository.insertIntakeIncrease(any(), any(), any(), any(), any(), any(), any())).thenReturn(1);
	}

	private void verifyNoWrites() {
		verify(repository, org.mockito.Mockito.never()).updateBalance(any(), any(), any());
		verify(repository, org.mockito.Mockito.never()).insertIntakeIncrease(any(), any(), any(), any(), any(),
				any(), any());
	}

	// Given a Farmer in the caller's center
	// When the Ledger is locked
	// Then a LockedLedger is returned that holds the balance read under the lock, and prints nothing sensitive
	@Test
	void reqFuncLedger5_givenFarmerInScope_whenLocking_thenLockedLedgerWithBalance() {
		LockedLedger ledger = locked("500.00");

		assertThat(ledger.balance()).isEqualTo(new BigDecimal("500.00"));
		assertThat(ledger.farmerId()).isEqualTo(FARMER);
		assertThat(ledger.scope()).isSameAs(SCOPE);
		assertThat(ledger.toString()).isEqualTo("LockedLedger");
	}

	// Given a Farmer that is missing or outside the caller's center (the repository finds nothing)
	// When the Ledger is locked
	// Then ResourceNotFoundException, the same for both (ADR-0005 G5)
	@Test
	void reqFuncLedger5_givenNoSuchFarmerInScope_whenLocking_thenResourceNotFound() {
		when(repository.lockBalance(SCOPE, FARMER)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.lockLedger(SCOPE, FARMER)).isInstanceOf(ResourceNotFoundException.class);
	}

	// Given a Farmer scope or an Aggregate scope
	// When the Ledger is locked or applied
	// Then the repository's refusal is passed on and nothing is written
	@Test
	void reqFuncLedger5_givenNonCenterScope_whenUsingLedger_thenAccessDeniedAndNoWrite() {
		CallerScope[] refused = { new FarmerScope(FARMER), new AggregateScope() };
		for (CallerScope scope : refused) {
			when(repository.lockBalance(scope, FARMER)).thenThrow(new AccessDeniedException("no"));
			assertThatThrownBy(() -> service.lockLedger(scope, FARMER)).isInstanceOf(AccessDeniedException.class);

			LockedLedger forged = new LockedLedger(scope, FARMER, new BigDecimal("1.00"));
			when(repository.existsEntryForIntake(scope, FARMER, INTAKE)).thenThrow(new AccessDeniedException("no"));
			assertThatThrownBy(() -> service.applyIntakeIncrease(forged, INTAKE, new BigDecimal("1.00")))
					.isInstanceOf(AccessDeniedException.class);
		}
		verifyNoWrites();
	}

	// Given a locked Ledger with balance 500.00
	// When an increase of 125.50 is applied for an Intake
	// Then the balance 625.50 is written once, one INTAKE_INCREASE entry is appended with the exact arguments, and
	//      the result holds that entry id and balance
	@Test
	void reqFuncLedger2_givenLockedLedger_whenApplyingIncrease_thenBalanceAndEntryWrittenExactly() {
		whenWritesSucceed();
		LockedLedger ledger = locked("500.00");

		LedgerEntryResult result = service.applyIntakeIncrease(ledger, INTAKE, new BigDecimal("125.5"));

		BigDecimal expected = new BigDecimal("625.50");
		assertThat(result.resultingBalance()).isEqualTo(expected);
		ArgumentCaptor<String> entryId = ArgumentCaptor.forClass(String.class);
		verify(repository).lockBalance(SCOPE, FARMER);
		verify(repository).existsEntryForIntake(SCOPE, FARMER, INTAKE);
		verify(repository).updateBalance(SCOPE, FARMER, expected);
		verify(repository).insertIntakeIncrease(org.mockito.ArgumentMatchers.eq(SCOPE), entryId.capture(),
				org.mockito.ArgumentMatchers.eq(FARMER), org.mockito.ArgumentMatchers.eq(INTAKE),
				org.mockito.ArgumentMatchers.eq(new BigDecimal("125.50")),
				org.mockito.ArgumentMatchers.eq(expected), org.mockito.ArgumentMatchers.eq(NOW_TRUNCATED));
		assertThat(result.ledgerEntryId()).isEqualTo(entryId.getValue());
		assertThat(java.util.UUID.fromString(entryId.getValue())).isNotNull();
		assertThat(result.toString()).isEqualTo("LedgerEntryResult");
		verifyNoMoreInteractions(repository);
	}

	// Given a locked Ledger and a zero payout
	// When the increase is applied
	// Then the balance is unchanged but the entry is still appended
	@Test
	void reqFuncLedger2_givenZeroAmount_whenApplying_thenEntryAppendedWithSameBalance() {
		whenWritesSucceed();
		LockedLedger ledger = locked("10.00");

		LedgerEntryResult result = service.applyIntakeIncrease(ledger, INTAKE, BigDecimal.ZERO);

		assertThat(result.resultingBalance()).isEqualTo(new BigDecimal("10.00"));
		verify(repository).insertIntakeIncrease(org.mockito.ArgumentMatchers.eq(SCOPE), any(),
				org.mockito.ArgumentMatchers.eq(FARMER), org.mockito.ArgumentMatchers.eq(INTAKE),
				org.mockito.ArgumentMatchers.eq(new BigDecimal("0.00")),
				org.mockito.ArgumentMatchers.eq(new BigDecimal("10.00")), any());
	}

	// Given a locked Ledger
	// When the amount is null, negative, over-scale or too large, or the intake id is missing
	// Then it is rejected and no write is made (REQ-FUNC-LEDGER.2)
	@Test
	void reqFuncLedger2_givenInvalidInput_whenApplying_thenRejectedBeforeAnyWrite() {
		LockedLedger ledger = locked("10.00");
		BigDecimal[] amounts = { null, new BigDecimal("-0.01"), new BigDecimal("1.001"),
				new BigDecimal("10000000000000.00") };
		for (BigDecimal amount : amounts) {
			assertThatThrownBy(() -> service.applyIntakeIncrease(ledger, INTAKE, amount))
					.isInstanceOf(IllegalArgumentException.class).hasMessage(LedgerArithmetic.INVALID_AMOUNT);
		}
		for (String intake : new String[] { null, "", "  " }) {
			assertThatThrownBy(() -> service.applyIntakeIncrease(ledger, intake, BigDecimal.ONE))
					.isInstanceOf(IllegalArgumentException.class).hasMessage(LedgerService.INTAKE_ID_REQUIRED);
		}
		verifyNoWrites();
		verify(repository, org.mockito.Mockito.never()).existsEntryForIntake(any(), any(), any());
	}

	// Given a locked Ledger at the column maximum
	// When any positive amount is applied
	// Then it fails as an illegal state and nothing is written
	@Test
	void reqFuncLedger2_givenResultThatDoesNotFit_whenApplying_thenIllegalStateAndNoWrite() {
		LockedLedger ledger = locked("9999999999999.99");

		assertThatThrownBy(() -> service.applyIntakeIncrease(ledger, INTAKE, new BigDecimal("0.01")))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerArithmetic.BALANCE_OVERFLOW);
		verifyNoWrites();
	}

	// Given an Intake that already has an INTAKE_INCREASE entry
	// When a second increase is applied for it
	// Then it fails with the fixed message and nothing is written; the ledger can still be used
	@Test
	void reqFuncLedger2_givenIntakeAlreadyApplied_whenApplyingAgain_thenRejectedAndNothingWritten() {
		when(repository.existsEntryForIntake(SCOPE, FARMER, INTAKE)).thenReturn(true);
		LockedLedger ledger = locked("10.00");

		assertThatThrownBy(() -> service.applyIntakeIncrease(ledger, INTAKE, BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.DUPLICATE_INTAKE);
		verifyNoWrites();

		when(repository.existsEntryForIntake(SCOPE, FARMER, "intake-2")).thenReturn(false);
		whenWritesSucceed();
		assertThat(service.applyIntakeIncrease(ledger, "intake-2", BigDecimal.ONE).resultingBalance())
				.isEqualTo(new BigDecimal("11.00"));
	}

	// Given a LockedLedger that was already applied
	// When it is applied again for another intake
	// Then it is refused (its balance is stale), with no second write
	@Test
	void reqFuncLedger2_givenLedgerAlreadyApplied_whenApplyingAgain_thenRefusedAsStale() {
		whenWritesSucceed();
		LockedLedger ledger = locked("10.00");
		service.applyIntakeIncrease(ledger, INTAKE, BigDecimal.ONE);

		assertThatThrownBy(() -> service.applyIntakeIncrease(ledger, "intake-2", BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class);
		verify(repository).updateBalance(any(), any(), any());
		verify(repository).insertIntakeIncrease(any(), any(), any(), any(), any(), any(), any());
	}

	// Given the repository matches no Farmer row on update, or no Intake of that Farmer on insert
	// When the increase is applied
	// Then it fails as an illegal state (the caller's transaction rolls back)
	@Test
	void reqFuncLedger2_givenWriteMatchesNothing_whenApplying_thenIllegalState() {
		when(repository.updateBalance(any(), any(), any())).thenReturn(0);
		assertThatThrownBy(() -> service.applyIntakeIncrease(locked("10.00"), INTAKE, BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.WRITE_FAILED);
		verify(repository, org.mockito.Mockito.never()).insertIntakeIncrease(any(), any(), any(), any(), any(),
				any(), any());

		when(repository.updateBalance(any(), any(), any())).thenReturn(1);
		when(repository.insertIntakeIncrease(any(), any(), any(), any(), any(), any(), any())).thenReturn(0);
		assertThatThrownBy(() -> service.applyIntakeIncrease(locked("10.00"), INTAKE, BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.INTAKE_NOT_FOR_FARMER);
	}

	private void whenDecreaseWritesSucceed() {
		when(repository.updateBalance(any(), any(), any())).thenReturn(1);
		when(repository.insertDisbursementDecrease(any(), any(), any(), any(), any(), any(), any())).thenReturn(1);
	}

	private void verifyNoDecreaseWrites() {
		verify(repository, org.mockito.Mockito.never()).updateBalance(any(), any(), any());
		verify(repository, org.mockito.Mockito.never()).insertDisbursementDecrease(any(), any(), any(), any(),
				any(), any(), any());
	}

	// Given a locked Ledger with balance 500.00
	// When a decrease of 200 is applied for a Disbursement
	// Then the checks run before the writes, the balance 300.00 is written once, one entry is appended with the exact
	//      arguments, and the result holds that entry id and balance
	@Test
	void reqFuncLedger3_givenLockedLedger_whenApplyingDecrease_thenCheckedThenBalanceAndEntryWritten() {
		whenDecreaseWritesSucceed();
		LockedLedger ledger = locked("500.00");

		LedgerEntryResult result = service.applyDisbursementDecrease(ledger, DISBURSEMENT, new BigDecimal("200"));

		BigDecimal expected = new BigDecimal("300.00");
		assertThat(result.resultingBalance()).isEqualTo(expected);
		ArgumentCaptor<String> entryId = ArgumentCaptor.forClass(String.class);
		org.mockito.InOrder order = org.mockito.Mockito.inOrder(repository);
		order.verify(repository).lockBalance(SCOPE, FARMER);
		order.verify(repository).existsEntryForDisbursement(SCOPE, FARMER, DISBURSEMENT);
		order.verify(repository).updateBalance(SCOPE, FARMER, expected);
		order.verify(repository).insertDisbursementDecrease(org.mockito.ArgumentMatchers.eq(SCOPE),
				entryId.capture(), org.mockito.ArgumentMatchers.eq(FARMER),
				org.mockito.ArgumentMatchers.eq(DISBURSEMENT),
				org.mockito.ArgumentMatchers.eq(new BigDecimal("200.00")),
				org.mockito.ArgumentMatchers.eq(expected), org.mockito.ArgumentMatchers.eq(NOW_TRUNCATED));
		assertThat(result.ledgerEntryId()).isEqualTo(entryId.getValue());
		verifyNoMoreInteractions(repository);
	}

	// Given a locked Ledger of 10.00
	// When a decrease of 10.01 is applied
	// Then InsufficientLedgerBalanceException, before the duplicate check and any write; the ledger stays usable
	@Test
	void reqFuncLedger4_givenAmountOverBalance_whenApplyingDecrease_thenRejectedBeforeAnyWrite() {
		LockedLedger ledger = locked("10.00");

		assertThatThrownBy(() -> service.applyDisbursementDecrease(ledger, DISBURSEMENT, new BigDecimal("10.01")))
				.isInstanceOf(InsufficientLedgerBalanceException.class);

		verifyNoDecreaseWrites();
		verify(repository, org.mockito.Mockito.never()).existsEntryForDisbursement(any(), any(), any());
		whenDecreaseWritesSucceed();
		assertThat(service.applyDisbursementDecrease(ledger, DISBURSEMENT, new BigDecimal("10.00"))
				.resultingBalance()).isEqualTo(new BigDecimal("0.00"));
	}

	// Given a missing disbursement id, or a zero, negative, over-scale or null amount
	// When the decrease is applied
	// Then it is rejected with the fixed message and nothing is read or written
	@Test
	void reqFuncLedger3_givenInvalidInput_whenApplyingDecrease_thenRejectedBeforeAnyWrite() {
		LockedLedger ledger = locked("10.00");
		for (BigDecimal amount : new BigDecimal[] { null, BigDecimal.ZERO, new BigDecimal("-1"),
				new BigDecimal("1.001") }) {
			assertThatThrownBy(() -> service.applyDisbursementDecrease(ledger, DISBURSEMENT, amount))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessage(LedgerArithmetic.INVALID_DECREASE_AMOUNT);
		}
		for (String id : new String[] { null, "", "  " }) {
			assertThatThrownBy(() -> service.applyDisbursementDecrease(ledger, id, BigDecimal.ONE))
					.isInstanceOf(IllegalArgumentException.class).hasMessage(LedgerService.DISBURSEMENT_ID_REQUIRED);
		}
		verifyNoDecreaseWrites();
		verify(repository, org.mockito.Mockito.never()).existsEntryForDisbursement(any(), any(), any());
	}

	// Given a Disbursement that already has its decrease entry
	// When a second decrease is applied for it
	// Then it fails with the fixed message and nothing is written (INV-05: exactly once)
	@Test
	void reqFuncLedger3_givenDisbursementAlreadyApplied_whenApplyingAgain_thenRejectedAndNothingWritten() {
		when(repository.existsEntryForDisbursement(SCOPE, FARMER, DISBURSEMENT)).thenReturn(true);
		LockedLedger ledger = locked("10.00");

		assertThatThrownBy(() -> service.applyDisbursementDecrease(ledger, DISBURSEMENT, BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.DUPLICATE_DISBURSEMENT);
		verifyNoDecreaseWrites();
	}

	// Given a decrease that succeeded
	// When the same LockedLedger is applied again
	// Then it is refused as stale, with no second write
	@Test
	void reqFuncLedger3_givenLedgerAlreadyApplied_whenApplyingDecreaseAgain_thenRefusedAsStale() {
		whenDecreaseWritesSucceed();
		LockedLedger ledger = locked("10.00");
		service.applyDisbursementDecrease(ledger, DISBURSEMENT, BigDecimal.ONE);

		assertThatThrownBy(() -> service.applyDisbursementDecrease(ledger, "disbursement-2", BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class);
		verify(repository).updateBalance(any(), any(), any());
	}

	// Given the repository matches no Farmer row on update, or no matching CONFIRMED Disbursement on insert
	// When the decrease is applied
	// Then it fails as an illegal state with the fixed message (the caller's transaction rolls back)
	@Test
	void reqFuncLedger3_givenWriteMatchesNothing_whenApplyingDecrease_thenIllegalState() {
		when(repository.updateBalance(any(), any(), any())).thenReturn(0);
		assertThatThrownBy(() -> service.applyDisbursementDecrease(locked("10.00"), DISBURSEMENT, BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.WRITE_FAILED);
		verify(repository, org.mockito.Mockito.never()).insertDisbursementDecrease(any(), any(), any(), any(),
				any(), any(), any());

		when(repository.updateBalance(any(), any(), any())).thenReturn(1);
		when(repository.insertDisbursementDecrease(any(), any(), any(), any(), any(), any(), any())).thenReturn(0);
		assertThatThrownBy(() -> service.applyDisbursementDecrease(locked("10.00"), DISBURSEMENT, BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage(LedgerService.DISBURSEMENT_NOT_CONFIRMED_FOR_FARMER);
	}

	private static final String REVERSAL = "reversal-1";

	private void whenReversalWritesSucceed() {
		when(repository.updateBalance(any(), any(), any())).thenReturn(1);
		when(repository.insertReversalIncrease(any(), any(), any(), any(), any(), any(), any())).thenReturn(1);
	}

	private void verifyNoReversalWrites() {
		verify(repository, org.mockito.Mockito.never()).updateBalance(any(), any(), any());
		verify(repository, org.mockito.Mockito.never()).insertReversalIncrease(any(), any(), any(), any(), any(),
				any(), any());
	}

	// Given a locked Ledger with balance 300.00
	// When a Reversal increase of 200 is applied
	// Then the checks run before the writes, the balance 500.00 is written once, one REVERSAL entry is appended with the
	//      exact positive amount and the Reversal's id, and the result holds that entry id and balance
	@Test
	void reqFuncDisb7_givenLockedLedger_whenApplyingReversalIncrease_thenCheckedThenBalanceAndEntryWritten() {
		whenReversalWritesSucceed();
		LockedLedger ledger = locked("300.00");

		LedgerEntryResult result = service.applyReversalIncrease(ledger, REVERSAL, new BigDecimal("200"));

		BigDecimal expected = new BigDecimal("500.00");
		assertThat(result.resultingBalance()).isEqualTo(expected);
		ArgumentCaptor<String> entryId = ArgumentCaptor.forClass(String.class);
		org.mockito.InOrder order = org.mockito.Mockito.inOrder(repository);
		order.verify(repository).lockBalance(SCOPE, FARMER);
		order.verify(repository).existsEntryForDisbursement(SCOPE, FARMER, REVERSAL);
		order.verify(repository).updateBalance(SCOPE, FARMER, expected);
		order.verify(repository).insertReversalIncrease(org.mockito.ArgumentMatchers.eq(SCOPE), entryId.capture(),
				org.mockito.ArgumentMatchers.eq(FARMER), org.mockito.ArgumentMatchers.eq(REVERSAL),
				org.mockito.ArgumentMatchers.eq(new BigDecimal("200.00")), org.mockito.ArgumentMatchers.eq(expected),
				org.mockito.ArgumentMatchers.eq(NOW_TRUNCATED));
		assertThat(result.ledgerEntryId()).isEqualTo(entryId.getValue());
		verifyNoMoreInteractions(repository);
	}

	// Given a locked Ledger at 0.00
	// When a Reversal increase is applied
	// Then it succeeds: an increase never needs a balance
	@Test
	void reqFuncDisb7_givenZeroBalance_whenApplyingReversalIncrease_thenAccepted() {
		whenReversalWritesSucceed();

		assertThat(service.applyReversalIncrease(locked("0.00"), REVERSAL, new BigDecimal("12.34")).resultingBalance())
				.isEqualTo(new BigDecimal("12.34"));
	}

	// Given a missing Reversal id, or a zero, negative, over-scale or null amount
	// When the Reversal increase is applied
	// Then it is rejected with the fixed message and nothing is read or written
	@Test
	void reqFuncDisb7_givenInvalidInput_whenApplyingReversalIncrease_thenRejectedBeforeAnyWrite() {
		LockedLedger ledger = locked("10.00");
		for (BigDecimal amount : new BigDecimal[] { null, BigDecimal.ZERO, new BigDecimal("-1"),
				new BigDecimal("1.001") }) {
			assertThatThrownBy(() -> service.applyReversalIncrease(ledger, REVERSAL, amount))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessage(LedgerArithmetic.INVALID_DECREASE_AMOUNT);
		}
		for (String id : new String[] { null, "", "  " }) {
			assertThatThrownBy(() -> service.applyReversalIncrease(ledger, id, BigDecimal.ONE))
					.isInstanceOf(IllegalArgumentException.class).hasMessage(LedgerService.DISBURSEMENT_ID_REQUIRED);
		}
		verifyNoReversalWrites();
		verify(repository, org.mockito.Mockito.never()).existsEntryForDisbursement(any(), any(), any());
	}

	// Given a result that would not fit DECIMAL(15,2)
	// When the Reversal increase is applied
	// Then IllegalStateException from the shared arithmetic, and nothing is written
	@Test
	void reqFuncDisb7_givenOverflowingResult_whenApplyingReversalIncrease_thenRejectedBeforeAnyWrite() {
		LockedLedger ledger = locked("9999999999999.99");

		assertThatThrownBy(() -> service.applyReversalIncrease(ledger, REVERSAL, BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerArithmetic.BALANCE_OVERFLOW);
		verifyNoReversalWrites();
	}

	// Given a Reversal that already has its entry
	// When a second increase is applied for it
	// Then it fails with the fixed message and nothing is written (exactly once)
	@Test
	void reqFuncDisb7_givenReversalAlreadyApplied_whenApplyingAgain_thenRejectedAndNothingWritten() {
		when(repository.existsEntryForDisbursement(SCOPE, FARMER, REVERSAL)).thenReturn(true);
		LockedLedger ledger = locked("10.00");

		assertThatThrownBy(() -> service.applyReversalIncrease(ledger, REVERSAL, BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.DUPLICATE_DISBURSEMENT);
		verifyNoReversalWrites();
	}

	// Given an increase that succeeded
	// When the same LockedLedger is applied again
	// Then it is refused as stale, with no second write
	@Test
	void reqFuncDisb7_givenLedgerAlreadyApplied_whenApplyingReversalAgain_thenRefusedAsStale() {
		whenReversalWritesSucceed();
		LockedLedger ledger = locked("10.00");
		service.applyReversalIncrease(ledger, REVERSAL, BigDecimal.ONE);

		assertThatThrownBy(() -> service.applyReversalIncrease(ledger, "reversal-2", BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class);
		verify(repository).updateBalance(any(), any(), any());
	}

	// Given the repository matches no Farmer row on update, or no valid Reversal on insert
	// When the Reversal increase is applied
	// Then it fails as an illegal state with the fixed message (the caller's transaction rolls back)
	@Test
	void reqFuncDisb7_givenWriteMatchesNothing_whenApplyingReversalIncrease_thenIllegalState() {
		when(repository.updateBalance(any(), any(), any())).thenReturn(0);
		assertThatThrownBy(() -> service.applyReversalIncrease(locked("10.00"), REVERSAL, BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.WRITE_FAILED);
		verify(repository, org.mockito.Mockito.never()).insertReversalIncrease(any(), any(), any(), any(), any(),
				any(), any());

		when(repository.updateBalance(any(), any(), any())).thenReturn(1);
		when(repository.insertReversalIncrease(any(), any(), any(), any(), any(), any(), any())).thenReturn(0);
		assertThatThrownBy(() -> service.applyReversalIncrease(locked("10.00"), REVERSAL, BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.REVERSAL_NOT_VALID_FOR_FARMER);
	}

	// Given a Farmer scope
	// When a Reversal increase is attempted
	// Then the repository's refusal is passed on and nothing is written
	@Test
	void reqFuncLedger5_givenNonCenterScope_whenReversing_thenAccessDeniedAndNoWrite() {
		CallerScope scope = new FarmerScope(FARMER);
		LockedLedger forged = new LockedLedger(scope, FARMER, new BigDecimal("5.00"));
		when(repository.existsEntryForDisbursement(scope, FARMER, REVERSAL)).thenThrow(new AccessDeniedException("no"));

		assertThatThrownBy(() -> service.applyReversalIncrease(forged, REVERSAL, BigDecimal.ONE))
				.isInstanceOf(AccessDeniedException.class);
		verifyNoReversalWrites();
	}

	// Given no event type, or each supported one
	// When the guard runs
	// Then null is an UnsupportedLedgerMutationException with the SRS text, and all three real types pass
	@Test
	void reqFuncLedger6_givenNoEventType_whenGuarding_thenUnauthorizedMutation() {
		assertThatThrownBy(() -> LedgerEventType.requireSupported(null))
				.isInstanceOf(UnsupportedLedgerMutationException.class).hasMessage("Unauthorized ledger mutation event");
		for (LedgerEventType type : LedgerEventType.values()) {
			LedgerEventType.requireSupported(type);
		}
		assertThat(LedgerEventType.values()).extracting(Enum::name)
				.containsExactly("INTAKE_INCREASE", "DISBURSEMENT_DECREASE", "REVERSAL_INCREASE");
	}

	// Given a Farmer with balance 500.00
	// When the pre-check runs for 600, 500 and 499.99
	// Then it is true only for 600, reads without locking, and writes nothing
	@Test
	void reqFuncLedger4_givenBalance_whenPreChecking_thenTrueOnlyWhenAmountExceedsBalance() {
		when(repository.readBalance(SCOPE, FARMER)).thenReturn(Optional.of(new BigDecimal("500.00")));

		assertThat(service.wouldGoNegative(SCOPE, FARMER, new BigDecimal("600"))).isTrue();
		assertThat(service.wouldGoNegative(SCOPE, FARMER, new BigDecimal("500.00"))).isFalse();
		assertThat(service.wouldGoNegative(SCOPE, FARMER, new BigDecimal("499.99"))).isFalse();
		verify(repository, org.mockito.Mockito.times(3)).readBalance(SCOPE, FARMER);
		verifyNoMoreInteractions(repository);
	}

	// Given a missing or other-center Farmer, or an invalid amount
	// When the pre-check runs
	// Then ResourceNotFoundException, or IllegalArgumentException before any read
	@Test
	void reqFuncLedger4_givenNoFarmerOrBadAmount_whenPreChecking_thenRejected() {
		when(repository.readBalance(SCOPE, FARMER)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.wouldGoNegative(SCOPE, FARMER, BigDecimal.ONE))
				.isInstanceOf(ResourceNotFoundException.class);

		assertThatThrownBy(() -> service.wouldGoNegative(SCOPE, FARMER, BigDecimal.ZERO))
				.isInstanceOf(IllegalArgumentException.class);
		verify(repository).readBalance(SCOPE, FARMER);
	}

	// Given a Farmer scope or an Aggregate scope
	// When the pre-check or a decrease is attempted
	// Then the repository's refusal is passed on and nothing is written
	@Test
	void reqFuncLedger5_givenNonCenterScope_whenDecreasing_thenAccessDeniedAndNoWrite() {
		CallerScope scope = new FarmerScope(FARMER);
		when(repository.readBalance(scope, FARMER)).thenThrow(new AccessDeniedException("no"));
		assertThatThrownBy(() -> service.wouldGoNegative(scope, FARMER, BigDecimal.ONE))
				.isInstanceOf(AccessDeniedException.class);

		LockedLedger forged = new LockedLedger(scope, FARMER, new BigDecimal("5.00"));
		when(repository.existsEntryForDisbursement(scope, FARMER, DISBURSEMENT))
				.thenThrow(new AccessDeniedException("no"));
		assertThatThrownBy(() -> service.applyDisbursementDecrease(forged, DISBURSEMENT, BigDecimal.ONE))
				.isInstanceOf(AccessDeniedException.class);
		verifyNoDecreaseWrites();
	}

	// Given a Farmer in scope whose balance is stored as 500 (scale 0)
	// When the balance is read
	// Then the view carries the id and 500.00 at scale 2, one lock-free read is made, and toString prints nothing
	@Test
	void reqFuncLedger1_givenFarmerInScope_whenReadingBalance_thenViewAtScaleTwo() {
		when(repository.readBalance(SCOPE, FARMER)).thenReturn(Optional.of(new BigDecimal("500")));

		LedgerBalanceView view = service.getBalance(SCOPE, FARMER);

		assertThat(view.farmerId()).isEqualTo(FARMER);
		assertThat(view.balance()).isEqualTo(new BigDecimal("500.00"));
		assertThat(view.toString()).isEqualTo("LedgerBalanceView").doesNotContain(FARMER, "500");
		verify(repository).readBalance(SCOPE, FARMER);
		verifyNoMoreInteractions(repository);
	}

	// Given a missing or other-center Farmer, a non-center scope, or an invalid stored balance
	// When the balance is read
	// Then ResourceNotFoundException, AccessDeniedException, or the fixed IllegalStateException
	@Test
	void reqFuncLedger1_givenNoFarmerWrongScopeOrBadBalance_whenReadingBalance_thenRejected() {
		when(repository.readBalance(SCOPE, FARMER)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.getBalance(SCOPE, FARMER)).isInstanceOf(ResourceNotFoundException.class);

		CallerScope[] refused = { new FarmerScope(FARMER), new AggregateScope() };
		for (CallerScope scope : refused) {
			when(repository.readBalance(scope, FARMER)).thenThrow(new AccessDeniedException("no"));
			assertThatThrownBy(() -> service.getBalance(scope, FARMER)).isInstanceOf(AccessDeniedException.class);
		}

		when(repository.readBalance(SCOPE, "farmer-2")).thenReturn(Optional.of(new BigDecimal("-0.01")));
		assertThatThrownBy(() -> service.getBalance(SCOPE, "farmer-2")).isInstanceOf(IllegalStateException.class)
				.hasMessage(LedgerArithmetic.INVALID_BALANCE);
	}

	private ListAppender<ILoggingEvent> captureLog() {
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		((ch.qos.logback.classic.Logger) LoggerFactory.getLogger(LedgerService.class)).addAppender(appender);
		return appender;
	}

	private void releaseLog(ListAppender<ILoggingEvent> appender) {
		((ch.qos.logback.classic.Logger) LoggerFactory.getLogger(LedgerService.class)).detachAppender(appender);
	}

	// Given a Farmer with no entries and a stored balance of 0.00
	// When the history is replayed
	// Then 0.00 / 0.00 / consistent, nothing is logged, and only one read is made
	@Test
	void reqFuncLedger7_givenEmptyHistory_whenReplaying_thenZeroConsistentAndNoWarning() {
		ListAppender<ILoggingEvent> log = captureLog();
		try {
			when(repository.readBalances(SCOPE, FARMER))
					.thenReturn(Optional.of(new LedgerBalances(new BigDecimal("0.00"), new BigDecimal("0.00"))));

			LedgerAudit audit = service.replayBalance(SCOPE, FARMER);

			assertThat(audit.replayedBalance()).isEqualTo(new BigDecimal("0.00"));
			assertThat(audit.storedBalance()).isEqualTo(new BigDecimal("0.00"));
			assertThat(audit.consistent()).isTrue();
			assertThat(audit.toString()).isEqualTo("LedgerAudit");
			assertThat(log.list).isEmpty();
			verify(repository).readBalances(SCOPE, FARMER);
			verifyNoMoreInteractions(repository);
		}
		finally {
			releaseLog(log);
		}
	}

	// Given a stored balance that differs from the replayed sum
	// When the history is replayed
	// Then the result is consistent = false (not an error) and exactly one fixed WARN is logged, with no argument, no
	//      digit-formatted balance and no id (ADR-0007 I8)
	@Test
	void reqFuncLedger7_givenDivergence_whenReplaying_thenInconsistentAndExactlyOneFixedWarning() {
		ListAppender<ILoggingEvent> log = captureLog();
		try {
			when(repository.readBalances(SCOPE, FARMER))
					.thenReturn(Optional.of(new LedgerBalances(new BigDecimal("120.50"), new BigDecimal("999.99"))));

			LedgerAudit audit = service.replayBalance(SCOPE, FARMER);

			assertThat(audit.consistent()).isFalse();
			assertThat(audit.replayedBalance()).isEqualTo(new BigDecimal("120.50"));
			assertThat(audit.storedBalance()).isEqualTo(new BigDecimal("999.99"));
			assertThat(log.list).hasSize(1);
			ILoggingEvent event = log.list.get(0);
			assertThat(event.getLevel()).isEqualTo(ch.qos.logback.classic.Level.WARN);
			assertThat(event.getFormattedMessage()).isEqualTo(LedgerService.AUDIT_DIVERGENCE)
					.doesNotContainPattern("\\d").doesNotContain(FARMER, "center-1");
			assertThat(event.getArgumentArray()).isNull();
			assertThat(event.getThrowableProxy()).isNull();
		}
		finally {
			releaseLog(log);
		}
	}

	// Given a replayed sum equal to the stored balance but written at another scale
	// When the history is replayed
	// Then it is consistent and both values come back at scale 2
	@Test
	void reqFuncLedger7_givenEqualValuesAtOtherScale_whenReplaying_thenConsistentAtScaleTwo() {
		when(repository.readBalances(SCOPE, FARMER))
				.thenReturn(Optional.of(new LedgerBalances(new BigDecimal("5"), new BigDecimal("5.00"))));

		LedgerAudit audit = service.replayBalance(SCOPE, FARMER);

		assertThat(audit.consistent()).isTrue();
		assertThat(audit.replayedBalance().scale()).isEqualTo(2);
	}

	// Given a missing or other-center Farmer, or a non-center scope
	// When the history is replayed
	// Then ResourceNotFoundException, or the repository's AccessDeniedException, and nothing is logged
	@Test
	void reqFuncLedger7_givenNoFarmerOrWrongScope_whenReplaying_thenRejected() {
		ListAppender<ILoggingEvent> log = captureLog();
		try {
			when(repository.readBalances(SCOPE, FARMER)).thenReturn(Optional.empty());
			assertThatThrownBy(() -> service.replayBalance(SCOPE, FARMER)).isInstanceOf(ResourceNotFoundException.class);

			CallerScope[] refused = { new FarmerScope(FARMER), new AggregateScope() };
			for (CallerScope scope : refused) {
				when(repository.readBalances(scope, FARMER)).thenThrow(new AccessDeniedException("no"));
				assertThatThrownBy(() -> service.replayBalance(scope, FARMER)).isInstanceOf(AccessDeniedException.class);
			}
			assertThat(log.list).isEmpty();
		}
		finally {
			releaseLog(log);
		}
	}

	// Given a Farmer in scope
	// When only the lock step runs
	// Then the repository is asked exactly once, to lock, and nothing is written
	@Test
	void reqFuncLedger5_givenOnlyLock_whenLocking_thenOnlyOneRepositoryCall() {
		locked("1.00");

		verify(repository).lockBalance(SCOPE, FARMER);
		verifyNoMoreInteractions(repository);
	}

	// Given a Farmer in scope with two Ledger entries
	// When the entries are listed for the ACCESS export (ADR-0015 D13)
	// Then the repository's entries come back as they are, after a check that the Farmer exists, and nothing is written
	@Test
	void reqFuncPdpa3_givenFarmerInScope_whenListingEntries_thenEntriesAsStoredAndNothingWritten() {
		LedgerEntryRow first = new LedgerEntryRow("e-1", "INTAKE_INCREASE", new BigDecimal("10.00"),
				new BigDecimal("10.00"), INTAKE, null, NOW_TRUNCATED);
		LedgerEntryRow second = new LedgerEntryRow("e-2", "DISBURSEMENT_DECREASE", new BigDecimal("-4.00"),
				new BigDecimal("6.00"), null, DISBURSEMENT, NOW_TRUNCATED.plusSeconds(1));
		when(repository.readBalance(SCOPE, FARMER)).thenReturn(Optional.of(new BigDecimal("6.00")));
		when(repository.findEntriesOfFarmer(SCOPE, FARMER)).thenReturn(java.util.List.of(first, second));

		assertThat(service.listEntries(SCOPE, FARMER)).containsExactly(first, second);

		verify(repository).readBalance(SCOPE, FARMER);
		verify(repository).findEntriesOfFarmer(SCOPE, FARMER);
		verifyNoMoreInteractions(repository);
	}

	// Given a Farmer who is missing or in another center
	// When the entries are listed
	// Then ResourceNotFoundException, and the entries are never read
	@Test
	void reqFuncPdpa3_givenFarmerNotInScope_whenListingEntries_thenNotFound() {
		when(repository.readBalance(SCOPE, FARMER)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.listEntries(SCOPE, FARMER)).isInstanceOf(ResourceNotFoundException.class);

		verify(repository).readBalance(SCOPE, FARMER);
		verifyNoMoreInteractions(repository);
	}
}
