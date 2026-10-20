package lk.lactoledger.ledger;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.security.CurrentCaller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only Ledger balance-replay audit (REQ-FUNC-LEDGER.7). It lives in the ledger package because only that package
 * may mention the balance column and the history table; the path stays under /farmers. Thin: the work is in
 * LedgerService.
 */
@RestController
@RequestMapping("/api/v1/farmers/{farmerId}/ledger/audit")
public class LedgerAuditController {

	private final CurrentCaller currentCaller;
	private final LedgerService service;

	public LedgerAuditController(CurrentCaller currentCaller, LedgerService service) {
		this.currentCaller = currentCaller;
		this.service = service;
	}

	// TBD-07 (SRS Appendix G): Admin-only is an ASSUMPTION; change this annotation and the AdminOnlyActions entry.
	@GetMapping
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.VIEW_LEDGER_AUDIT)
	public ApiResponse<LedgerAudit> audit(@PathVariable String farmerId) {
		return ApiResponse.ok(service.replayBalance(CallerScope.from(currentCaller.require()), farmerId));
	}
}
