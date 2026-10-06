package lk.lactoledger.farmer;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.security.CurrentCaller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test-only route standing in for Epic 5: it calls the consent gate before doing anything, as the Milk Intake
 * endpoint must (REQ-FUNC-FARMCC.2). Never in src/main.
 */
@RestController
@RequestMapping("/api/v1/test-probe")
public class FarmerGateProbeController {

	private final CurrentCaller currentCaller;
	private final FarmerCCService service;

	FarmerGateProbeController(CurrentCaller currentCaller, FarmerCCService service) {
		this.currentCaller = currentCaller;
		this.service = service;
	}

	@GetMapping("/farmer-gate/{farmerId}")
	@RequiresCollectionCenterRole
	ApiResponse<String> gate(@PathVariable String farmerId) {
		return ApiResponse.ok(service.requireRegisteredFarmer(CallerScope.from(currentCaller.require()), farmerId)
				.farmerId());
	}
}
