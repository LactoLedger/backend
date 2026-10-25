package lk.lactoledger.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.auth.PhoneType;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.disbursement.DisbursementTrendRow;
import lk.lactoledger.disbursement.FarmerDisbursementTrendRepository;
import lk.lactoledger.farmer.FarmerProfile;
import lk.lactoledger.farmer.FarmerRepository;
import lk.lactoledger.intake.FarmerIntakeTrendRepository;
import lk.lactoledger.intake.IntakeTrendRow;
import lk.lactoledger.notification.ReceiptHistoryRow;
import lk.lactoledger.notification.SmsReceiptHistoryRepository;

import org.junit.jupiter.api.Test;

/** No Spring context, no database. The role annotation is exercised in the integration test (proxy active). */
class FarmerPortalServiceTest {

	private final SmsReceiptHistoryRepository receipts = mock(SmsReceiptHistoryRepository.class);
	private final FarmerRepository farmers = mock(FarmerRepository.class);
	private final FarmerIntakeTrendRepository intakeTrend = mock(FarmerIntakeTrendRepository.class);
	private final FarmerDisbursementTrendRepository disbursementTrend = mock(FarmerDisbursementTrendRepository.class);
	private final DashboardAssembler assembler = mock(DashboardAssembler.class);
	private final lk.lactoledger.inquiry.InquiryQueryService inquiryQueries = mock(lk.lactoledger.inquiry.InquiryQueryService.class);
	private final Clock clock = Clock.fixed(Instant.parse("2026-10-15T12:00:00Z"), ZoneOffset.UTC);
	private final FarmerPortalService service = new FarmerPortalService(receipts, farmers, intakeTrend,
			disbursementTrend, assembler, clock, inquiryQueries);
	private final CallerScope scope = new FarmerScope("fa");

	// Given a repository page
	// When receiptHistory is called with page 2 and limit 5
	// Then the same scope, page and limit reach the repository and its page is returned unchanged
	@Test
	void reqFuncPortal2_givenValidPaging_whenReceiptHistory_thenScopePassedThroughAndPageReturned() {
		ReceiptHistoryRow row = new ReceiptHistoryRow("i1", BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ONE,
				BigDecimal.ONE, BigDecimal.ZERO, LocalDateTime.of(2026, 10, 1, 8, 0));
		Page<ReceiptHistoryRow> page = new Page<>(List.of(row), 6, 2, 5);
		when(receipts.findPage(scope, 2, 5)).thenReturn(page);

		assertThat(service.receiptHistory(scope, 2, 5)).isSameAs(page);
		verify(receipts).findPage(scope, 2, 5);
	}

	// Given invalid paging values
	// When receiptHistory is called
	// Then InvalidRequestException and the repository is never reached
	@Test
	void reqFuncPortal2_givenInvalidPaging_whenReceiptHistory_thenInvalidRequestAndNoQuery() {
		for (int[] bad : new int[][] { { 0, 10 }, { -1, 10 }, { 1, 0 }, { 1, 101 } }) {
			assertThatThrownBy(() -> service.receiptHistory(scope, bad[0], bad[1]))
					.isInstanceOf(InvalidRequestException.class);
		}
		verifyNoInteractions(receipts);
	}

	// Given a profile the repository finds for the scope
	// When profile is called
	// Then it is returned
	@Test
	void reqFuncPortal3_givenFoundProfile_whenProfile_thenReturned() {
		FarmerProfile profile = new FarmerProfile("0710000000", PhoneType.SMARTPHONE, null, false, null);
		when(farmers.findProfile(scope)).thenReturn(Optional.of(profile));

		assertThat(service.profile(scope)).isSameAs(profile);
	}

	// Given no profile for the scope
	// When profile is called
	// Then ResourceNotFoundException with the generic message
	@Test
	void reqFuncPortal3_givenNoProfile_whenProfile_thenResourceNotFound() {
		when(farmers.findProfile(scope)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.profile(scope)).isInstanceOf(ResourceNotFoundException.class)
				.hasMessage("Resource not found");
	}

	// Given the profile record
	// When printed
	// Then only the class name appears (no mobile number or contact details)
	@Test
	void reqNfSec33_givenProfileRecord_whenPrinted_thenClassNameOnly() {
		assertThat(new FarmerProfile("0710000000", PhoneType.SMARTPHONE, "secret contact", true, null).toString())
				.isEqualTo("FarmerProfile");
	}

	// Given a window of 6 months ending October 2026 (fixed clock) and rows from the two trend repositories
	// When dashboard is called with months 6
	// Then the same scope reaches both repositories with the exact UTC bounds, the assembler gets the window and both
	//      row lists, and its view is returned unchanged
	@Test
	void reqFuncPortal4_givenValidMonths_whenDashboard_thenScopePassedThroughWindowExactAndViewReturned() {
		List<IntakeTrendRow> intakeRows = List.of(new IntakeTrendRow("2026-10", BigDecimal.TEN, BigDecimal.ONE,
				BigDecimal.ONE, BigDecimal.TEN, 1));
		List<DisbursementTrendRow> payRows = List.of(new DisbursementTrendRow("2026-10", BigDecimal.ONE, BigDecimal.ZERO));
		DashboardWindow window = DashboardWindow.endingWith(java.time.YearMonth.of(2026, 10), 6);
		DashboardView view = new DashboardView(List.of(), List.of(), List.of());
		when(intakeTrend.findMonthly(scope, LocalDateTime.of(2026, 5, 1, 0, 0), LocalDateTime.of(2026, 11, 1, 0, 0)))
				.thenReturn(intakeRows);
		when(disbursementTrend.findMonthly(scope, LocalDate.of(2026, 5, 1), LocalDate.of(2026, 11, 1)))
				.thenReturn(payRows);
		when(assembler.assemble(window, intakeRows, payRows)).thenReturn(view);

		assertThat(service.dashboard(scope, 6)).isSameAs(view);
		verify(intakeTrend).findMonthly(scope, LocalDateTime.of(2026, 5, 1, 0, 0), LocalDateTime.of(2026, 11, 1, 0, 0));
		verify(disbursementTrend).findMonthly(scope, LocalDate.of(2026, 5, 1), LocalDate.of(2026, 11, 1));
		verify(assembler).assemble(window, intakeRows, payRows);
	}

	// Given the limits 1 and 24
	// When dashboard is called
	// Then both are accepted and the window follows (October only; November 2024 to October 2026)
	@Test
	void reqFuncPortal4_givenLimitMonths_whenDashboard_thenAcceptedWithMatchingWindow() {
		service.dashboard(scope, 1);
		service.dashboard(scope, 24);

		verify(intakeTrend).findMonthly(scope, LocalDateTime.of(2026, 10, 1, 0, 0), LocalDateTime.of(2026, 11, 1, 0, 0));
		verify(intakeTrend).findMonthly(scope, LocalDateTime.of(2024, 11, 1, 0, 0), LocalDateTime.of(2026, 11, 1, 0, 0));
		verify(disbursementTrend).findMonthly(scope, LocalDate.of(2024, 11, 1), LocalDate.of(2026, 11, 1));
	}

	// Given months outside 1..24
	// When dashboard is called
	// Then InvalidRequestException and no repository or assembler is ever reached
	@Test
	void reqFuncPortal4_givenInvalidMonths_whenDashboard_thenInvalidRequestBeforeAnyQuery() {
		for (int bad : new int[] { 0, -1, 25, 100, Integer.MIN_VALUE, Integer.MAX_VALUE }) {
			assertThatThrownBy(() -> service.dashboard(scope, bad)).isInstanceOf(InvalidRequestException.class);
		}
		verifyNoInteractions(intakeTrend, disbursementTrend, assembler);
		verify(assembler, org.mockito.Mockito.never()).assemble(any(), any(), any());
	}

	// Given a page of the Farmer's own Inquiries from the inquiry module
	// When inquiries is called with page 2 and limit 5
	// Then the same scope, page and limit reach InquiryQueryService and its page is returned unchanged
	@Test
	void reqFuncPortal9_givenPage_whenInquiries_thenScopePassedThroughAndPageReturned() {
		lk.lactoledger.inquiry.InquiryRow row = new lk.lactoledger.inquiry.InquiryRow("i1", "fa", "cx", "question",
				LocalDateTime.of(2026, 10, 1, 8, 0), "REPLIED", "answer", LocalDateTime.of(2026, 10, 2, 8, 0));
		Page<lk.lactoledger.inquiry.InquiryRow> page = new Page<>(List.of(row), 6, 2, 5);
		when(inquiryQueries.list(scope, 2, 5)).thenReturn(page);

		assertThat(service.inquiries(scope, 2, 5)).isSameAs(page);
		verify(inquiryQueries).list(scope, 2, 5);
	}

	// Given paging that InquiryQueryService refuses
	// When inquiries is called
	// Then InvalidRequestException reaches the caller
	@Test
	void reqFuncPortal9_givenInvalidPaging_whenInquiries_thenInvalidRequest() {
		when(inquiryQueries.list(scope, 0, 5)).thenThrow(new InvalidRequestException());

		assertThatThrownBy(() -> service.inquiries(scope, 0, 5)).isInstanceOf(InvalidRequestException.class);
	}
}
