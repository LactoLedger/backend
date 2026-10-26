package lk.lactoledger.pdpa;

import java.util.List;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.security.CurrentCaller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Data Subject request endpoints (SRS 4.3.4, REQ-FUNC-PDPA.3): POST logs a request for a Farmer of the caller's own
 * Collection Center (Staff or Admin), GET lists them and POST /:id/fulfil fulfils one (Admin only). Thin: the rules live in
 * DataSubjectRequestService. The Collection Center and the acting staff come from the verified token only (ADR-0015 D4).
 */
@RestController
@RequestMapping("/api/v1/pdpa/requests")
public class DataSubjectRequestController {

	private final CurrentCaller currentCaller;
	private final DataSubjectRequestService service;

	public DataSubjectRequestController(CurrentCaller currentCaller, DataSubjectRequestService service) {
		this.currentCaller = currentCaller;
		this.service = service;
	}

	// REQ-FUNC-PDPA.3, REQ-NF-SEC-3.6. TBD-07: Staff and Admin identical for logging a request (ADR-0015 D4).
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@RequiresCollectionCenterRole
	public ApiResponse<DataSubjectRequestView> create(@RequestBody CreateDataSubjectRequestBody body) {
		if (body.hasUnknownProperty() || body.farmerId() == null || body.farmerId().isBlank()) {
			throw new InvalidRequestException();
		}
		AuthenticatedPrincipal caller = currentCaller.require();
		return ApiResponse.ok(service.create(CallerScope.from(caller), caller.identityId(), body.farmerId(),
				DataSubjectRequestType.parse(body.requestType())));
	}

	// REQ-FUNC-PDPA.3. TBD-07: Admin-only is an ASSUMPTION; change this annotation and the AdminOnlyActions entry.
	@GetMapping
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.VIEW_DATA_SUBJECT_REQUESTS)
	public ApiResponse<List<DataSubjectRequestListItem>> list(@RequestParam(defaultValue = "1") int page,
			@RequestParam(defaultValue = "20") int limit, @RequestParam(required = false) String status) {
		return ApiResponse.page(service.list(CallerScope.from(currentCaller.require()), status, page, limit));
	}

	// REQ-FUNC-PDPA.3. TBD-07: Admin-only is an ASSUMPTION. The body is the export (ACCESS) or the confirmation (ERASURE).
	@PostMapping("/{id}/fulfil")
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.FULFIL_DATA_SUBJECT_REQUEST)
	public ApiResponse<Object> fulfil(@PathVariable("id") String id) {
		AuthenticatedPrincipal caller = currentCaller.require();
		return ApiResponse.ok(service.fulfil(CallerScope.from(caller), caller.identityId(), id));
	}
}
