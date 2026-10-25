package lk.lactoledger.inquiry;

import java.util.List;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.auth.RequiresFarmer;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.security.CurrentCaller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Inquiry routes outside the Farmer Portal (SRS 4.3.4; REQ-FUNC-PORTAL.6 to .8; ADR-0014 D13): submit (Farmer),
 * inbox and one Inquiry (Staff and Admin of the Inquiry's Collection Center), reply (Admin). Thin: the rules live in
 * {@link InquiryService} and {@link InquiryQueryService}. The scope always comes from the verified token; no query
 * parameter or body property feeds it, so an extra {@code collectionCenterId}, {@code farmerId} or {@code status} is
 * never read.
 */
@RestController
@RequestMapping("/api/v1/inquiries")
public class InquiryController {

	private final CurrentCaller currentCaller;
	private final InquiryService service;
	private final InquiryQueryService queries;

	public InquiryController(CurrentCaller currentCaller, InquiryService service, InquiryQueryService queries) {
		this.currentCaller = currentCaller;
		this.service = service;
		this.queries = queries;
	}

	// REQ-FUNC-PORTAL.6.
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@RequiresFarmer
	public ApiResponse<InquiryRow> submit(@RequestBody SubmitInquiryRequest request) {
		if (request.hasUnknownProperty()) {
			throw new InvalidRequestException();
		}
		return ApiResponse.ok(service.submit(scope(), request.inquiryText()));
	}

	// REQ-FUNC-PORTAL.7, REQ-NF-PERF-1.4.
	@GetMapping
	@RequiresCollectionCenterRole
	public ApiResponse<List<InquiryRow>> inbox(@RequestParam(defaultValue = "1") int page,
			@RequestParam(defaultValue = "20") int limit) {
		return ApiResponse.page(queries.list(scope(), page, limit));
	}

	// REQ-FUNC-PORTAL.7, REQ-FUNC-AUTH.3 (another center's Inquiry is the same 404 as a missing one).
	@GetMapping("/{id}")
	@RequiresCollectionCenterRole
	public ApiResponse<InquiryRow> one(@PathVariable("id") String id) {
		return ApiResponse.ok(queries.get(scope(), id));
	}

	// REQ-FUNC-PORTAL.8, REQ-FUNC-SMS.4. TBD-07: Admin-only is an ASSUMPTION; change this annotation and the AdminOnlyActions entry.
	@PutMapping("/{id}/reply")
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.REPLY_TO_INQUIRY)
	public ApiResponse<InquiryRow> reply(@PathVariable("id") String id, @RequestBody InquiryReplyRequest request) {
		return ApiResponse.ok(service.reply(scope(), id, request.replyText()));
	}

	private CallerScope scope() {
		return CallerScope.from(currentCaller.require());
	}
}
