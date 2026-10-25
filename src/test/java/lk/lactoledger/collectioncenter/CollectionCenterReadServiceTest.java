package lk.lactoledger.collectioncenter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.ResourceNotFoundException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * No Spring context, no database: repositories are mocks (role annotations are not exercised).
 * Traceability (SRS Appendix F): REQ-NF-PERF-1.4 (TC-PERF-04), REQ-FUNC-AUTH.3 (own center only).
 */
class CollectionCenterReadServiceTest {

	private final CallerScope scope = new CenterScope("center-X");
	private CollectionCenterRepository centers;
	private StaffDirectoryRepository directory;
	private CollectionCenterService service;

	@BeforeEach
	void setUp() {
		centers = mock(CollectionCenterRepository.class);
		directory = mock(StaffDirectoryRepository.class);
		service = new CollectionCenterService(centers, mock(StaffAccountRepository.class), directory,
				mock(PasswordEncoder.class));
		when(directory.findPage(any(), anyString(), anyInt(), anyInt())).thenReturn(new Page<>(List.of(), 0, 1, 20));
	}

	// Given a path center that is not the caller's, an unknown id, and null
	// When the staff list is requested
	// Then ResourceNotFoundException before the repository is called
	@Test
	void reqNfPerf14_givenOtherCenterInPath_whenListingStaff_then404BeforeRepository() {
		for (String path : new String[] { "center-Y", "unknown", "", null }) {
			assertThatThrownBy(() -> service.listStaffAccounts(scope, path, 1, 20))
					.isInstanceOf(ResourceNotFoundException.class);
		}
		verifyNoInteractions(directory);
	}

	// Given the caller's own center
	// When the staff list is requested with valid and invalid paging
	// Then valid paging reaches the repository with the center id, and invalid paging is a 400
	@Test
	void reqNfPerf14_givenOwnCenter_whenListingStaff_thenPagingValidatedAndCenterPassed() {
		service.listStaffAccounts(scope, "center-X", 2, 50);
		verify(directory).findPage(scope, "center-X", 2, 50);
		assertThatThrownBy(() -> service.listStaffAccounts(scope, "center-X", 0, 20))
				.isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> service.listStaffAccounts(scope, "center-X", 1, 101))
				.isInstanceOf(InvalidRequestException.class);
	}

	// Given a center that is the caller's own, and one that is not
	// When a Collection Center is requested by id
	// Then the own center is returned and anything else is ResourceNotFoundException
	@Test
	void reqFuncAuth3_givenOwnAndOtherCenterIds_whenGetting_thenOnlyOwnReturned() {
		CollectionCenter own = new CollectionCenter("center-X", "Kandy", "Central", DisbursementFrequency.MONTHLY);
		when(centers.findById(scope, "center-X")).thenReturn(Optional.of(own));
		when(centers.findById(scope, "center-Y")).thenReturn(Optional.empty());

		assertThat(service.getCollectionCenter(scope, "center-X")).isEqualTo(own);
		assertThatThrownBy(() -> service.getCollectionCenter(scope, "center-Y"))
				.isInstanceOf(ResourceNotFoundException.class);
	}

	// Given paging at its bounds
	// When Collection Centers are listed
	// Then in-range values reach the repository and out-of-range values are a 400
	@Test
	void reqNfPerf14_givenPagingBounds_whenListingCenters_thenOutOfRangeRejected() {
		service.listCollectionCenters(scope, 1, 100);
		verify(centers).findPage(scope, 1, 100);
		assertThatThrownBy(() -> service.listCollectionCenters(scope, 1, 101))
				.isInstanceOf(InvalidRequestException.class);
	}
}
