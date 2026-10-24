package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.collectioncenter.CollectionCenterService;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.ledger.InsufficientLedgerBalanceException;
import lk.lactoledger.ledger.LedgerService;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.mockito.Mockito;

/**
 * Property: for any balance and amount, DisbursementService inserts a row if and only if the amount does not exceed the
 * balance, and never mutates the Ledger either way (INV-04, INV-05). The Ledger is a fake that answers the pre-check
 * from a generated balance and records every call. Money is held in cents.
 * Traceability (SRS Appendix F): TC-BB-DISB-01, TC-WB-DISB-01.
 */
class DisbursementServicePropertyTest {

	private static final long MAX_CENTS = 999_999_999_999_999L;
	private static final CenterScope SCOPE = new CenterScope("center-1");

	@Provide
	Arbitrary<Long> balances() {
		return Arbitraries.frequencyOf(
				net.jqwik.api.Tuple.of(3, Arbitraries.longs().between(0, MAX_CENTS)),
				net.jqwik.api.Tuple.of(1, Arbitraries.longs().between(0, 1_000)));
	}

	@Provide
	Arbitrary<Long> amounts() {
		return Arbitraries.frequencyOf(
				net.jqwik.api.Tuple.of(3, Arbitraries.longs().between(1, MAX_CENTS)),
				net.jqwik.api.Tuple.of(1, Arbitraries.longs().between(1, 1_000)));
	}

	// Given any balance and any valid amount, for BANK and CASH alike
	// When a Disbursement is created
	// Then a row is inserted iff amount <= balance (otherwise 409 and no row), and the Ledger only ever answered the
	//      pre-check question
	@Property(tries = 300)
	void invariant4And5_givenBalanceAndAmount_whenCreating_thenInsertedIffNotOverBalanceAndLedgerUntouched(
			@ForAll("balances") long balanceCents, @ForAll("amounts") long amountCents,
			@ForAll DisbursementMethod method) {
		BigDecimal balance = BigDecimal.valueOf(balanceCents, 2);
		BigDecimal amount = BigDecimal.valueOf(amountCents, 2);
		CollectionCenterService centers = mock(CollectionCenterService.class);
		FarmerCCService farmers = mock(FarmerCCService.class);
		LedgerService ledger = mock(LedgerService.class);
		DisbursementRepository repository = mock(DisbursementRepository.class);
		when(centers.findDisbursementFrequency(SCOPE)).thenReturn(DisbursementFrequency.MONTHLY);
		when(farmers.isBankEligible(SCOPE, "farmer-1")).thenReturn(true);
		when(ledger.wouldGoNegative(any(), any(), any()))
				.thenAnswer(call -> balance.compareTo(call.<BigDecimal>getArgument(2)) < 0);
		when(repository.insert(any(), any())).thenReturn("disbursement-1");
		when(repository.findById(SCOPE, "disbursement-1")).thenReturn(Optional.of(new Disbursement("disbursement-1",
				"farmer-1", "staff-1", method, amount, LocalDate.of(2026, 10, 24), DisbursementFrequency.MONTHLY,
				DisbursementStatus.INITIATED, null)));
		DisbursementService service = new DisbursementService(centers, farmers, ledger, repository, mock(ProofStorage.class),
				mock(ProofFileValidator.class), mock(org.springframework.transaction.support.TransactionOperations.class),
				java.time.Clock.systemUTC());
		DisbursementRequest request = new DisbursementRequest("farmer-1", method, amount, LocalDate.of(2026, 10, 24),
				DisbursementFrequency.MONTHLY);

		if (amountCents <= balanceCents) {
			assertThat(service.createDisbursement(SCOPE, "staff-1", request).status())
					.isEqualTo(DisbursementStatus.INITIATED);
			Mockito.verify(repository).insert(any(), any());
		}
		else {
			assertThatThrownBy(() -> service.createDisbursement(SCOPE, "staff-1", request))
					.isInstanceOf(InsufficientLedgerBalanceException.class);
			Mockito.verify(repository, Mockito.never()).insert(any(), any());
		}
		assertThat(mockingDetails(ledger).getInvocations()).extracting(i -> i.getMethod().getName())
				.containsOnly("wouldGoNegative");
	}
}
