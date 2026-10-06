package lk.lactoledger.collectioncenter;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.security.CurrentCaller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Creation of Staff/Admin accounts at the caller's own Collection Center (REQ-FUNC-FARMCC.6, ADR-0006 D8). */
@RestController
@RequestMapping("/api/v1/collection-centers/{collectionCenterId}/staff")
public class StaffController {

	private final CurrentCaller currentCaller;
	private final CollectionCenterService service;

	public StaffController(CurrentCaller currentCaller, CollectionCenterService service) {
		this.currentCaller = currentCaller;
		this.service = service;
	}

	// Appendix E.3: the accounts of the caller's own center, by username.
	@GetMapping
	@RequiresCollectionCenterRole
	public ApiResponse<List<StaffAccountView>> list(@PathVariable String collectionCenterId,
			@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int limit) {
		return ApiResponse.page(service.listStaffAccounts(CallerScope.from(currentCaller.require()),
				collectionCenterId, page, limit));
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_STAFF_ACCOUNT)
	public ApiResponse<StaffAccountView> create(@PathVariable String collectionCenterId,
			@RequestBody CreateStaffRequest request) {
		return ApiResponse.ok(service.createStaffAccount(CallerScope.from(currentCaller.require()),
				collectionCenterId, request.username(), request.password(), request.role()));
	}
}
