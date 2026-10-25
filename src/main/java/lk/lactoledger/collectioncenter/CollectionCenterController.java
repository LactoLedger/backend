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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Creation of Collection Centers and their cadence (REQ-FUNC-FARMCC.5, DISB.11, ADR-0006 D8, ADR-0013). Thin: the rules live in the service. */
@RestController
@RequestMapping("/api/v1/collection-centers")
public class CollectionCenterController {

	private final CurrentCaller currentCaller;
	private final CollectionCenterService service;

	public CollectionCenterController(CurrentCaller currentCaller, CollectionCenterService service) {
		this.currentCaller = currentCaller;
		this.service = service;
	}

	// REQ-NF-PERF-1.4, Appendix E.3: the caller's own center only.
	@GetMapping
	@RequiresCollectionCenterRole
	public ApiResponse<List<CollectionCenter>> list(@RequestParam(defaultValue = "1") int page,
			@RequestParam(defaultValue = "20") int limit) {
		return ApiResponse.page(service.listCollectionCenters(CallerScope.from(currentCaller.require()), page, limit));
	}

	@GetMapping("/{collectionCenterId}")
	@RequiresCollectionCenterRole
	public ApiResponse<CollectionCenter> get(@PathVariable String collectionCenterId) {
		return ApiResponse.ok(service.getCollectionCenter(CallerScope.from(currentCaller.require()),
				collectionCenterId));
	}

	// REQ-FUNC-DISB.11. TBD-07: Admin-only is an ASSUMPTION; change this annotation and the AdminOnlyActions entry.
	@PutMapping("/{collectionCenterId}/disbursement-frequency")
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.SET_DISBURSEMENT_FREQUENCY)
	public ApiResponse<CollectionCenter> setDisbursementFrequency(@PathVariable String collectionCenterId,
			@RequestBody SetDisbursementFrequencyRequest request) {
		return ApiResponse.ok(service.setDisbursementFrequency(CallerScope.from(currentCaller.require()),
				collectionCenterId, request.disbursementFrequency()));
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_COLLECTION_CENTER)
	public ApiResponse<CollectionCenter> create(@RequestBody CreateCollectionCenterRequest request) {
		return ApiResponse.ok(service.createCollectionCenter(CallerScope.from(currentCaller.require()),
				request.name(), request.region()));
	}
}
