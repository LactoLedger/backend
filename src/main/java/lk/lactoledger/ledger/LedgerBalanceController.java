package lk.lactoledger.ledger;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.security.CurrentCaller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only current Ledger balance of a Farmer (REQ-FUNC-LEDGER.1). It lives in the ledger package because only that
 * package may mention the balance column. Thin: the work is in LedgerService.
 */
@RestController
@RequestMapping("/api/v1/farmers/{farmerId}/ledger")
public class LedgerBalanceController {

	private final CurrentCaller currentCaller;
	private final LedgerService service;

	public LedgerBalanceController(CurrentCaller currentCaller, LedgerService service) {
		this.currentCaller = currentCaller;
		this.service = service;
	}

	// TBD-07: Staff and Admin identical until decided (an ASSUMPTION; see ADR-0008 D10).
	@GetMapping
	@RequiresCollectionCenterRole
	public ApiResponse<LedgerBalanceView> balance(@PathVariable String farmerId) {
		return ApiResponse.ok(service.getBalance(CallerScope.from(currentCaller.require()), farmerId));
	}
}
