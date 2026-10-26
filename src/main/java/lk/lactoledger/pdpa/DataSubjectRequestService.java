package lk.lactoledger.pdpa;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.PageParams;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Logs, lists and fulfils Data Subject requests (REQ-FUNC-PDPA.3, REQ-NF-SEC-3.6, ADR-0015 D4 to D6, D13 to D18). Every
 * time is the server UTC clock; {@code due_at} comes from {@link DsrDeadlines}. Fulfilling does the work and marks the
 * request FULFILLED in ONE transaction, so any failure leaves the request OPEN. Nothing here logs a Farmer, a number or
 * the export.
 */
@Service
public class DataSubjectRequestService {

	private final DataSubjectRequestRepository requests;
	private final FarmerRepository farmers;
	private final DataSubjectExportService exports;
	private final ErasureHandler erasure;
	private final Clock clock;

	public DataSubjectRequestService(DataSubjectRequestRepository requests, FarmerRepository farmers,
			DataSubjectExportService exports, ErasureHandler erasure, Clock clock) {
		this.requests = requests;
		this.farmers = farmers;
		this.exports = exports;
		this.erasure = erasure;
		this.clock = clock;
	}

	/**
	 * Logs a request for a Farmer of the caller's own center. The Farmer row is locked first, so two concurrent creates
	 * for the same Farmer are serialised and the second one sees the first (ADR-0015 D5).
	 *
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 * @throws FarmerAlreadyErasedException for an ERASURE request of a Farmer who is erased already (D14)
	 * @throws RequestAlreadyOpenException when an OPEN request of the same type exists for the Farmer
	 */
	// TBD-07: Staff and Admin identical for logging a request (ADR-0015 D4).
	@RequiresCollectionCenterRole
	@Transactional
	public DataSubjectRequestView create(CallerScope scope, String staffId, String farmerId,
			DataSubjectRequestType type) {
		boolean erased = farmers.lockAndReadErased(scope, farmerId).orElseThrow(ResourceNotFoundException::new);
		requireAllowed(scope, farmerId, type, erased);
		LocalDateTime now = now();
		DataSubjectRequestRow row = new DataSubjectRequestRow(UUID.randomUUID().toString(), farmerId, type,
				DataSubjectRequestStatus.OPEN, now, DsrDeadlines.dueAt(now), null, staffId, null);
		requests.insert(scope, row);
		return row.toView();
	}

	/**
	 * One page of the center's requests, due date ascending. {@code status} defaults to OPEN.
	 *
	 * @throws InvalidRequestException for an unknown status or a page or limit out of range
	 */
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.VIEW_DATA_SUBJECT_REQUESTS)
	@Transactional(readOnly = true)
	public Page<DataSubjectRequestListItem> list(CallerScope scope, String status, int page, int limit) {
		PageParams params = PageParams.of(page, limit);
		Page<DataSubjectRequestRow> found = requests.findPage(scope, DataSubjectRequestStatus.parse(status),
				params.page(), params.limit());
		LocalDateTime now = now();
		return new Page<>(found.rows().stream()
				.map(row -> row.toListItem(DsrDeadlines.isOverdue(row.status(), row.dueAt(), now))).toList(),
				found.total(), found.page(), found.limit());
	}

	/**
	 * Fulfils the request: an ACCESS request returns the export, an ERASURE request runs the {@link ErasureHandler}.
	 * A repeat call on a FULFILLED ACCESS request re-reads the export and changes nothing (D15); a repeat call on a
	 * FULFILLED ERASURE request is refused. The request row is locked first.
	 *
	 * @return a {@link DataSubjectExport} (ACCESS) or an {@link ErasureConfirmation} (ERASURE)
	 * @throws ResourceNotFoundException when the request is missing or its Farmer is in another Collection Center
	 * @throws RequestAlreadyFulfilledException for a repeat call on an ERASURE request
	 */
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.FULFIL_DATA_SUBJECT_REQUEST)
	@Transactional
	public Object fulfil(CallerScope scope, String staffId, String requestId) {
		DataSubjectRequestRow request = requests.findForUpdate(scope, requestId)
				.orElseThrow(ResourceNotFoundException::new);
		if (!request.status().canMoveTo(DataSubjectRequestStatus.FULFILLED)) {
			return reread(scope, request);
		}
		LocalDateTime now = now();
		Object result = perform(scope, request, now);
		if (requests.markFulfilled(scope, requestId, now, staffId) != 1) {
			throw new IllegalStateException("Request could not be marked fulfilled");
		}
		return result;
	}

	private void requireAllowed(CallerScope scope, String farmerId, DataSubjectRequestType type, boolean erased) {
		if (type == DataSubjectRequestType.ERASURE && erased) {
			throw new FarmerAlreadyErasedException();
		}
		if (requests.existsOpen(scope, farmerId, type)) {
			throw new RequestAlreadyOpenException();
		}
	}

	private Object reread(CallerScope scope, DataSubjectRequestRow request) {
		if (request.requestType() == DataSubjectRequestType.ACCESS) {
			return exports.export(scope, request.farmerId());
		}
		throw new RequestAlreadyFulfilledException();
	}

	private Object perform(CallerScope scope, DataSubjectRequestRow request, LocalDateTime now) {
		return switch (request.requestType()) {
			case ACCESS -> exports.export(scope, request.farmerId());
			case ERASURE -> erasure.erase(scope, request.farmerId(), now);
		};
	}

	/** The server UTC clock at whole seconds, the precision of DATETIME. */
	private LocalDateTime now() {
		return LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.SECONDS), ZoneOffset.UTC);
	}
}
