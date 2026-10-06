package lk.lactoledger.inquiry;

import java.util.List;
import java.util.Map;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresAggregatorManagement;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.auth.RequiresIndividualRecordAccess;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.security.CurrentCaller;
import lk.lactoledger.common.security.ProbeCounter;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test-only endpoints showing the intended controller shape for Component 7: build the scope from the verified caller
 * and pass it down. Never in src/main; the real Inquiry endpoints belong to Component 7.
 */
@RestController
@RequestMapping("/api/v1/test-probe")
public class InquiryProbeController {

	private final CurrentCaller currentCaller;
	private final InquiryQueryService service;
	private final ProbeCounter counter;

	InquiryProbeController(CurrentCaller currentCaller, InquiryQueryService service, ProbeCounter counter) {
		this.currentCaller = currentCaller;
		this.service = service;
		this.counter = counter;
	}

	private CallerScope scope() {
		return CallerScope.from(currentCaller.require());
	}

	@GetMapping("/inquiries/{id}")
	@RequiresIndividualRecordAccess
	ApiResponse<InquiryRow> one(@PathVariable String id) {
		counter.hit();
		return ApiResponse.ok(service.get(scope(), id));
	}

	@GetMapping("/inquiries")
	@RequiresIndividualRecordAccess
	ApiResponse<List<InquiryRow>> list(@RequestParam(defaultValue = "1") int page,
			@RequestParam(defaultValue = "20") int limit) {
		counter.hit();
		Page<InquiryRow> result = service.list(scope(), page, limit);
		Map<String, Object> meta = Map.of("total", result.total(), "page", result.page(), "limit", result.limit(),
				"totalPages", result.totalPages());
		return new ApiResponse<>(true, result.rows(), null, meta);
	}

	@GetMapping("/inquiry-counts")
	@RequiresAggregatorManagement
	ApiResponse<List<CenterInquiryCount>> counts() {
		counter.hit();
		return ApiResponse.ok(service.aggregateCounts(scope()));
	}

	@PostMapping("/center-write")
	@RequiresCollectionCenterRole
	ApiResponse<Void> centerWrite() {
		counter.hit();
		return ApiResponse.ok(null);
	}
}
