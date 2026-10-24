package lk.lactoledger.disbursement;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.security.CurrentCaller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/v1/disbursements (SRS 4.3.4). Thin: the rules and their order live in DisbursementService. The route is not
 * public, so SecurityConfig's authenticated catch-all applies; the initiating Admin comes from the verified token.
 */
@RestController
@RequestMapping("/api/v1/disbursements")
public class DisbursementController {

	private final CurrentCaller currentCaller;
	private final DisbursementService service;

	public DisbursementController(CurrentCaller currentCaller, DisbursementService service) {
		this.currentCaller = currentCaller;
		this.service = service;
	}

	// REQ-FUNC-DISB.1, .2, .11. TBD-07: Admin-only is an ASSUMPTION; change this annotation and the AdminOnlyActions entry.
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_DISBURSEMENT)
	public ApiResponse<DisbursementResponse> create(@RequestBody DisbursementRequest request) {
		AuthenticatedPrincipal caller = currentCaller.require();
		return ApiResponse.ok(service.createDisbursement(CallerScope.from(caller), caller.identityId(), request));
	}
}
