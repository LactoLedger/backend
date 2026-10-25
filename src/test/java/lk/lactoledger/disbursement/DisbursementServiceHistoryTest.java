package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.collectioncenter.CollectionCenterService;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.ledger.LedgerService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

/**
 * DisbursementService.history with a mocked repository (REQ-FUNC-DISB.10, Rule 7 item 4; REQ-NF-PERF-1.4; ADR-0012 D2).
 * The order of the chain and the "no Reversal, no subsequent entries" rule live in the SQL and are proved against a real
 * database in DisbursementHistoryIntegrationTest. Fake ids and amounts only.
 * Traceability (SRS Appendix F): TC-BB-DISB-10, TC-WB-DISB-09.
 */
class DisbursementServiceHistoryTest {

	private static final CenterScope SCOPE = new CenterScope("center-1");
	private static final LocalDate DATE = LocalDate.of(2026, 10, 25);

	private DisbursementRepository repository;
	private DisbursementService service;

	private static Disbursement row(String id, String reversalOf) {
		return new Disbursement(id, "farmer-1", "staff-1", DisbursementMethod.CASH, new BigDecimal("10.00"), DATE,
				DisbursementFrequency.MONTHLY, DisbursementStatus.CONFIRMED, reversalOf);
	}

	private static DisbursementHistoryEntry entry(HistoryRole role, String id) {
		return new DisbursementHistoryEntry(role, id, "farmer-1", "staff-1", DisbursementMethod.CASH,
				new BigDecimal("10.00"), DATE, DisbursementFrequency.MONTHLY, DisbursementStatus.CONFIRMED, null, null);
	}

	@BeforeEach
	void setUp() {
		repository = mock(DisbursementRepository.class);
		service = new DisbursementService(mock(CollectionCenterService.class), mock(FarmerCCService.class),
				mock(LedgerService.class), repository, mock(ProofStorage.class), mock(ProofFileValidator.class),
				mock(TransactionOperations.class), Clock.systemUTC());
	}

	// Given a Reversal id
	// When the history is asked for it
	// Then the chain is read for its original, with the same scope, the first page and limit 20 by default values
	@Test
	void reqFuncDisb10_givenReversalId_whenAskingHistory_thenResolvesToOriginal() {
		when(repository.findById(SCOPE, "reversal-1")).thenReturn(Optional.of(row("reversal-1", "original-1")));
		List<DisbursementHistoryEntry> chain = List.of(entry(HistoryRole.ORIGINAL, "original-1"),
				entry(HistoryRole.REVERSAL, "reversal-1"));
		when(repository.findHistory(SCOPE, "original-1", 20, 0)).thenReturn(chain);
		when(repository.countHistory(SCOPE, "original-1")).thenReturn(2L);

		Page<DisbursementHistoryEntry> page = service.history(SCOPE, "reversal-1", 1, 20);

		assertThat(page.rows()).isEqualTo(chain);
		assertThat(page.total()).isEqualTo(2);
		assertThat(page.page()).isEqualTo(1);
		assertThat(page.limit()).isEqualTo(20);
	}

	// Given a Disbursement that was never flagged (not a Reversal)
	// When the history is asked for it
	// Then its own id is the chain's original and only it comes back
	@Test
	void reqFuncDisb10_givenNeverFlagged_whenAskingHistory_thenOnlyItself() {
		when(repository.findById(SCOPE, "original-1")).thenReturn(Optional.of(row("original-1", null)));
		when(repository.findHistory(SCOPE, "original-1", 20, 0))
				.thenReturn(List.of(entry(HistoryRole.ORIGINAL, "original-1")));
		when(repository.countHistory(SCOPE, "original-1")).thenReturn(1L);

		Page<DisbursementHistoryEntry> page = service.history(SCOPE, "original-1", 1, 20);

		assertThat(page.rows()).extracting(DisbursementHistoryEntry::role).containsExactly(HistoryRole.ORIGINAL);
		assertThat(page.totalPages()).isEqualTo(1);
	}

	// Given 45 entries and limit 20
	// When pages 1, 2 and 3 are asked for
	// Then the offsets are 0, 20 and 40, the rows are returned in the order the repository gave them, and totalPages is 3
	@Test
	void reqFuncDisb10_givenPagination_whenAskingPages_thenOffsetsAndTotalPages() {
		when(repository.findById(SCOPE, "original-1")).thenReturn(Optional.of(row("original-1", null)));
		when(repository.countHistory(SCOPE, "original-1")).thenReturn(45L);
		List<DisbursementHistoryEntry> ordered = List.of(entry(HistoryRole.ORIGINAL, "a"), entry(HistoryRole.REVERSAL, "b"),
				entry(HistoryRole.SUBSEQUENT_DISBURSEMENT, "c"));
		when(repository.findHistory(SCOPE, "original-1", 20, 40)).thenReturn(ordered);

		Page<DisbursementHistoryEntry> third = service.history(SCOPE, "original-1", 3, 20);

		assertThat(third.rows()).isEqualTo(ordered);
		assertThat(third.totalPages()).isEqualTo(3);
		service.history(SCOPE, "original-1", 1, 20);
		service.history(SCOPE, "original-1", 2, 20);
		verify(repository).findHistory(SCOPE, "original-1", 20, 0);
		verify(repository).findHistory(SCOPE, "original-1", 20, 20);
	}

	// Given page 0, a negative page, limit 0 and limit 101
	// When the history is asked for
	// Then InvalidRequestException before any repository call; limit 100 and page 1 are accepted
	@Test
	void reqNfPerf14_givenInvalidPageOrLimit_whenAskingHistory_thenInvalidRequestBeforeAnyRead() {
		int[][] bad = { { 0, 20 }, { -1, 20 }, { 1, 0 }, { 1, 101 }, { 1, -5 } };
		for (int[] pair : bad) {
			assertThatThrownBy(() -> service.history(SCOPE, "original-1", pair[0], pair[1]))
					.isInstanceOf(InvalidRequestException.class).hasMessage("Invalid request");
		}
		verifyNoInteractions(repository);

		when(repository.findById(SCOPE, "original-1")).thenReturn(Optional.of(row("original-1", null)));
		when(repository.findHistory(SCOPE, "original-1", 100, 0)).thenReturn(List.of());
		assertThat(service.history(SCOPE, "original-1", 1, 100).limit()).isEqualTo(100);
	}

	// Given a missing or out-of-scope Disbursement
	// When the history is asked for
	// Then ResourceNotFoundException and the chain is never read
	@Test
	void reqFuncDisb10_givenMissingDisbursement_whenAskingHistory_thenNotFound() {
		when(repository.findById(SCOPE, "nope")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.history(SCOPE, "nope", 1, 20)).isInstanceOf(ResourceNotFoundException.class);

		verify(repository, never()).findHistory(any(), any(), org.mockito.ArgumentMatchers.anyInt(),
				org.mockito.ArgumentMatchers.anyLong());
		verify(repository, never()).countHistory(any(), any());
	}

	// Given any successful history request
	// When the repository calls are inspected
	// Then every one received the caller's scope as its first argument, and nothing but reads happened
	@Test
	void reqFuncDisb10_givenHistoryRequest_whenInspectingRepositoryCalls_thenScopeEverywhereAndReadsOnly() {
		when(repository.findById(SCOPE, "original-1")).thenReturn(Optional.of(row("original-1", null)));
		when(repository.findHistory(SCOPE, "original-1", 20, 0)).thenReturn(List.of());

		service.history(SCOPE, "original-1", 1, 20);

		assertThat(mockingDetails(repository).getInvocations()).isNotEmpty()
				.allSatisfy(call -> assertThat((Object) call.getArgument(0)).isSameAs(SCOPE));
		assertThat(mockingDetails(repository).getInvocations()).extracting(i -> i.getMethod().getName())
				.containsOnly("findById", "findHistory", "countHistory");
	}

	// Given a history entry
	// When printed
	// Then it shows no id or amount
	@Test
	void reqFuncDisb10_givenEntry_whenPrinted_thenNothingSensitive() {
		assertThat(entry(HistoryRole.ORIGINAL, "secret-id").toString()).doesNotContain("secret-id").doesNotContain("10.00");
	}
}
