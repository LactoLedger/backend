package lk.lactoledger.portal;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresFarmer;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.security.CurrentCaller;
import lk.lactoledger.farmer.FarmerProfile;
import lk.lactoledger.inquiry.InquiryRow;
import lk.lactoledger.notification.ReceiptHistoryRow;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Farmer Portal read routes (REQ-FUNC-PORTAL.2, .3, .10, ADR-0014 D1). The Farmer is always the one in the token: no
 * path variable, body or query parameter feeds the scope, and the guard rejects a request that names someone else.
 */
@RestController
@RequestMapping("/api/v1/portal")
public class PortalController {

	private final CurrentCaller currentCaller;
	private final FarmerPortalService service;
	private final PortalScopeGuard guard;

	public PortalController(CurrentCaller currentCaller, FarmerPortalService service, PortalScopeGuard guard) {
		this.currentCaller = currentCaller;
		this.service = service;
		this.guard = guard;
	}

	// REQ-FUNC-PORTAL.2, REQ-NF-PERF-1.4.
	@GetMapping("/receipts")
	@RequiresFarmer
	public ApiResponse<List<ReceiptHistoryRow>> receipts(@RequestParam(defaultValue = "1") int page,
			@RequestParam(defaultValue = "20") int limit, HttpServletRequest request) {
		return ApiResponse.page(service.receiptHistory(scope(request), page, limit));
	}

	// REQ-FUNC-PORTAL.3.
	@GetMapping("/profile")
	@RequiresFarmer
	public ApiResponse<FarmerProfile> profile(HttpServletRequest request) {
		return ApiResponse.ok(service.profile(scope(request)));
	}

	// REQ-FUNC-PORTAL.4, .5.
	@GetMapping("/dashboard")
	@RequiresFarmer
	public ApiResponse<DashboardView> dashboard(@RequestParam(defaultValue = "6") int months,
			HttpServletRequest request) {
		return ApiResponse.ok(service.dashboard(scope(request), months));
	}

	// REQ-FUNC-PORTAL.9, REQ-FUNC-SMS.5, REQ-NF-PERF-1.4.
	@GetMapping("/inquiries")
	@RequiresFarmer
	public ApiResponse<List<InquiryRow>> inquiries(@RequestParam(defaultValue = "1") int page,
			@RequestParam(defaultValue = "20") int limit, HttpServletRequest request) {
		return ApiResponse.page(service.inquiries(scope(request), page, limit));
	}

	/** Checks the request first, then builds the scope from the verified token alone. */
	private CallerScope scope(HttpServletRequest request) {
		AuthenticatedPrincipal principal = currentCaller.require();
		guard.check(principal.farmerId(), request.getParameterMap());
		return CallerScope.from(principal);
	}
}
