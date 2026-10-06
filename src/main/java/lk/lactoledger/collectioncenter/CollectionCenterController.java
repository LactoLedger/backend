package lk.lactoledger.collectioncenter;

import lk.lactoledger.auth.AdminOnlyActions;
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

/** Creation of Collection Centers (REQ-FUNC-FARMCC.5, ADR-0006 D8). Thin: the rules live in the service. */
@RestController
@RequestMapping("/api/v1/collection-centers")
public class CollectionCenterController {

	private final CurrentCaller currentCaller;
	private final CollectionCenterService service;

	public CollectionCenterController(CurrentCaller currentCaller, CollectionCenterService service) {
		this.currentCaller = currentCaller;
		this.service = service;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_COLLECTION_CENTER)
	public ApiResponse<CollectionCenter> create(@RequestBody CreateCollectionCenterRequest request) {
		return ApiResponse.ok(service.createCollectionCenter(CallerScope.from(currentCaller.require()),
				request.name(), request.region()));
	}
}
