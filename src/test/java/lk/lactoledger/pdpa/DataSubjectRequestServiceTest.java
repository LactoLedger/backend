package lk.lactoledger.pdpa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** The decisions of DataSubjectRequestService without HTTP or a database (REQ-FUNC-PDPA.3, ADR-0015 D14 to D18). */
class DataSubjectRequestServiceTest {

	private static final Instant NOW = Instant.parse("2026-11-02T06:00:00.789Z");
	private static final LocalDateTime NOW_LOCAL = LocalDateTime.of(2026, 11, 2, 6, 0, 0);
	private static final CallerScope SCOPE = new CenterScope("center-X");

	private final DataSubjectRequestRepository requests = mock(DataSubjectRequestRepository.class);
	private final FarmerRepository farmers = mock(FarmerRepository.class);
	private final DataSubjectExportService exports = mock(DataSubjectExportService.class);
	private final ErasureHandler erasure = mock(ErasureHandler.class);
	private DataSubjectRequestService service;

	@BeforeEach
	void setUp() {
		service = new DataSubjectRequestService(requests, farmers, exports, erasure,
				Clock.fixed(NOW, ZoneOffset.UTC));
	}

	private static DataSubjectRequestRow row(DataSubjectRequestType type, DataSubjectRequestStatus status) {
		return new DataSubjectRequestRow("r-1", "f-1", type, status, NOW_LOCAL, NOW_LOCAL.plusDays(21),
				status == DataSubjectRequestStatus.OPEN ? null : NOW_LOCAL, "staff-1",
				status == DataSubjectRequestStatus.OPEN ? null : "admin-1");
	}

	// ---- create -------------------------------------------------------------------------------------------

	// Given a Farmer of the caller's center
	// When a request is created
	// Then the stored row is OPEN, received at the clock (whole seconds), due exactly 21 days later, logged by the
	//      given staff, and the view carries no staff id
	@Test
	void reqFuncPdpa3_givenFarmerInScope_whenCreating_thenOpenRowWithDueDateFromClock() {
		when(farmers.lockAndReadErased(SCOPE, "f-1")).thenReturn(Optional.of(false));
		when(requests.existsOpen(SCOPE, "f-1", DataSubjectRequestType.ACCESS)).thenReturn(false);

		DataSubjectRequestView view = service.create(SCOPE, "staff-1", "f-1", DataSubjectRequestType.ACCESS);

		ArgumentCaptor<DataSubjectRequestRow> stored = ArgumentCaptor.forClass(DataSubjectRequestRow.class);
		verify(requests).insert(org.mockito.ArgumentMatchers.eq(SCOPE), stored.capture());
		assertThat(stored.getValue().status()).isEqualTo(DataSubjectRequestStatus.OPEN);
		assertThat(stored.getValue().receivedAt()).isEqualTo(NOW_LOCAL);
		assertThat(stored.getValue().dueAt()).isEqualTo(NOW_LOCAL.plusDays(21));
		assertThat(stored.getValue().loggedByStaffId()).isEqualTo("staff-1");
		assertThat(stored.getValue().resolvedAt()).isNull();
		assertThat(stored.getValue().requestId()).hasSize(36);
		assertThat(view.requestId()).isEqualTo(stored.getValue().requestId());
		assertThat(view.dueAt()).isEqualTo(NOW_LOCAL.plusDays(21));
	}

	// Given a Farmer who is missing or in another center
	// When a request is created
	// Then ResourceNotFoundException and nothing is written
	@Test
	void reqFuncAuth3_givenFarmerNotInScope_whenCreating_thenNotFoundAndNothingWritten() {
		when(farmers.lockAndReadErased(SCOPE, "f-1")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.create(SCOPE, "staff-1", "f-1", DataSubjectRequestType.ACCESS))
				.isInstanceOf(ResourceNotFoundException.class);

		verify(requests, never()).insert(any(), any());
	}

	// Given an erased Farmer
	// When an ERASURE and an ACCESS request are created
	// Then ERASURE is "Farmer already erased" and writes nothing; ACCESS is allowed (D14)
	@Test
	void reqFuncPdpa3_givenErasedFarmer_whenCreating_thenErasureRefusedAccessAllowed() {
		when(farmers.lockAndReadErased(SCOPE, "f-1")).thenReturn(Optional.of(true));

		assertThatThrownBy(() -> service.create(SCOPE, "staff-1", "f-1", DataSubjectRequestType.ERASURE))
				.isInstanceOf(FarmerAlreadyErasedException.class).hasMessage("Farmer already erased");
		verify(requests, never()).insert(any(), any());

		service.create(SCOPE, "staff-1", "f-1", DataSubjectRequestType.ACCESS);
		verify(requests).insert(any(), any());
	}

	// Given an OPEN request of the same type
	// When another is created
	// Then "Request already open" and nothing is written
	@Test
	void reqFuncPdpa3_givenOpenRequestOfSameType_whenCreating_thenAlreadyOpen() {
		when(farmers.lockAndReadErased(SCOPE, "f-1")).thenReturn(Optional.of(false));
		when(requests.existsOpen(SCOPE, "f-1", DataSubjectRequestType.ERASURE)).thenReturn(true);

		assertThatThrownBy(() -> service.create(SCOPE, "staff-1", "f-1", DataSubjectRequestType.ERASURE))
				.isInstanceOf(RequestAlreadyOpenException.class).hasMessage("Request already open");

		verify(requests, never()).insert(any(), any());
	}

	// ---- list ---------------------------------------------------------------------------------------------

	// Given a page with an OPEN request past its due date and one that is not
	// When listed
	// Then the overdue flag is true only for the late one, and the page numbers are kept
	@Test
	void reqNfSec36_givenOpenRequests_whenListing_thenOverdueFlagDerivedFromClock() {
		DataSubjectRequestRow late = new DataSubjectRequestRow("late", "f-1", DataSubjectRequestType.ACCESS,
				DataSubjectRequestStatus.OPEN, NOW_LOCAL.minusDays(22), NOW_LOCAL.minusDays(1), null, "s", null);
		DataSubjectRequestRow onTime = new DataSubjectRequestRow("ok", "f-2", DataSubjectRequestType.ACCESS,
				DataSubjectRequestStatus.OPEN, NOW_LOCAL, NOW_LOCAL.plusDays(21), null, "s", null);
		when(requests.findPage(SCOPE, DataSubjectRequestStatus.OPEN, 2, 5))
				.thenReturn(new Page<>(List.of(late, onTime), 12, 2, 5));

		Page<DataSubjectRequestListItem> page = service.list(SCOPE, null, 2, 5);

		assertThat(page.rows()).extracting(DataSubjectRequestListItem::requestId, DataSubjectRequestListItem::overdue)
				.containsExactly(org.assertj.core.groups.Tuple.tuple("late", true),
						org.assertj.core.groups.Tuple.tuple("ok", false));
		assertThat(page.total()).isEqualTo(12);
		assertThat(page.page()).isEqualTo(2);
		assertThat(page.limit()).isEqualTo(5);
	}

	// Given an unknown status, and a page or limit out of range
	// When listed
	// Then the generic 400 before any read
	@Test
	void reqFuncPdpa3_givenInvalidParameters_whenListing_thenInvalidRequestBeforeAnyRead() {
		assertThatThrownBy(() -> service.list(SCOPE, "OVERDUE", 1, 20)).isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> service.list(SCOPE, null, 0, 20)).isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> service.list(SCOPE, null, 1, 101)).isInstanceOf(InvalidRequestException.class);
		verify(requests, never()).findPage(any(), any(), org.mockito.ArgumentMatchers.anyInt(),
				org.mockito.ArgumentMatchers.anyInt());
	}

	// ---- fulfil -------------------------------------------------------------------------------------------

	// Given an OPEN ACCESS request
	// When fulfilled
	// Then the export is returned and the request is marked FULFILLED once, by the given staff, at the clock
	@Test
	void reqFuncPdpa3_givenOpenAccessRequest_whenFulfilling_thenExportReturnedAndMarkedOnce() {
		DataSubjectExport export = new DataSubjectExport(null, List.of(), List.of(), List.of(), List.of());
		when(requests.findForUpdate(SCOPE, "r-1"))
				.thenReturn(Optional.of(row(DataSubjectRequestType.ACCESS, DataSubjectRequestStatus.OPEN)));
		when(exports.export(SCOPE, "f-1")).thenReturn(export);
		when(requests.markFulfilled(SCOPE, "r-1", NOW_LOCAL, "admin-1")).thenReturn(1);

		assertThat(service.fulfil(SCOPE, "admin-1", "r-1")).isSameAs(export);

		verify(requests).markFulfilled(SCOPE, "r-1", NOW_LOCAL, "admin-1");
		verify(erasure, never()).erase(any(), anyString(), any());
	}

	// Given an OPEN ERASURE request
	// When fulfilled
	// Then the handler runs with the clock time, its confirmation is returned, and the request is marked FULFILLED
	@Test
	void reqFuncPdpa3_givenOpenErasureRequest_whenFulfilling_thenHandlerRunsAndMarked() {
		ErasureConfirmation confirmation = ErasureConfirmation.of("f-1");
		when(requests.findForUpdate(SCOPE, "r-1"))
				.thenReturn(Optional.of(row(DataSubjectRequestType.ERASURE, DataSubjectRequestStatus.OPEN)));
		when(erasure.erase(SCOPE, "f-1", NOW_LOCAL)).thenReturn(confirmation);
		when(requests.markFulfilled(SCOPE, "r-1", NOW_LOCAL, "admin-1")).thenReturn(1);

		assertThat(service.fulfil(SCOPE, "admin-1", "r-1")).isSameAs(confirmation);

		verify(requests).markFulfilled(SCOPE, "r-1", NOW_LOCAL, "admin-1");
		verify(exports, never()).export(any(), anyString());
	}

	// Given an erasure that fails
	// When the request is fulfilled
	// Then the failure propagates and the request is not marked (the transaction rolls the rest back)
	@Test
	void reqFuncPdpa3_givenFailingErasure_whenFulfilling_thenNotMarkedFulfilled() {
		when(requests.findForUpdate(SCOPE, "r-1"))
				.thenReturn(Optional.of(row(DataSubjectRequestType.ERASURE, DataSubjectRequestStatus.OPEN)));
		when(erasure.erase(SCOPE, "f-1", NOW_LOCAL)).thenThrow(new IllegalStateException("forced"));

		assertThatThrownBy(() -> service.fulfil(SCOPE, "admin-1", "r-1")).isInstanceOf(IllegalStateException.class);

		verify(requests, never()).markFulfilled(any(), anyString(), any(), anyString());
	}

	// Given a request that cannot be marked (no row changed)
	// When fulfilled
	// Then an IllegalStateException, so the transaction rolls back the work
	@Test
	void reqFuncPdpa3_givenMarkChangesNothing_whenFulfilling_thenIllegalState() {
		when(requests.findForUpdate(SCOPE, "r-1"))
				.thenReturn(Optional.of(row(DataSubjectRequestType.ACCESS, DataSubjectRequestStatus.OPEN)));
		when(requests.markFulfilled(SCOPE, "r-1", NOW_LOCAL, "admin-1")).thenReturn(0);

		assertThatThrownBy(() -> service.fulfil(SCOPE, "admin-1", "r-1")).isInstanceOf(IllegalStateException.class);
	}

	// Given a FULFILLED ACCESS request
	// When fulfilled again
	// Then the export is read again and nothing is marked or changed (D15)
	@Test
	void reqFuncPdpa3_givenFulfilledAccessRequest_whenFulfilledAgain_thenExportRereadNothingMarked() {
		DataSubjectExport export = new DataSubjectExport(null, List.of(), List.of(), List.of(), List.of());
		when(requests.findForUpdate(SCOPE, "r-1"))
				.thenReturn(Optional.of(row(DataSubjectRequestType.ACCESS, DataSubjectRequestStatus.FULFILLED)));
		when(exports.export(SCOPE, "f-1")).thenReturn(export);

		assertThat(service.fulfil(SCOPE, "admin-1", "r-1")).isSameAs(export);

		verify(requests, never()).markFulfilled(any(), anyString(), any(), anyString());
	}

	// Given a FULFILLED ERASURE request
	// When fulfilled again
	// Then "Request already fulfilled" and the handler does not run
	@Test
	void reqFuncPdpa3_givenFulfilledErasureRequest_whenFulfilledAgain_thenAlreadyFulfilled() {
		when(requests.findForUpdate(SCOPE, "r-1"))
				.thenReturn(Optional.of(row(DataSubjectRequestType.ERASURE, DataSubjectRequestStatus.FULFILLED)));

		assertThatThrownBy(() -> service.fulfil(SCOPE, "admin-1", "r-1"))
				.isInstanceOf(RequestAlreadyFulfilledException.class).hasMessage("Request already fulfilled");

		verify(erasure, never()).erase(any(), anyString(), any());
		verify(requests, never()).markFulfilled(any(), anyString(), any(), anyString());
	}

	// Given a request that is missing or in another center
	// When fulfilled
	// Then ResourceNotFoundException
	@Test
	void reqFuncAuth3_givenRequestNotInScope_whenFulfilling_thenNotFound() {
		when(requests.findForUpdate(SCOPE, "r-1")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.fulfil(SCOPE, "admin-1", "r-1"))
				.isInstanceOf(ResourceNotFoundException.class);
	}
}
