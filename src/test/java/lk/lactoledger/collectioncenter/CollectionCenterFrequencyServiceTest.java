package lk.lactoledger.collectioncenter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.ResourceNotFoundException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * The cadence setter without Spring or a database (role annotation not exercised): own-center check, validation order
 * and the scope handed to the repository. Traceability (SRS Appendix F): TC-BB-DISB-11.
 */
class CollectionCenterFrequencyServiceTest {

	private final CallerScope scope = new CenterScope("center-X");
	private CollectionCenterRepository centers;
	private CollectionCenterService service;

	@BeforeEach
	void setUp() {
		centers = mock(CollectionCenterRepository.class);
		service = new CollectionCenterService(centers, mock(StaffAccountRepository.class),
				mock(StaffDirectoryRepository.class), mock(PasswordEncoder.class));
	}

	// Given the caller's own center id and a valid frequency
	// When the Admin sets the cadence
	// Then the repository is asked to update with the caller's own scope, then the center is read back and returned
	@Test
	void reqFuncDisb11_givenOwnCenter_whenSettingFrequency_thenScopedUpdateThenReadBack() {
		CollectionCenter updated = new CollectionCenter("center-X", "Kandy", "Central", DisbursementFrequency.WEEKLY);
		when(centers.findById(scope, "center-X")).thenReturn(Optional.of(updated));

		assertThat(service.setDisbursementFrequency(scope, "center-X", DisbursementFrequency.WEEKLY))
				.isEqualTo(updated);

		InOrder order = inOrder(centers);
		order.verify(centers).updateDisbursementFrequency(scope, DisbursementFrequency.WEEKLY);
		order.verify(centers).findById(scope, "center-X");
	}

	// Given an id that is not the caller's own, a null id, and a scope that is not a Collection Center scope
	// When the cadence is set, even with a missing value
	// Then 404 comes first (ResourceNotFoundException, never InvalidRequestException) and nothing is updated
	@Test
	void reqFuncDisb11_givenOtherNullOrForeignScope_whenSettingFrequency_then404BeforeValueCheckAndNoUpdate() {
		assertThatThrownBy(() -> service.setDisbursementFrequency(scope, "center-Y", null))
				.isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.setDisbursementFrequency(scope, null, DisbursementFrequency.WEEKLY))
				.isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.setDisbursementFrequency(new AggregateScope(), "center-X",
				DisbursementFrequency.WEEKLY)).isInstanceOf(ResourceNotFoundException.class);

		verifyNoInteractions(centers);
	}

	// Given the caller's own center and no value
	// When the cadence is set
	// Then InvalidRequestException and nothing is updated
	@Test
	void reqFuncDisb11_givenMissingValue_whenSettingFrequency_then400AndNoUpdate() {
		assertThatThrownBy(() -> service.setDisbursementFrequency(scope, "center-X", null))
				.isInstanceOf(InvalidRequestException.class);

		verifyNoInteractions(centers);
	}

	// Given a repository that finds no row to update
	// When the cadence is set
	// Then the 404 goes on and the center is never read
	@Test
	void reqFuncDisb11_givenNoRowUpdated_whenSettingFrequency_thenNotFoundAndNoRead() {
		doThrow(new ResourceNotFoundException()).when(centers).updateDisbursementFrequency(any(), any());

		assertThatThrownBy(() -> service.setDisbursementFrequency(scope, "center-X", DisbursementFrequency.MONTHLY))
				.isInstanceOf(ResourceNotFoundException.class);

		verify(centers).updateDisbursementFrequency(scope, DisbursementFrequency.MONTHLY);
		verify(centers, never()).findById(any(), any());
	}
}
