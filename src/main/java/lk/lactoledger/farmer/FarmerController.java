package lk.lactoledger.farmer;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.security.CurrentCaller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Farmer registration and consent routes (ADR-0006 D8). Thin: the rules live in FarmerCCService. */
@RestController
@RequestMapping("/api/v1/farmers")
public class FarmerController {

	private final CurrentCaller currentCaller;
	private final FarmerCCService service;

	public FarmerController(CurrentCaller currentCaller, FarmerCCService service) {
		this.currentCaller = currentCaller;
		this.service = service;
	}

	// REQ-FUNC-FARMCC.1, .7. No @Valid or @NotBlank: the mobile number message belongs to the service.
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@RequiresCollectionCenterRole
	public ApiResponse<FarmerResponse> register(@RequestBody RegisterFarmerRequest request) {
		return ApiResponse.ok(FarmerResponse.from(service.registerFarmer(scope(), request.mobileNumber(),
				request.phoneType(), request.contactDetails())));
	}

	// REQ-FUNC-FARMCC.2, REQ-FUNC-PDPA.2.
	@PostMapping("/{farmerId}/consent")
	@RequiresCollectionCenterRole
	public ApiResponse<FarmerResponse> recordConsent(@PathVariable String farmerId) {
		return ApiResponse.ok(FarmerResponse.from(service.recordConsent(scope(), farmerId)));
	}

	private CallerScope scope() {
		return CallerScope.from(currentCaller.require());
	}
}
