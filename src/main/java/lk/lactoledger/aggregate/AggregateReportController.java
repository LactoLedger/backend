package lk.lactoledger.aggregate;

import jakarta.servlet.http.HttpServletRequest;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresAggregatorManagement;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.security.CurrentCaller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Aggregate, read-only routes for the Aggregator Management dashboard (REQ-FUNC-AUTH.4, §4.1 /aggregator/dashboard,
 * ADR-0016 D1). GET only. The scope comes from the verified token alone; the query string is checked by the parser,
 * which rejects every parameter except from, to, page and limit.
 */
@RestController
@RequestMapping("/api/v1/aggregate")
public class AggregateReportController {

	private final CurrentCaller currentCaller;
	private final AggregateReportService service;
	private final AggregateQueryParser parser;

	public AggregateReportController(CurrentCaller currentCaller, AggregateReportService service,
			AggregateQueryParser parser) {
		this.currentCaller = currentCaller;
		this.service = service;
		this.parser = parser;
	}

	@GetMapping("/volume")
	@RequiresAggregatorManagement
	public ApiResponse<VolumeReport> volume(HttpServletRequest request) {
		PagedReport<VolumeReport> report = service.volume(scope(), parser.parse(request.getParameterMap()));
		return ApiResponse.ok(report.body(), report.paging());
	}

	@GetMapping("/quality")
	@RequiresAggregatorManagement
	public ApiResponse<QualityReport> quality(HttpServletRequest request) {
		PagedReport<QualityReport> report = service.quality(scope(), parser.parse(request.getParameterMap()));
		return ApiResponse.ok(report.body(), report.paging());
	}

	@GetMapping("/payouts")
	@RequiresAggregatorManagement
	public ApiResponse<PayoutReport> payouts(HttpServletRequest request) {
		PagedReport<PayoutReport> report = service.payouts(scope(), parser.parse(request.getParameterMap()));
		return ApiResponse.ok(report.body(), report.paging());
	}

	private CallerScope scope() {
		return CallerScope.from(currentCaller.require());
	}
}
