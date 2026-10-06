package lk.lactoledger.farmer;

import java.util.List;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.security.CurrentCaller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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

	// REQ-FUNC-FARMCC.3. Replaces any existing details; the response carries only the masked account number.
	@PutMapping("/{farmerId}/bank-details")
	@RequiresCollectionCenterRole
	public ApiResponse<BankDetailsView> addBankDetails(@PathVariable String farmerId,
			@RequestBody BankDetailsRequest request) {
		return ApiResponse.ok(service.addBankDetails(scope(), farmerId, request.bankName(), request.accountNumber(),
				request.accountHolderName()));
	}

	// REQ-FUNC-FARMCC.4.
	@PatchMapping("/{farmerId}/phone-type")
	@RequiresCollectionCenterRole
	public ApiResponse<PhoneTypeView> updatePhoneType(@PathVariable String farmerId,
			@RequestBody PhoneTypeRequest request) {
		return ApiResponse.ok(service.updatePhoneType(scope(), farmerId, request.phoneType()));
	}

	// REQ-NF-PERF-1.4, Appendix E.3. Own center only; the service validates every parameter.
	@GetMapping
	@RequiresCollectionCenterRole
	public ApiResponse<List<FarmerListItem>> list(@RequestParam(defaultValue = "1") int page,
			@RequestParam(defaultValue = "20") int limit, @RequestParam(required = false) String search,
			@RequestParam(required = false) String sort, @RequestParam(required = false) String order) {
		return ApiResponse.page(service.listFarmers(scope(), search, sort, order, page, limit));
	}

	@GetMapping("/{farmerId}")
	@RequiresCollectionCenterRole
	public ApiResponse<FarmerDetail> get(@PathVariable String farmerId) {
		return ApiResponse.ok(service.getFarmer(scope(), farmerId));
	}

	// ADR-0006 addendum 4 (e): an assumption from "profile management" in SRS 3.2.
	@PatchMapping("/{farmerId}/contact-details")
	@RequiresCollectionCenterRole
	public ApiResponse<FarmerDetail> updateContactDetails(@PathVariable String farmerId,
			@RequestBody ContactDetailsRequest request) {
		return ApiResponse.ok(service.updateContactDetails(scope(), farmerId, request.contactDetails()));
	}

	private CallerScope scope() {
		return CallerScope.from(currentCaller.require());
	}
}
