package lk.lactoledger.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.auth.PhoneType;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerProfile;
import lk.lactoledger.farmer.FarmerRepository;
import lk.lactoledger.notification.ReceiptHistoryRow;
import lk.lactoledger.notification.SmsReceiptHistoryRepository;

import org.junit.jupiter.api.Test;

/** No Spring context, no database. The role annotation is exercised in the integration test (proxy active). */
class FarmerPortalServiceTest {

	private final SmsReceiptHistoryRepository receipts = mock(SmsReceiptHistoryRepository.class);
	private final FarmerRepository farmers = mock(FarmerRepository.class);
	private final FarmerPortalService service = new FarmerPortalService(receipts, farmers);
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
}
